package pl.larpnet.android.ui.profile

import org.junit.Assert.assertEquals
import org.junit.Test

class FullSizeAvatarUrlTest {
    @Test fun dropsTheSizeSegment() = assertEquals(
        "https://larpnet.pl/photo/contact/abc-123?ts=1&_v=2",
        fullSizeAvatarUrl("https://larpnet.pl/photo/contact/320/abc-123?ts=1&_v=2"),
    )

    @Test fun leavesOtherUrls() = assertEquals("https://x.social/a.png", fullSizeAvatarUrl("https://x.social/a.png"))
}
