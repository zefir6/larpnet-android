package pl.larpnet.android.data.matrix

import java.net.URLDecoder
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** Someone in the room who can be @mentioned: [localpart] is their Larpnet login. */
data class MentionCandidate(val userId: String, val name: String, val localpart: String)

/** A mention link in a received message's HTML: who, and the text it shows. */
data class ChatMentionLink(val userId: String, val text: String)

/** A piece of a message body: plain text, or a mention of [userId]. */
data class ChatTextSegment(val text: String, val userId: String? = null)

/** What [ChatMentions.build] found in a message about to be sent. */
data class OutgoingMentions(val html: String, val userIds: List<String>)

/**
 * @mentions in chat (tracker #20) -- the same rules and wire format as the web client's
 * `mentions.js` and iOS's `ChatMentions.swift`: the body keeps "@Name", `formatted_body` links
 * it to `https://matrix.to/#/<mxid>`, and `m.mentions.user_ids` lists who was meant.
 */
object ChatMentions {
    /** "@" at the start or after whitespace, then what has been typed so far (before the caret). */
    private val OPEN_MENTION = Regex("""(^|\s)@([^\s@]{0,30})$""")
    private val TYPED_LOCALPART = Regex("""(^|\s)@([A-Za-z0-9._=\-/]+)""")
    private val LINK = Regex(
        """<a\s[^>]*href=["']https://matrix\.to/#/((?:@|%40)[^"'?]+)[^"']*["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val MX_REPLY = Regex("""<mx-reply>.*?</mx-reply>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val MARKS = Regex("\\p{M}")
    private val SPACES = Regex("\\s+")
    private const val MAX_SUGGESTIONS = 8

    fun localpartOf(userId: String): String = userId.removePrefix("@").substringBefore(':')

    fun fold(s: String): String =
        Normalizer.normalize(s.replace('ł', 'l').replace('Ł', 'L'), Normalizer.Form.NFD)
            .replace(MARKS, "")
            .lowercase(Locale.ROOT)

    fun candidates(members: List<ChatRoomMember>): List<MentionCandidate> {
        val collator = Collator.getInstance(Locale("pl"))
        return members
            .map { MentionCandidate(it.userId, it.displayName, localpartOf(it.userId)) }
            .sortedWith { a, b -> collator.compare(a.name, b.name) }
    }

    /** The open "@query" right before [caret]: its start index (the "@") and the query. */
    fun openQuery(text: String, caret: Int): Pair<Int, String>? {
        val before = text.substring(0, caret.coerceIn(0, text.length))
        val m = OPEN_MENTION.find(before) ?: return null
        val query = m.groupValues[2]
        return (before.length - query.length - 1) to query
    }

    /** Matches the start of any word of the name, or of the login. */
    fun search(candidates: List<MentionCandidate>, query: String): List<MentionCandidate> {
        val q = fold(query)
        return candidates.filter { c ->
            q.isEmpty() || fold(c.localpart).startsWith(q) || fold(c.name).startsWith(q) ||
                fold(c.name).split(SPACES).any { it.startsWith(q) }
        }.take(MAX_SUGGESTIONS)
    }

    private fun escapeHtml(s: String) =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private data class Found(val start: Int, val end: Int, val userId: String)

    /** Mentions in [body]: names [picked] from the suggestions (still in the text) and "@login"
     * typed by hand. Null when there are none. */
    fun build(body: String, picked: List<MentionCandidate>, candidates: List<MentionCandidate>): OutgoingMentions? {
        val byId = candidates.associateBy { it.userId }
        val byLocalpart = candidates.associateBy { it.localpart.lowercase(Locale.ROOT) }
        val found = mutableListOf<Found>()
        fun taken(start: Int, end: Int) = found.any { start < it.end && end > it.start }

        // Longest names first, so "@Ania Nowak" wins over a picked "@Ania".
        for (p in picked.filter { byId.containsKey(it.userId) }.distinctBy { it.userId }.sortedByDescending { it.name.length }) {
            val re = Regex("""(^|\s)(@${Regex.escape(p.name)})(?=$|[\s.,!?;:)])""")
            for (m in re.findAll(body)) {
                val start = m.range.first + m.groupValues[1].length
                val end = start + m.groupValues[2].length
                if (!taken(start, end)) found += Found(start, end, p.userId)
            }
        }
        for (m in TYPED_LOCALPART.findAll(body)) {
            val c = byLocalpart[m.groupValues[2].lowercase(Locale.ROOT)] ?: continue
            val start = m.range.first + m.groupValues[1].length
            val end = start + 1 + m.groupValues[2].length
            if (!taken(start, end)) found += Found(start, end, c.userId)
        }
        if (found.isEmpty()) return null
        found.sortBy { it.start }
        val html = StringBuilder()
        var at = 0
        for (f in found) {
            html.append(escapeHtml(body.substring(at, f.start)))
            html.append("<a href=\"https://matrix.to/#/").append(escapeHtml(f.userId)).append("\">")
                .append(escapeHtml(body.substring(f.start, f.end))).append("</a>")
            at = f.end
        }
        html.append(escapeHtml(body.substring(at)))
        return OutgoingMentions(html.toString().replace("\n", "<br>"), found.map { it.userId }.distinct())
    }

    private fun decodeEntities(s: String) =
        s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")

    /** Mention links in a received message's `formatted_body` (a reply's quoted fallback left out). */
    fun links(html: String?): List<ChatMentionLink> {
        if (html.isNullOrEmpty()) return emptyList()
        val own = MX_REPLY.replace(html, "")
        return LINK.findAll(own).mapNotNull { m ->
            val userId = runCatching { URLDecoder.decode(m.groupValues[1], "UTF-8") }.getOrNull() ?: return@mapNotNull null
            val text = decodeEntities(m.groupValues[2].replace(Regex("<[^>]*>"), "")).trim()
            if (text.isEmpty()) null else ChatMentionLink(userId, text)
        }.toList()
    }

    /** [body] split into text and mention segments, following [links] in order. Element writes
     * the name without "@", Larpnet clients with it; both are found. */
    fun split(body: String, links: List<ChatMentionLink>): List<ChatTextSegment> {
        if (links.isEmpty()) return listOf(ChatTextSegment(body))
        val segments = mutableListOf<ChatTextSegment>()
        var at = 0
        for (link in links) {
            val name = link.text.removePrefix("@")
            var i = body.indexOf("@$name", at)
            var len = name.length + 1
            if (i < 0) {
                i = body.indexOf(name, at)
                len = name.length
            }
            if (i < 0) continue
            if (i > at) segments += ChatTextSegment(body.substring(at, i))
            segments += ChatTextSegment(body.substring(i, i + len), link.userId)
            at = i + len
        }
        if (at < body.length) segments += ChatTextSegment(body.substring(at))
        return segments
    }
}
