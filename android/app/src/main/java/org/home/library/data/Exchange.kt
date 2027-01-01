package org.home.library.data

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** The whole file was rejected; [code] is one of the codes in docs/exchange.md. */
class ExchangeFileException(val code: String) : Exception(code)

/** One problem in an imported file: a CSV [row] (header is row 1) or a JSON record [index] (from 0). */
data class ImportProblem(val row: Int? = null, val index: Int? = null, val reason: String)

data class ImportReport(
    val added: Int = 0,
    val updated: Int = 0,
    val unchanged: Int = 0,
    val errors: List<ImportProblem> = emptyList(),
) {
    val summary: String
        get() = listOfNotNull(
            "$added added", "$updated updated", "$unchanged unchanged",
            errors.size.takeIf { it > 0 }?.let { "$it skipped with problems" },
        ).joinToString(", ")
}

/** CSV and JSON import and export (docs/exchange.md). */
object Exchange {
    const val FORMAT = "home-library"
    const val VERSION = 1
    val COLUMNS = listOf(
        "id", "title", "subtitle", "authors", "publisher", "published_year", "isbn13", "isbn10", "upc",
        "page_count", "location", "sub_location", "location_detail", "notes", "cover_url",
    )
    private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val json = Json { prettyPrint = true }

    // Export

    private fun cell(value: Any?): String {
        val text = value?.toString() ?: ""
        val needsQuotes = text.any { it == ',' || it == '"' || it == '\r' || it == '\n' } || text != text.trim(' ')
        return if (needsQuotes) "\"" + text.replace("\"", "\"\"") + "\"" else text
    }

    fun exportCsv(books: List<Book>): String = buildString {
        append(COLUMNS.joinToString(",")).append("\r\n")
        for (b in books) {
            val values = mapOf(
                "id" to b.id, "title" to b.title, "subtitle" to b.subtitle, "authors" to b.authors.joinToString("; "),
                "publisher" to b.publisher, "published_year" to b.publishedYear, "isbn13" to b.isbn13, "isbn10" to b.isbn10,
                "upc" to b.upc, "page_count" to b.pageCount, "location" to b.location.code, "sub_location" to b.subLocation,
                "location_detail" to b.locationDetail,
                "notes" to b.notes, "cover_url" to b.coverUrl,
            )
            append(COLUMNS.joinToString(",") { cell(values[it]) }).append("\r\n")
        }
    }

