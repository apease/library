package org.home.library.lookup

import java.text.Normalizer

/** One OCR text line from a cover photo, with the pixel height of its bounding box. */
data class OcrLine(val text: String, val height: Float)

data class CoverQuery(val title: String, val author: String?)

/** Query building and ranking for cover search (docs/lookup.md section 6). */
object CoverSearch {
    private const val MIN_SCORE = 0.3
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
    private val byPrefix = Regex("^by\\s+", RegexOption.IGNORE_CASE)

    /** Picks the title (largest text) and author (next largest) from cover OCR; null when nothing is usable. */
    fun buildQuery(lines: List<OcrLine>): CoverQuery? {
        val kept = lines.map { it.copy(text = whitespace.replace(it.text, " ").trim()) }.filter { line ->
            line.text.count(Char::isLetterOrDigit) >= 3 && noise.none { line.text.lowercase().contains(it) }
        }
        if (kept.isEmpty()) return null
        val threshold = 0.75 * kept.maxOf { it.height }
        val title = kept.filter { it.height >= threshold }.take(3).joinToString(" ") { it.text }
        val author = kept.filter { it.height < threshold }.maxByOrNull { it.height }
            ?.let { byPrefix.replace(it.text, "").ifEmpty { null } }
        return CoverQuery(title, author)
    }

    fun tokens(text: String): Set<String> {
        val folded = Normalizer.normalize(text, Normalizer.Form.NFKD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            .lowercase()
        return tokenPattern.findAll(folded).map { it.value }.filterNot { it in stopWords }.toSet()
    }

    fun dice(a: Set<String>, b: Set<String>): Double =
        if (a.isEmpty() && b.isEmpty()) 0.0 else 2.0 * a.intersect(b).size / (a.size + b.size)

    /** Best matches first; weak, duplicate and surplus candidates are dropped. */
    fun rank(query: CoverQuery, candidates: List<Candidate>): List<Candidate> {
        val queryTitle = tokens(query.title)
        val queryAuthor = query.author?.takeIf { it.isNotEmpty() }?.let(::tokens)
        val seen = mutableSetOf<Pair<String?, String?>>()
        return candidates
            .mapNotNull { c ->
                val titleScore = dice(queryTitle, tokens(c.title + " " + (c.subtitle ?: "")))
                val score = if (queryAuthor == null) {
                    titleScore
                } else {
                    0.7 * titleScore + 0.3 * (c.authors.maxOfOrNull { dice(queryAuthor, tokens(it)) } ?: 0.0)
                }
                if (titleScore > 0 && score >= MIN_SCORE) score to c else null
            }
            .sortedByDescending { it.first }
            .map { it.second }
            .filter { c -> val key = c.isbn13 to c.workKey; key == (null to null) || seen.add(key) }
            .take(MAX_RESULTS)
    }
}
