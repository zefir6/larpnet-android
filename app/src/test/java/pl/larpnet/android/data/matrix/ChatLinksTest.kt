package pl.larpnet.android.data.matrix

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatLinksTest {
    private fun urls(text: String) = ChatLinks.split(text).mapNotNull { it.url }

    @Test fun sentencePunctuationStaysOutside() =
        assertEquals(listOf("https://larpnet.pl/profile/x"), urls("zobacz https://larpnet.pl/profile/x."))

    @Test fun balancedBracketsStayInside() =
        assertEquals(listOf("https://pl.wikipedia.org/wiki/Larp_(gra)"), urls("(https://pl.wikipedia.org/wiki/Larp_(gra))"))

    @Test fun wwwGetsHttps() =
        assertEquals(listOf("https://www.larpnet.pl", "http://a.pl/?q=1&b=2"), urls("www.larpnet.pl, i http://a.pl/?q=1&b=2!"))

    @Test fun noFalseLinks() = assertEquals(emptyList<String>(), urls("brak: https:// i www. oraz javascript:alert(1)"))

    @Test fun unmatchedClosingBracket() = assertEquals(listOf("https://a.pl/x"), urls("(zob. https://a.pl/x))."))

    @Test fun textIsKept() = assertEquals("a https://x.pl b", ChatLinks.split("a https://x.pl b").joinToString("") { it.text })
}