    fun exportJson(books: List<Book>, now: Long): String = json.encodeToString(
        JsonObject.serializer(),
        buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION)
            put("exported_at", now)
            put("books", JsonArray(books.map { BookJson.toJson(it) }))
        },
    )

    // JSON import

    suspend fun importJson(repo: BookRepository, text: String): ImportReport {
        val data = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (e: SerializationException) {
            null
        }
        if (data == null || (data["format"] as? JsonPrimitive)?.content != FORMAT) throw ExchangeFileException("not_a_library_export")
        if ((data["version"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull != VERSION) throw ExchangeFileException("unsupported_version")
        var added = 0
        var updated = 0
        var unchanged = 0
        val errors = mutableListOf<ImportProblem>()
        (data["books"] as? JsonArray)?.forEachIndexed { index, element ->
            val record = element as? JsonObject
            when (val parsed = record?.let(BookJson::fromJson)) {
                is BookJson.Either.Valid -> when (repo.importVersion(parsed.book.copy(serverSeq = 0))) {
                    "added" -> added++
                    "updated" -> updated++
                    else -> unchanged++
                }
                is BookJson.Either.Invalid -> errors += ImportProblem(index = index, reason = parsed.reason.code)
                null -> errors += ImportProblem(index = index, reason = RejectReason.INVALID_ID.code)
            }
        }
        return ImportReport(added, updated, unchanged, errors)
    }

    // CSV import

    private class RowError(val reason: String) : Exception(reason)

    /** RFC 4180 records. Throws `malformed_csv` for a quote left open. */
    fun parseCsv(input: String): List<List<String>> {
        val text = input.removePrefix("\uFEFF")
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var i = 0
        var quoted = false
        var any = false
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                when {
                    c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cell.append('"'); i++ }
                    c == '"' -> quoted = false
                    else -> cell.append(c)
                }
            } else {
                when (c) {
                    '"' -> { quoted = true; any = true }
                    ',' -> { row += cell.toString(); cell.clear(); any = true }
                    '\r', '\n' -> {
                        if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                        row += cell.toString()
                        cell.clear()
                        rows += row
                        row = mutableListOf()
                        any = false
                    }
                    else -> { cell.append(c); any = true }
                }
            }
            i++
        }
        if (quoted) throw ExchangeFileException("malformed_csv")
        if (any || cell.isNotEmpty()) {
            row += cell.toString()
            rows += row
        }
        return rows
    }

    private fun column(name: String) = name.trim().lowercase().split(Regex("\\s+")).joinToString("_")

    private fun number(text: String): Int? {
        val t = text.trim()
        if (t.isEmpty()) return null
        return t.toIntOrNull() ?: throw RowError("invalid_number")
    }

    suspend fun importCsv(
        repo: BookRepository,
        text: String,
        defaultLocation: Location,
        defaultDetail: String?,
        defaultSubLocation: String? = null,
    ): ImportReport {
        val rows = parseCsv(text)
        if (rows.isEmpty()) throw ExchangeFileException("missing_title_column")
        val header = rows.first().map(::column)
        if ("title" !in header) throw ExchangeFileException("missing_title_column")
        val index = COLUMNS.filter { it in header }.associateWith { header.indexOf(it) }
        var added = 0
        var updated = 0
        var unchanged = 0
        val errors = mutableListOf<ImportProblem>()
        val seen = mutableSetOf<String>()
        rows.drop(1).forEachIndexed { i, row ->
            if (row.all { it.isBlank() }) return@forEachIndexed
            val cells = index.mapValues { (_, at) -> row.getOrElse(at) { "" } }
            try {
                when (applyRow(repo, cells, defaultLocation, defaultDetail, defaultSubLocation, seen)) {
                    "added" -> added++
                    "updated" -> updated++
                    else -> unchanged++
                }
            } catch (e: RowError) {
                errors += ImportProblem(row = i + 2, reason = e.reason)
            }
        }
        return ImportReport(added, updated, unchanged, errors)
    }

    private suspend fun applyRow(
        repo: BookRepository,
        cells: Map<String, String>,
        defaultLocation: Location,
        defaultDetail: String?,
        defaultSub: String?,
        seen: MutableSet<String>,
    ): String {
        val id = cells["id"]?.trim().orEmpty()
        if (id.isNotEmpty()) {
            if (!uuid.matches(id)) throw RowError("invalid_id")
            if (!seen.add(id)) throw RowError("duplicate_id")
        }
        val current = if (id.isNotEmpty()) repo.getIncludingDeleted(id) else null

        val title = cells["title"]!!.trim().ifEmpty { throw RowError("missing_title") }
        val authors = cells["authors"]?.split(';')?.map(String::trim)?.filter(String::isNotEmpty)
        val year = cells["published_year"]?.let(::number)
        val pages = cells["page_count"]?.let(::number)
        val locationText = cells["location"]?.trim().orEmpty()
        var location: Location? = null
        var detailSet = false
        var detail: String? = null
        var subSet = false
        var sub: String? = null
        if (locationText.isNotEmpty()) {
            location = Location.fromCode(locationText.lowercase()) ?: throw RowError("invalid_location")
        } else if (current == null) {
            location = defaultLocation
            detail = defaultDetail
            detailSet = true
            sub = defaultSub
            subSet = true
        }
        val detailCell = cells["location_detail"]?.trim()
        if (!detailCell.isNullOrEmpty()) {
            detail = detailCell
            detailSet = true
        } else if (detailCell != null && !detailSet) {
            detail = null
            detailSet = true
        }
        val finalLocation = location ?: current?.location ?: defaultLocation
        val finalDetail = if (detailSet) detail else current?.locationDetail
        if (!finalLocation.isValidDetail(finalDetail)) throw RowError("missing_location_detail")
        val storedDetail = if (finalLocation.requiresDetail) finalDetail else null
        val subCell = cells["sub_location"]?.trim()
        if (!subCell.isNullOrEmpty()) {
            sub = Location.parseSubLocation(subCell)?.takeIf { finalLocation.isValidSubLocation(it) }
                ?: throw RowError("invalid_sub_location")
            subSet = true
        } else if (subCell != null && !subSet) {
            sub = null
            subSet = true
        }
        val storedSub = (if (subSet) sub else current?.subLocation)?.takeIf { finalLocation.isValidSubLocation(it) }

        val hasIsbn = "isbn13" in cells || "isbn10" in cells
        val rawIsbn = listOf("isbn13", "isbn10").mapNotNull { cells[it]?.trim()?.ifEmpty { null } }.firstOrNull()
        val isbn = rawIsbn?.let { Isbn.normalize(it) ?: throw RowError("invalid_isbn") }
        val upc = cells["upc"]?.trim()?.ifEmpty { null }
        if (upc != null && !Isbn.isValidUpcA(upc)) throw RowError("invalid_upc")
        fun text(key: String) = cells[key]?.trim()?.ifEmpty { null }

        if (current == null) {
            val draft = BookDraft(
                title = title,
                subtitle = text("subtitle"),
                authors = authors ?: emptyList(),
                publisher = cells["publisher"]?.trim().orEmpty(),
                publishedYear = year,
                isbn13 = isbn?.isbn13,
                isbn10 = isbn?.isbn10,
                upc = upc,
                pageCount = pages,
                coverUrl = text("cover_url"),
                location = finalLocation,
                locationDetail = storedDetail,
                subLocation = storedSub,
                notes = text("notes"),
                source = BookSource.MANUAL,
            )
            return when (val r = repo.add(draft, id.ifEmpty { null })) {
                is SaveResult.Saved -> "added"
                is SaveResult.Invalid -> throw RowError(r.reason.code)
            }
        }
        val edited = current.copy(
            title = title,
            subtitle = if ("subtitle" in cells) text("subtitle") else current.subtitle,
            authors = authors ?: current.authors,
            publisher = cells["publisher"]?.trim() ?: current.publisher,
            publishedYear = if ("published_year" in cells) year else current.publishedYear,
            isbn13 = if (hasIsbn) isbn?.isbn13 else current.isbn13,
            isbn10 = if (hasIsbn) isbn?.isbn10 else current.isbn10,
            upc = if ("upc" in cells) upc else current.upc,
            pageCount = if ("page_count" in cells) pages else current.pageCount,
            coverUrl = if ("cover_url" in cells) text("cover_url") else current.coverUrl,
            location = finalLocation,
            locationDetail = storedDetail,
            subLocation = storedSub,
            notes = if ("notes" in cells) text("notes") else current.notes,
        )
        if (!current.deleted && edited == current) return "unchanged"
        return when (val r = repo.update(edited, undelete = true)) {
            is SaveResult.Saved -> "updated"
            is SaveResult.Invalid -> throw RowError(r.reason.code)
        }
    }
}
