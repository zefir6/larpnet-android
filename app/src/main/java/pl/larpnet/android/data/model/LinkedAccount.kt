package pl.larpnet.android.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A group or page the person runs (`GET /api/v1/larpnet/linked_accounts`). The app can act as
 * it with a token from `linkedAccountToken` -- see LinkedAccountsRepository.
 */
@Serializable
data class LinkedAccount(
    val uid: String,
    val username: String,
    @SerialName("display_name") val displayName: String,
    val type: String,
    @SerialName("account_id") val accountId: String = "",
    val url: String = "",
    val avatar: String = "",
) {
    val kind: Kind? get() = Kind.entries.firstOrNull { it.key == type }
    val isGroup: Boolean get() = kind?.isGroup == true

    /** Same values as the server's `User::PUBGROUP` ... `User::NEWSPAGE`. */
    enum class Kind(val key: String, val isGroup: Boolean) {
        Group("group", true),
        GroupRestricted("group-restricted", true),
        GroupPrivate("group-private", true),
        Page("page", false),
        NewsPage("newspage", false),
    }
}

@Serializable
data class LinkedAccountToken(
    @SerialName("access_token") val accessToken: String,
    @SerialName("account_id") val accountId: String = "",
)
