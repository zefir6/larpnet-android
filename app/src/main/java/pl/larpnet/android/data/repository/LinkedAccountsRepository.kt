package pl.larpnet.android.data.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import org.json.JSONObject
import pl.larpnet.android.data.auth.TokenStore
import pl.larpnet.android.data.model.LinkedAccount
import pl.larpnet.android.network.FriendicaApi
import pl.larpnet.android.network.NetworkError
import pl.larpnet.android.network.friendicaJson
import pl.larpnet.android.network.safeApiCall

/**
 * The person's groups and pages, and acting as one of them. While acting,
 * [TokenStore.actingAccessToken] is the group's or page's token: ordinary API calls (timelines,
 * posting, its profile, member requests in Contacts) go out as it, while chat and push stay on
 * the person's own token ([personApi]). The app's screens start over whenever [actingAs]
 * changes (NavGraph keys on it).
 */
class LinkedAccountsRepository(
    private val tokenStore: TokenStore,
    private val personApi: () -> FriendicaApi,
) {
    private val _actingAs = MutableStateFlow(readActing())
    val actingAs: StateFlow<LinkedAccount?> = _actingAs.asStateFlow()

    suspend fun list(): Result<List<LinkedAccount>> =
        safeApiCall { personApi().linkedAccounts().sortedBy { it.displayName.lowercase() } }

    suspend fun create(displayName: String, username: String, kind: LinkedAccount.Kind): Result<LinkedAccount> =
        safeApiCall { personApi().createLinkedAccount(displayName.trim(), username.lowercase(), kind.key) }

    suspend fun actAs(account: LinkedAccount): Result<Unit> =
        safeApiCall { personApi().linkedAccountToken(account.uid) }.map { token ->
            tokenStore.actingAccessToken = token.accessToken
            tokenStore.actingAccountJson = friendicaJson.encodeToString(account)
            _actingAs.value = account
        }

    fun actAsMe() {
        tokenStore.actingAccessToken = null
        tokenStore.actingAccountJson = null
        _actingAs.value = null
    }

    /** After [pl.larpnet.android.network.AuthInterceptor] dropped a token that stopped working. */
    fun refreshActing() {
        _actingAs.value = readActing()
    }

    private fun readActing(): LinkedAccount? {
        if (tokenStore.actingAccessToken == null) return null
        return tokenStore.actingAccountJson?.let { runCatching { friendicaJson.decodeFromString<LinkedAccount>(it) }.getOrNull() }
    }

    companion object {
        /** The server's `error_description` when it sent one (name taken, too short, ...). */
        fun serverMessage(error: Throwable): String? {
            val body = (error as? NetworkError.Http)?.body ?: return null
            return runCatching { JSONObject(body).optString("error_description") }.getOrNull()?.takeIf { it.isNotBlank() }
        }
    }
}
