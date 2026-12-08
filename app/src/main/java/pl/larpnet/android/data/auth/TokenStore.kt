package pl.larpnet.android.data.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Keystore-backed credential storage -- the Android analogue of the sibling macOS app's
 * src-tauri/src/keychain.rs. Holds the instance URL, the cached OAuth client registration
 * (so we don't re-register with the server on every login), and the current access token.
 *
 * There is no refresh token to store: confirmed server-side (src/Module/OAuth/Token.php)
 * that tokens never expire and this server never issues one. The only way a stored token
 * stops working is server-side revocation, surfaced to us as a 401/403 (see AuthInterceptor).
 *
 * If androidx.security:security-crypto is ever unavailable/broken at your Gradle sync
 * (it has shipped from alpha for a long time), swap the SharedPreferences instance below
 * for a plain `context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)` -- still
 * app-private storage, just not Keystore-wrapped.
 */
class TokenStore(context: Context) {
    private val prefs: SharedPreferences = run {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    var instanceBaseUrl: String?
        get() = prefs.getString(KEY_INSTANCE_URL, null)
        set(value) = prefs.edit().putString(KEY_INSTANCE_URL, value).apply()

    var clientId: String?
        get() = prefs.getString(KEY_CLIENT_ID, null)
        set(value) = prefs.edit().putString(KEY_CLIENT_ID, value).apply()

    var clientSecret: String?
        get() = prefs.getString(KEY_CLIENT_SECRET, null)
        set(value) = prefs.edit().putString(KEY_CLIENT_SECRET, value).apply()

    var accessToken: String?
        get() = prefs.getString(KEY_ACCESS_TOKEN, null)
        set(value) = prefs.edit().putString(KEY_ACCESS_TOKEN, value).apply()

    /**
     * One-time secret from an in-app registration that waits for admin approval, traded for the
     * access token once approved (RegistrationRepository.checkApproval) -- no browser login.
     * Only valid with this install's [clientId]/[clientSecret] for [instanceBaseUrl].
     */
    /**
     * Set while the app acts as one of the person's groups or pages
     * ([pl.larpnet.android.data.repository.LinkedAccountsRepository]): that account's token for
     * this app. [accessToken] stays the person's own -- chat and push keep using it -- while
     * ordinary API calls use [apiToken].
     */
    var actingAccessToken: String?
        get() = prefs.getString(KEY_ACTING_ACCESS_TOKEN, null)
        set(value) = prefs.edit().putString(KEY_ACTING_ACCESS_TOKEN, value).apply()

    /** The group or page acted as, JSON of [pl.larpnet.android.data.model.LinkedAccount]. */
    var actingAccountJson: String?
        get() = prefs.getString(KEY_ACTING_ACCOUNT, null)
        set(value) = prefs.edit().putString(KEY_ACTING_ACCOUNT, value).apply()

    /** The token for ordinary API calls: the group's or page's while acting as one. */
    val apiToken: String?
        get() = actingAccessToken ?: accessToken

    var registrationClaim: String?
        get() = prefs.getString(KEY_REGISTRATION_CLAIM, null)
        set(value) = prefs.edit().putString(KEY_REGISTRATION_CLAIM, value).apply()

    /** Stable per-device id for the native Matrix chat session, generated once and reused
     * across launches -- see [pl.larpnet.android.data.matrix.MatrixRepository]. Reusing it
     * makes Synapse re-issue a token for the same device rather than registering a new one.
     * Cleared by [clear]: a different account logging into this device afterward must not
     * inherit it. */
    var matrixDeviceId: String?
        get() = prefs.getString(KEY_MATRIX_DEVICE_ID, null)
        set(value) = prefs.edit().putString(KEY_MATRIX_DEVICE_ID, value).apply()

    /** The current native Matrix session (access token etc.) as JSON -- see
     * `MatrixRepository.notificationPreview`, which restores it to decrypt a chat push without a
     * fresh login or sync when the app process was killed. Rewritten on every login, cleared with
     * [matrixDeviceId]. */
    var matrixSessionJson: String?
        get() = prefs.getString(KEY_MATRIX_SESSION, null)
        set(value) = prefs.edit().putString(KEY_MATRIX_SESSION, value).apply()

    val isLoggedIn: Boolean
        get() = !accessToken.isNullOrBlank() && !instanceBaseUrl.isNullOrBlank()

    /** User-facing push toggle (Settings). Defaults on: "Add notifications" is an explicit ask, and the
     * runtime POST_NOTIFICATIONS prompt (Android 13+) already gives the user a natural off-ramp. */
    var pushEnabled: Boolean
        get() = prefs.getBoolean(KEY_PUSH_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_PUSH_ENABLED, value).apply()

    /** User-facing chat list toggle (Settings) -- shows each conversation's last-activity time
     * next to its row. Defaults on. */
    /** Last one-time local Matrix session reset this install has done -- see
     * `MatrixRepository.discardLocalSession()`. 0 = never. Survives logout on purpose: a reset
     * already done never needs repeating for a later account on the same install. */
    var matrixSessionResetVersion: Int
        get() = prefs.getInt(KEY_MATRIX_SESSION_RESET_VERSION, 0)
        set(value) = prefs.edit().putInt(KEY_MATRIX_SESSION_RESET_VERSION, value).apply()

    /** Last one-time chat timeline cache reset -- see `MatrixRepository.discardEventCache()`. */
    var matrixEventCacheResetVersion: Int
        get() = prefs.getInt(KEY_MATRIX_EVENT_CACHE_RESET_VERSION, 0)
        set(value) = prefs.edit().putInt(KEY_MATRIX_EVENT_CACHE_RESET_VERSION, value).apply()

    var showChatTimestamps: Boolean
        get() = prefs.getBoolean(KEY_SHOW_CHAT_TIMESTAMPS, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_CHAT_TIMESTAMPS, value).apply()

    /** How chat shows people: full name (default), handle (nickname), or both -- see
     * [ChatNameDisplay] and `MatrixRepository.resolvedName`. */
    var chatNameDisplay: ChatNameDisplay
        get() = ChatNameDisplay.fromKey(prefs.getString(KEY_CHAT_NAME_DISPLAY, null))
        set(value) = prefs.edit().putString(KEY_CHAT_NAME_DISPLAY, value.key).apply()

    /** Epoch millis of the last in-app update check (any account) -- see UpdateRepository.checkIfDue. */
    var lastUpdateCheckAt: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_AT, value).apply()

    /** versionCode of the update the user last dismissed the banner for -- see UpdateRepository.dismiss. */
    var dismissedUpdateVersionCode: Int
        get() = prefs.getInt(KEY_DISMISSED_UPDATE_VERSION_CODE, 0)
        set(value) = prefs.edit().putInt(KEY_DISMISSED_UPDATE_VERSION_CODE, value).apply()

    /** Comma-separated [pl.larpnet.android.ui.nav.AppDestination] enum names in each of the three
     * zones -- see [pl.larpnet.android.ui.nav.NavigationLayoutStore]. Null until the user
     * customizes the layout for the first time. `_v2` keys: the previous 2-zone shape (a single
     * `bottom_nav_order` covering a different, smaller destination set with no Chat/Profile/
     * Albums/Media and Notifications as a real bar slot) doesn't map cleanly onto 3 zones, so
     * this deliberately doesn't migrate it -- an existing customization just resets to the new
     * defaults once, same as a fresh install. */
    var navBottomBar: String?
        get() = prefs.getString(KEY_NAV_BOTTOM_BAR, null)
        set(value) = prefs.edit().putString(KEY_NAV_BOTTOM_BAR, value).apply()

    var navTopBar: String?
        get() = prefs.getString(KEY_NAV_TOP_BAR, null)
        set(value) = prefs.edit().putString(KEY_NAV_TOP_BAR, value).apply()

    var navMore: String?
        get() = prefs.getString(KEY_NAV_MORE, null)
        set(value) = prefs.edit().putString(KEY_NAV_MORE, value).apply()

    /** Which default bottom bar order was last applied -- see NavigationLayoutStore. */
    var navDefaultOrder: String?
        get() = prefs.getString(KEY_NAV_DEFAULT_ORDER, null)
        set(value) = prefs.edit().putString(KEY_NAV_DEFAULT_ORDER, value).apply()

    /** Comma-separated last-3 hashtags (no leading '#') the user has published with, most-recent-first
     * -- see [pl.larpnet.android.ui.compose.RecentTagsStore]. Null until first use. */
    var recentTags: String?
        get() = prefs.getString(KEY_RECENT_TAGS, null)
        set(value) = prefs.edit().putString(KEY_RECENT_TAGS, value).apply()

    /** Comma-separated status ids locally hidden from timelines/threads by this device (not a
     * server-side action) -- see [pl.larpnet.android.ui.moderation.LocalPostFilterStore]. */
    var hiddenPostIds: String?
        get() = prefs.getString(KEY_HIDDEN_POST_IDS, null)
        set(value) = prefs.edit().putString(KEY_HIDDEN_POST_IDS, value).apply()

    /** Comma-separated status ids locally blocked from timelines/threads by this device (distinct
     * from blocking the *account*, which is server-side -- see [FriendicaApi.block]) -- see
     * [pl.larpnet.android.ui.moderation.LocalPostFilterStore]. */
    var blockedPostIds: String?
        get() = prefs.getString(KEY_BLOCKED_POST_IDS, null)
        set(value) = prefs.edit().putString(KEY_BLOCKED_POST_IDS, value).apply()

    /** JSON array of [pl.larpnet.android.ui.following.FollowedThread] -- entirely client-side,
     * no server concept of "following a thread" exists. Null until the user follows their first. */
    var followedThreadsJson: String?
        get() = prefs.getString(KEY_FOLLOWED_THREADS, null)
        set(value) = prefs.edit().putString(KEY_FOLLOWED_THREADS, value).apply()

    /** Clears the access token (and app registration, since it's keyed to one instance) on
     * logout / forced re-login. Does NOT touch the Matrix session (crypto store on disk,
     * [matrixDeviceId]) -- that's [pl.larpnet.android.data.matrix.MatrixRepository.clearSession]'s
     * job; every caller of [clear] must also call that, or a second account logging into this
     * device would silently inherit the first account's local Matrix crypto store. */
    fun clear() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_ACTING_ACCESS_TOKEN)
            .remove(KEY_ACTING_ACCOUNT)
            .remove(KEY_CLIENT_ID)
            .remove(KEY_CLIENT_SECRET)
            .apply()
    }

    /** Only [pl.larpnet.android.data.matrix.MatrixRepository.clearSession] calls this. */
    fun clearMatrixDeviceId() {
        prefs.edit().remove(KEY_MATRIX_DEVICE_ID).remove(KEY_MATRIX_SESSION).apply()
    }

    companion object {
        private const val PREFS_NAME = "larpnet_secure_prefs"
        private const val KEY_INSTANCE_URL = "instance_base_url"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_CLIENT_SECRET = "client_secret"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REGISTRATION_CLAIM = "registration_claim"
        private const val KEY_ACTING_ACCESS_TOKEN = "acting_access_token"
        private const val KEY_ACTING_ACCOUNT = "acting_account"
        private const val KEY_MATRIX_DEVICE_ID = "matrix_device_id"
        private const val KEY_MATRIX_SESSION = "matrix_session"
        private const val KEY_MATRIX_SESSION_RESET_VERSION = "matrix_session_reset_version"
        private const val KEY_MATRIX_EVENT_CACHE_RESET_VERSION = "matrix_event_cache_reset_version"
        private const val KEY_PUSH_ENABLED = "push_enabled"
        private const val KEY_SHOW_CHAT_TIMESTAMPS = "show_chat_timestamps"
        private const val KEY_CHAT_NAME_DISPLAY = "chat_name_display"
        private const val KEY_LAST_UPDATE_CHECK_AT = "last_update_check_at"
        private const val KEY_DISMISSED_UPDATE_VERSION_CODE = "dismissed_update_version_code"
        private const val KEY_NAV_BOTTOM_BAR = "nav_bottom_bar_v2"
        private const val KEY_NAV_TOP_BAR = "nav_top_bar_v2"
        private const val KEY_NAV_MORE = "nav_more_v2"
        private const val KEY_NAV_DEFAULT_ORDER = "nav_default_order"
        private const val KEY_RECENT_TAGS = "recent_tags"
        private const val KEY_HIDDEN_POST_IDS = "hidden_post_ids"
        private const val KEY_BLOCKED_POST_IDS = "blocked_post_ids"
        private const val KEY_FOLLOWED_THREADS = "followed_threads"
    }
}

/** Chat name style setting -- [key] is the stored value, same strings as larpnet-iOS's
 * `chat_name_display` UserDefaults key. */
enum class ChatNameDisplay(val key: String) {
    FULL("full"),
    HANDLE("handle"),
    BOTH("both");

    companion object {
        fun fromKey(key: String?): ChatNameDisplay = entries.firstOrNull { it.key == key } ?: FULL
    }
}
