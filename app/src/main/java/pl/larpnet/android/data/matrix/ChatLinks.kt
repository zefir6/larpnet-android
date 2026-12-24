package pl.larpnet.android.data.matrix

/**
 * Web addresses in plain message text, so the chat can show them as links: `http(s)://...` and
 * `www....`. Punctuation that ends a sentence and a closing bracket without its opening one stay
 * outside the link. Same rules as the web chat's `client/src/links.js` (friendica-larpnet).
 */
object ChatLinks {
    data class Segment(val text: String, val url: String? = null)

    private val urlRegex = Regex("""\b(?:https?://|www\.)[^\s<>"]+""", RegexOption.IGNORE_CASE)
    private val validRegex = Regex("""^(?:https?://|www\.)[^./\s]+\S*$""", RegexOption.IGNORE_CASE)
    private const val TRAILING = ".,;:!?'\"»”’…*_~"
    private val brackets = listOf('(' to ')', '[' to ']', '{' to '}')

    fun split(text: String): List<Segment> {
        val segments = mutableListOf<Segment>()
        var at = 0
        for (match in urlRegex.findAll(text)) {
            if (match.range.first < at) continue
            val url = trim(match.value)
            if (!validRegex.matches(url)) continue
            if (match.range.first > at) segments += Segment(text.substring(at, match.range.first))
            segments += Segment(url, if (url.startsWith("www.", ignoreCase = true)) "https://$url" else url)
            at = match.range.first + url.length
        }
        if (at < text.length) segments += Segment(text.substring(at))
        return segments.ifEmpty { listOf(Segment(text)) }
    }

    private fun trim(value: String): String {
        var url = value
        while (url.isNotEmpty()) {
            val last = url.last()
            url = when {
                last in TRAILING -> url.dropLast(1)
                brackets.any { (open, close) -> last == close && url.count { it == open } < url.count { it == close } } -> url.dropLast(1)
                else -> return url
            }
        }
        return url
    }
}
