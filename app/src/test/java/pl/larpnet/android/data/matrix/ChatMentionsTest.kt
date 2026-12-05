package pl.larpnet.android.data.matrix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatMentionsTest {
    private val borsuk = MentionCandidate("@borsuk:larpnet.pl", "Borsuk Łąkowy", "borsuk")
    private val ania = MentionCandidate("@ania:larpnet.pl", "Ania", "ania")
    private val all = listOf(borsuk, ania)

    @Test
    fun searchIgnoresDiacriticsAndMatchesWordsAndLogin() {
        assertEquals(listOf(borsuk), ChatMentions.search(all, "lak"))
        assertEquals(listOf(borsuk), ChatMentions.search(all, "bor"))
        assertEquals(2, ChatMentions.search(all, "").size)
    }

    @Test
    fun openQueryOnlyAfterWhitespace() {
        assertEquals(4 to "bo", ChatMentions.openQuery("hej @bo", 7))
        assertNull(ChatMentions.openQuery("mail@bo", 7))
    }

    @Test
    fun buildLinksPickedNamesAndTypedLogins() {
        val body = "Hej @Borsuk Łąkowy, i @ania <b> oraz @nikt"
        val out = ChatMentions.build(body, listOf(borsuk), all)!!
        assertEquals(listOf("@borsuk:larpnet.pl", "@ania:larpnet.pl"), out.userIds)
        assertEquals(
            "Hej <a href=\"https://matrix.to/#/@borsuk:larpnet.pl\">@Borsuk Łąkowy</a>, i " +
                "<a href=\"https://matrix.to/#/@ania:larpnet.pl\">@ania</a> &lt;b&gt; oraz @nikt",
            out.html,
        )
        val links = ChatMentions.links(out.html)
        assertEquals(
            listOf(
                ChatTextSegment("Hej "),
                ChatTextSegment("@Borsuk Łąkowy", "@borsuk:larpnet.pl"),
                ChatTextSegment(", i "),
                ChatTextSegment("@ania", "@ania:larpnet.pl"),
                ChatTextSegment(" <b> oraz @nikt"),
            ),
            ChatMentions.split(body, links),
        )
    }

    @Test
    fun noMentionsGivesNull() {
        assertNull(ChatMentions.build("zwykła wiadomość", emptyList(), all))
    }

    @Test
    fun elementStyleEncodedLinkWithoutAt() {
        val links = ChatMentions.links("<a href=\"https://matrix.to/#/%40borsuk%3Alarpnet.pl\">Borsuk</a>: hi")
        assertEquals(
            listOf(ChatTextSegment("Borsuk", "@borsuk:larpnet.pl"), ChatTextSegment(": hi")),
            ChatMentions.split("Borsuk: hi", links),
        )
    }
}
