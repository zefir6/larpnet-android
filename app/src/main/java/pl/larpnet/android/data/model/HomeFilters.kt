package pl.larpnet.android.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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

/**
 * The web /network sidebar for this user (`GET /api/v1/larpnet/network/filters`): the widgets
 * they have enabled, in their order, with the web's labels (circles, groups, pages, archives,
 * protocols, account types, channels, saved searches, folders).
 */
@Serializable
data class NetworkFilters(
    val sections: List<NetworkFilterSection> = emptyList(),
)

@Serializable
data class NetworkFilterSection(
    val key: String,
    val title: String,
    val items: List<NetworkFilter> = emptyList(),
    /** Where the web manages this section (circles, channels), if it has such a page. */
    @SerialName("manage_url") val manageUrl: String? = null,
)

/** One sidebar entry; [filter] (`<type>:<value>`) goes to `api/v1/larpnet/network?filter=`. */
@Serializable
data class NetworkFilter(
    val filter: String,
    val title: String,
    val avatar: String? = null,
) {
    /** A channel has its own order, so the view tabs don't apply to it. */
    val isChannel: Boolean get() = filter.startsWith("channel:")
}
