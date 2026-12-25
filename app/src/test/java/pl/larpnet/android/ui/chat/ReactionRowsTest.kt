package pl.larpnet.android.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.larpnet.android.data.matrix.ChatReaction

class ReactionRowsTest {
    private val reactions = listOf(
        ChatReaction("👍", count = 2, mine = false, others = listOf("Ania", "Jan")),
        ChatReaction("❤️", count = 2, mine = true, others = listOf("Ola")),
    )

    @Test
    fun allTabListsEveryoneYouFirst() {
        val rows = reactionRows(reactions, you = "Ty")
        assertEquals(listOf("Ty" to "❤️", "Ania" to "👍", "Jan" to "👍", "Ola" to "❤️"), rows.map { it.name to it.key })
        assertEquals(listOf(true, false, false, false), rows.map { it.mine })
    }

    @Test
    fun emojiTabListsOnlyThatEmoji() {
        assertEquals(listOf("Ania", "Jan"), reactionRows(reactions, "Ty", onlyKey = "👍").map { it.name })
        assertEquals(listOf("Ty", "Ola"), reactionRows(reactions, "Ty", onlyKey = "❤️").map { it.name })
    }
}
