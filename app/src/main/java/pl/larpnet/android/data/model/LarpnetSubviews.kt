package pl.larpnet.android.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The user's own subviews of the Larpnet tab (`GET /api/v1/larpnet/subviews`): their channels
 * from the web's /settings/channels, each applied to the posts started on Larpnet. The built-in
 * "Larpnet" (empty id) and "Wszystko" ([LarpnetSubview.ALL]) are added by the app. The id goes
 * to `timelines/public?local=true&larpnet_subview=` (server: `LarpnetSubview.php`).
 */
@Serializable
data class LarpnetSubviews(
    val channels: List<LarpnetChannel> = emptyList(),
    @SerialName("manage_url") val manageUrl: String? = null,
)

@Serializable
data class LarpnetChannel(
    val id: String,
    val title: String,
    val description: String = "",
)

object LarpnetSubview {
    /** Default: posts started on Larpnet. */
    const val LARPNET = ""
    /** Also threads from outside Larpnet that a Larpnet user replied to. */
    const val ALL = "all"
}
