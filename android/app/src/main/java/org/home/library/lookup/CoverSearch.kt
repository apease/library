package org.home.library.lookup

import java.text.Normalizer

/** One OCR text line: its text, bounding-box height in pixels and confidence (0-100, or null). */
data class OcrLine(val text: String, val height: Float, val confidence: Float? = null)

/** [text] is shown to the user; [parts] feed the searches; [evidence] is all the cover text. */
data class CoverQuery(val text: String, val parts: List<String>, val evidence: List<String>) {
    /** Up to three Open Library `q` strings: the text, then each part. */
    val searches: List<String>
        get() = (listOf(text) + parts)
            .map { CoverSearch.searchTerms(it).joinToString(" ") }
            .filter { it.isNotEmpty() }
            .distinct()

    fun edited(newText: String) = CoverQuery(newText, listOf(newText), evidence + newText)

    companion object {
        /** A query the user typed without any OCR. */
        fun typed(text: String) = CoverQuery(text, listOf(text), listOf(text))
    }
}

/** Cleaning OCR lines, building searches and ranking (docs/lookup.md section 6). */
object CoverSearch {
    private const val MIN_CONFIDENCE = 60f
    private const val MAX_SEARCH_TERMS = 6
    private const val MIN_TITLE_COVERAGE = 0.5
    private const val MAX_RESULTS = 10
    private val noise = listOf(
        "bestsell", "new york times", "a novel", "edition", "foreword", "introduction by",
        "translated by", "author of", "winner of", "copyright",
    )
    private val stopWords = (
        "a an and by de der des die du el en et for in la le les of on or the to un une und with"
        ).split(" ").toSet()
    private val tokenPattern = Regex("[\\p{L}\\p{N}]+")
    private val whitespace = Regex("\\s+")

    private fun alnum(text: String) = text.count(Char::isLetterOrDigit)

    private fun junkWord(word: String) = word.length == 1 || alnum(word) == 0

    /** Drops unreliable and irrelevant lines and trims stray marks (6.1). */
    fun cleanLines(lines: List<OcrLine>): List<OcrLine> {
        val seen = mutableSetOf<String>()
        return lines.mapNotNull { line ->
            if (line.confidence != null && line.confidence < MIN_CONFIDENCE) return@mapNotNull null
            val words = line.text.split(whitespace).filter(String::isNotEmpty).toMutableList()
            if (noise.any { words.joinToString(" ").lowercase().contains(it) }) return@mapNotNull null
            while (words.isNotEmpty() && junkWord(words.first())) words.removeAt(0)
            while (words.isNotEmpty() && junkWord(words.last())) words.removeAt(words.lastIndex)
            val text = words.joinToString(" ")
            val letters = alnum(text)
            if (letters < 3 || letters * 2 < text.count { it != ' ' }) return@mapNotNull null
            if (!seen.add(text.lowercase())) return@mapNotNull null
            line.copy(text = text)
        }
    }

    /** The query for a cover photo's OCR lines, or null when nothing usable was read (6.2). */
    fun buildQuery(lines: List<OcrLine>): CoverQuery? {
        val kept = cleanLines(lines)
        if (kept.isEmpty()) return null
        val parts = kept.sortedByDescending { it.height }.take(2).map { it.text }
        return CoverQuery(parts.joinToString(" "), parts, kept.map { it.text })
    }

    /** Folded, lower-case words without one-letter words and stop words, in order (6.4). */
    fun tokens(text: String): List<String> {
        val folded = Normalizer.normalize(text, Normalizer.Form.NFKD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            .lowercase()
        return tokenPattern.findAll(folded).map { it.value }.filter { it.length > 1 && it !in stopWords }.toList()
    }

    fun searchTerms(text: String): List<String> = tokens(text).distinct().take(MAX_SEARCH_TERMS)

    /** True when [a] and [b] differ by at most one inserted, deleted or changed character. */
    fun withinOneEdit(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        val (short, long) = if (a.length <= b.length) a to b else b to a
        var i = 0
        var j = 0
        var edits = 0
        while (i < short.length && j < long.length) {
            if (short[i] != long[j]) {
                if (++edits > 1) return false
                if (short.length < long.length) {
                    j++
                    continue
                }
            }
            i++
            j++
        }
        return edits + (long.length - j) <= 1
    }

    private fun found(token: String, evidence: Set<String>) =
        token in evidence || (token.length >= 5 && evidence.any { it.length >= 5 && withinOneEdit(token, it) })

    private data class Scored(val score: Double, val misses: Int, val hits: Int, val candidate: Candidate)

    /** Candidates whose title appears on the cover, best first (6.4). */
    fun rank(query: CoverQuery, candidates: List<Candidate>): List<Candidate> {
        val evidence = tokens(query.evidence.joinToString(" ")).toSet()
        val seen = mutableSetOf<Pair<String?, String?>>()
        return candidates
            .mapNotNull { c ->
                val title = tokens(c.title).toSet()
                if (title.isEmpty()) return@mapNotNull null
                val hits = title.count { found(it, evidence) }
                val coverage = hits.toDouble() / title.size
                if (coverage < MIN_TITLE_COVERAGE) return@mapNotNull null
                val author = c.authors.map { tokens(it).toSet() }.filter { it.isNotEmpty() }
                    .maxOfOrNull { a -> a.count { found(it, evidence) }.toDouble() / a.size } ?: 0.0
                Scored(0.7 * coverage + 0.3 * author, title.size - hits, hits, c)
            }
            .sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.misses }.thenByDescending { it.hits })
            .map { it.candidate }
            .filter { c -> val key = c.isbn13 to c.workKey; key == (null to null) || seen.add(key) }
            .take(MAX_RESULTS)
    }
}
