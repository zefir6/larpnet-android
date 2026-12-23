package pl.larpnet.android.data.model

/**
 * The home tab ("Strona główna") views, as the tabs of the web's /network page. The value goes
 * to `GET /api/v1/larpnet/network?view=` (server: `LarpnetNetwork.php`).
 */
object HomeView {
    /** Threads by their newest comment, the web default. */
    const val ACTIVITY = "activity"
    /** By when the post arrived here. */
    const val RECEIVED = "received"
    /** By when the post was written. */
    const val CREATED = "created"
    /** Posts that mention or involve you. */
    const val PERSONAL = "personal"
    /** Your bookmarked posts. */
    const val BOOKMARKED = "bookmarked"

    val ALL = listOf(ACTIVITY, RECEIVED, CREATED, PERSONAL, BOOKMARKED)
}
