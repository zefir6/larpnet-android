package pl.larpnet.android.data.matrix

import android.util.Log
import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.matrix.rustcomponents.sdk.BackupState
import org.matrix.rustcomponents.sdk.Client
import org.matrix.rustcomponents.sdk.ClientBuilder
import org.matrix.rustcomponents.sdk.CreateRoomParameters
import org.matrix.rustcomponents.sdk.ImageInfo
import org.matrix.rustcomponents.sdk.Encryption
import org.matrix.rustcomponents.sdk.EnableRecoveryProgress
import org.matrix.rustcomponents.sdk.EnableRecoveryProgressListener
import org.matrix.rustcomponents.sdk.HttpPusherData
import org.matrix.rustcomponents.sdk.LatestEventValue
import org.matrix.rustcomponents.sdk.Membership
import org.matrix.rustcomponents.sdk.MediaSource
import org.matrix.rustcomponents.sdk.MembershipState
import org.matrix.rustcomponents.sdk.MessageLikeEventContent
import org.matrix.rustcomponents.sdk.MessageType
import org.matrix.rustcomponents.sdk.MsgLikeKind
import org.matrix.rustcomponents.sdk.NotificationEvent
import org.matrix.rustcomponents.sdk.NotificationProcessSetup
import org.matrix.rustcomponents.sdk.NotificationStatus
import org.matrix.rustcomponents.sdk.PushFormat
import org.matrix.rustcomponents.sdk.PusherIdentifiers
import org.matrix.rustcomponents.sdk.PusherKind
import org.matrix.rustcomponents.sdk.RecoveryState
import org.matrix.rustcomponents.sdk.RecoveryStateListener
import org.matrix.rustcomponents.sdk.Room
import org.matrix.rustcomponents.sdk.RoomMember
import org.matrix.rustcomponents.sdk.RoomPreset
import org.matrix.rustcomponents.sdk.RoomVisibility
import org.matrix.rustcomponents.sdk.ReceiptType
import org.matrix.rustcomponents.sdk.Session
import org.matrix.rustcomponents.sdk.SlidingSyncVersion
import org.matrix.rustcomponents.sdk.SlidingSyncVersionBuilder
import org.matrix.rustcomponents.sdk.SyncListenerV2
import org.matrix.rustcomponents.sdk.SyncResponseV2
import org.matrix.rustcomponents.sdk.SyncSettingsV2
import org.matrix.rustcomponents.sdk.TaskHandle
import org.matrix.rustcomponents.sdk.StateEventContent
import org.matrix.rustcomponents.sdk.TimelineEventContent
import org.matrix.rustcomponents.sdk.TimelineItemContent
import org.matrix.rustcomponents.sdk.VerificationState
import org.matrix.rustcomponents.sdk.VerificationStateListener
import pl.larpnet.android.BuildConfig
import pl.larpnet.android.R
import pl.larpnet.android.data.auth.ChatNameDisplay
import pl.larpnet.android.data.auth.TokenStore
import pl.larpnet.android.network.InstanceUrl
import pl.larpnet.android.data.model.MatrixEncryptionInfo
import pl.larpnet.android.data.model.MatrixLoginResponse
import pl.larpnet.android.data.model.MatrixMuteRequest
import pl.larpnet.android.network.FriendicaApi

/**
 * Owns the MatrixRustSDK `Client` lifecycle for native chat -- the Android counterpart of
 * larpnet-iOS's `MatrixClientStore`. Mirrors the web client's `client/src/matrix.js`
 * (`loginAndStart`) as closely as the native SDK's shape allows:
 *
 * - Login is a *fresh* JWT trade (`POST larpnet_matrix`) + `customLoginWithJwt` on every
 *   launch -- never a persisted access token. Reusing the same [TokenStore.matrixDeviceId]
 *   across launches makes Synapse re-issue a token for the same device rather than
 *   registering a new one, so this is cheap and safe (confirmed against the web client's
 *   identical pattern, and against larpnet-iOS's `MatrixClientStore`).
 * - The crypto/session store on disk (`sessionPaths`), keyed by the Matrix user id, DOES
 *   persist across launches -- that's what makes E2EE history survive a relaunch.
 * - `ClientBuilder.autoEnableCrossSigning` is ON: it runs the SDK's
 *   `bootstrap_cross_signing_if_needed` after login, which uploads cross-signing keys only when
 *   the account has *no* cross-signing identity on the server -- the same first-ever,
 *   UIA-free `device_signing/upload` web's `recovery.js` relies on. Without it an account whose
 *   first chat client was this app got secret storage without cross-signing keys (recovery stuck
 *   at `INCOMPLETE`) until web happened to create them (seen live on test 2026-10-23). It never
 *   replaces an existing identity (that would need UIA these JWT-only accounts don't have).
 *   `autoEnableBackups` stays off, and there's no interactive device-verification (SAS/emoji)
 *   UI, same policy as web
 *   (`addon/larpnet_matrix/CLAUDE.md`'s "Why there's no device-verification UI"). This does NOT
 *   mean no recovery key at all, though: the actual policy (see that same doc, updated once web
 *   shipped user-chosen recovery passphrases) is "no *operator-derivable* key" -- a recovery
 *   key/passphrase the user generates and holds themselves, never sent to or knowable by the
 *   server, is fine and is what [setUpRecovery]/[restoreRecovery]/[resetRecovery] below
 *   implement (mirroring web's `client/src/recovery.js`). Confirmed via a live spike against
 *   test.larpnet.pl (2026-09-25, on iOS -- same underlying Rust crate/FFI shape here) that
 *   `Encryption.enableRecovery()` does NOT hit the same JWT/UIA wall `bootstrapCrossSigning()`
 *   does on web -- it's a plain secret-storage/backup operation, not a cross-signing key upload.
 *
 * Unlike the Swift bindings, every FFI-object-backed type here ([Client], [Room],
 * `Timeline`, [TaskHandle], `TimelineItem`) implements `Disposable`/`AutoCloseable` and leaks
 * native memory if never closed -- there's no ARC on this side. [Room] instances are always
 * used inside a `.use { }` block (or explicitly closed) once whatever's needed from them is
 * read; [Client] is long-lived and closed only in [clearSession]; [TaskHandle] is cancelled
 * *and* closed together, since `cancel()` alone stops the loop but doesn't free the wrapper.
 *
 * ## `rustls-platform-verifier` blocker -- RESOLVED 2026-09-25
 *
 * [ensureClient]'s `ClientBuilder().build()` used to throw
 * `"Expect rustls-platform-verifier to be initialized"` on every real device/emulator run.
 * Earlier investigation here suspected a JNA-vs-JNI_OnLoad native-loading gap and concluded it
 * likely needed real native/NDK work -- that diagnosis was a dead end. The actual root cause,
 * found by reading `matrix-rust-sdk`'s own source
 * (`bindings/matrix-sdk-ffi/src/platform/{mod,android_platform}.rs`): the SDK exposes a public
 * FFI function, `initPlatform(TracingConfiguration, useLightweightTokioRuntime: Boolean)`, that
 * must be called *once*, before building any `Client`. On Android, it internally finds the
 * already-running JVM via `JNI_GetCreatedJavaVMs` (a process-wide JNI API -- no `Context` needs
 * to be passed in, and it doesn't depend on `JNI_OnLoad` firing at all) and calls
 * `rustls_platform_verifier::android::init_hosted()` to wire up the JNI bridge to
 * `org.rustls.platformverifier.CertificateVerifier` (vendored in this repo at
 * `org/rustls/platformverifier/`). This app was simply never calling it -- see
 * [pl.larpnet.android.App]'s `initMatrixPlatform()`, called once from `Application.onCreate()`.
 *
 * Confirmed live on the Android emulator: `ensureClient()` completes, the room list loads real
 * rooms from test.larpnet.pl, an existing E2EE message decrypts to plain text (not the
 * `unableToDecrypt` "🔒" fallback), and sending a fresh message round-trips correctly.
 */
private const val MAX_SERVER_BACKUP_DELETE_ATTEMPTS = 20

/** Bump to make every install discard its local Matrix session once more on its next chat
 * login -- see [MatrixRepository.discardLocalSession]. */
private const val MATRIX_SESSION_RESET_VERSION = 1

/**
 * Sliding sync version for the clients this repository builds. The app itself still syncs with
 * plain v2 ([MatrixRepository.startSyncLoop]); this is only for `NotificationClient`, which
 * decrypts a pushed event through a short native sliding sync (Synapse's
 * `org.matrix.simplified_msc3575`, available on test and prod) and fails instantly with
 * `SlidingSync(VersionIsMissing)` without it. Until 0.28.0 that failure hit *every* chat push,
 * so every one showed the generic "Nowa wiadomość" -- appended as yet another line, which is
 * the ever-growing notification users reported (confirmed on the emulator, 2026-10-18).
 * NATIVE rather than DISCOVER_NATIVE: discovery would fail `build()` (and so all of chat) on a
 * server without it, instead of just the preview.
 */
private val NOTIFICATION_SLIDING_SYNC = SlidingSyncVersionBuilder.NATIVE

/** See [MatrixRepository.startSyncWatchdog]. */
private const val SYNC_WATCHDOG_MIN_MS = 15_000L
private const val SYNC_WATCHDOG_MAX_MS = 120_000L

/** Bump to make every install drop its local timeline cache once -- see
 * [MatrixRepository.discardEventCache]. 1 = caches written before [MatrixRepository.startEventCache]
 * existed, which can be missing messages (2026-10-13). */
private const val MATRIX_EVENT_CACHE_RESET_VERSION = 1

/** Account data holding timed-mute expiries, written by the server's `larpnet_matrix_set_mute()`. */
private const val MUTE_ACCOUNT_DATA = "pl.larpnet.mute_until"

/** What [MatrixRepository.saveSession] persists -- the FFI `Session` itself isn't serializable. */
@Serializable
private data class StoredMatrixSession(
    val accessToken: String,
    val refreshToken: String? = null,
    val userId: String,
    val deviceId: String,
    val homeserverUrl: String,
)

class MatrixRepository(
    private val context: Context,
    private val tokenStore: TokenStore,
    private val apiProvider: () -> FriendicaApi,
) {
    private var client: Client? = null
    private var syncHandle: TaskHandle? = null
    private var syncWatchdog: Job? = null

    /** Guards [ensureClient]'s build-and-login section -- see that function's doc comment for
     * why this is required, not just a defensive nicety. */
    private val clientMutex = Mutex()

    /** Serializes [ensureEncryption]: it now runs at app launch (NavGraph) as well as when the
     * Chat screen opens, and two concurrent runs could both see `pending` + DISABLED and set up
     * recovery twice. */
    private val encryptionMutex = Mutex()

    /** Used only by [deleteAllServerSideBackups] -- a handful of plain authenticated REST calls
     * for a rare, one-shot user action, not worth threading a shared `OkHttpClient` through this
     * class's constructor for. */
    private val backupCleanupHttpClient = OkHttpClient()

    /** nickname (lowercased) -> Friendica display name, from the same `contacts` list the web
     * client's `resolveDisplayName()` uses -- covers anyone who's never opened chat themselves
     * and so has no Matrix displayname yet. */
    private var contactsByLocalpart: Map<String, String> = emptyMap()

    var serverName: String? = null
        private set

    /** This deployment's Matrix push gateway URL (already includes the shared secret as a
     * query param -- see `larpnet_matrix_push_gateway_url()` server-side), or null if the
     * server hasn't got push configured yet. Set once per [ensureClient] login, same lifetime
     * as [serverName]. */
    private var pushGatewayUrl: String? = null

    /** Last known chat encryption mode -- from the login response, refreshed by
     * [fetchEncryptionInfo] and after every mode change. Null = server predates encryption modes
     * (or the call failed): behave like private mode. */
    var encryptionInfo: MatrixEncryptionInfo? = null
        private set

    private val _roomListUpdates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Fires (with no payload -- just a "something changed, go re-fetch" signal) after every
     * sync response lands, so `ChatViewModel` can refresh the room list live. */
    val roomListUpdates: SharedFlow<Unit> = _roomListUpdates.asSharedFlow()

    private val _unreadCount = MutableStateFlow(0)

    /** Number of rooms with unread messages, muted rooms excluded -- the same number Synapse
     * pushes as the badge (`counts.unread`, see friendica-larpnet's larpnet_matrix CLAUDE.md
     * "Chat notifications") and the web bubble shows. Recomputed after every sync (see
     * [startSyncLoop]), so the Chat entry points' badges are live without the chat screen open. */
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    /** A room was read (read receipt sent from this device) or muted -- its chat notification
     * is stale. Wired to `PushNotifications.cancelChat` by `AppContainer`, keeping this data
     * layer free of notification code. */
    @Volatile
    var onRoomCaughtUp: ((roomId: String) -> Unit)? = null

    /** After each sync response's recount: the rooms still unread (joined, not muted, count > 0)
     * and when that state was read. Wired to `PushNotifications.reconcileChat` by `AppContainer`
     * -- how a room read on another device loses its notification here too. */
    @Volatile
    var onUnreadRoomsChanged: ((unreadRoomIds: Set<String>, snapshotAtMillis: Long) -> Unit)? = null

    /** Background work kicked off from sync callbacks (unread recount). */
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val unreadRecountPending = AtomicBoolean(false)
    /** A sync response's recount arrived while another recount ran -- run it once that ends,
     * so a sync response is never left without its [onUnreadRoomsChanged] call. */
    private val syncRecountRequested = AtomicBoolean(false)
    /** [catchUpUnread] callers waiting for the next sync response's [onUnreadRoomsChanged]. */
    private val reconcileWaiters = ConcurrentLinkedQueue<CompletableDeferred<Unit>>()

    /**
     * Logs in if needed (idempotent -- returns the existing client on every call after the
     * first this launch) and makes sure the background sync loop is running.
     *
     * Guarded by [clientMutex]: [ChatViewModel]'s `init` fires `refresh()` (-> [rooms]) and
     * `checkRecovery()` (-> [recoveryPromptKind]) as two separate, un-awaited
     * `viewModelScope.launch { }` coroutines, both of which call this function. Without the
     * lock, a genuinely first-ever login (client still null in both) let both coroutines race
     * past the null-check and each call `ClientBuilder().build()` against the *same*
     * [sessionDirectory] concurrently -- confirmed live: the loser's SQLite migration failed
     * outright with "Failed to run migrations: table \"kv\" already exists" (the winner had
     * just created it moments earlier), leaving chat completely unusable on a fresh
     * account+device. Never surfaced in any earlier testing this session because every prior
     * check happened to run against an *already*-initialized client from an earlier login in
     * the same process, where the `client?.let { return it }` fast path always won before the
     * race window mattered.
     */
    suspend fun ensureClient(): Client = clientMutex.withLock {
        client?.let { return@withLock it }

        val identity = apiProvider().matrixLogin()
        contactsByLocalpart = identity.contacts.associate { it.nickname.lowercase() to it.name }
        val resolvedServerName = identity.userId.substringAfter(':', missingDelimiterValue = "")
            .ifEmpty { error("Malformed Matrix identity: ${identity.userId}") }
        serverName = resolvedServerName
        pushGatewayUrl = identity.pushGatewayUrl
        encryptionInfo = identity.encryption

        if (tokenStore.matrixSessionResetVersion < MATRIX_SESSION_RESET_VERSION) {
            discardLocalSession(identity)
            tokenStore.matrixSessionResetVersion = MATRIX_SESSION_RESET_VERSION
        }

        val sessionDir = sessionDirectory(identity.userId)
        if (tokenStore.matrixEventCacheResetVersion < MATRIX_EVENT_CACHE_RESET_VERSION) {
            discardEventCache(sessionDir)
            tokenStore.matrixEventCacheResetVersion = MATRIX_EVENT_CACHE_RESET_VERSION
        }
        val newClient = ClientBuilder()
            .homeserverUrl(identity.homeserver)
            .sessionPaths(sessionDir.absolutePath, sessionDir.absolutePath)
            .slidingSyncVersionBuilder(NOTIFICATION_SLIDING_SYNC)
            .autoEnableCrossSigning(true)
            .build()
        newClient.customLoginWithJwt(identity.token, "larpnet Android", deviceId())
        saveSession(newClient)
        startEventCache(newClient)

        // One blocking sync before this call returns -- rooms()/getDmRoom()/getRoom() all
        // read local state that only exists once at least one sync has landed. Confirmed
        // against larpnet-iOS's `MatrixClientStore` (same fix, found the same way there: a
        // caller that logs in and immediately checks rooms() races an empty local store
        // without this). The continuous background loop below is what keeps that state live
        // afterward.
        newClient.syncOnceV2(SyncSettingsV2(fullState = true))
        // Fresh store: there was no room to open a timeline on until now. Nothing was cached
        // before this either, so nothing is missing -- an empty cache paginates from the end.
        startEventCache(newClient)

        client = newClient
        startSyncLoop(newClient)
        newClient
    }

    /**
     * One-time local reset, run once per [MATRIX_SESSION_RESET_VERSION] bump on the first chat
     * login after an app update. Version 1 = the move to standard chat encryption mode
     * (2026-10): every account's old encryption identity was wiped server-side
     * (larpnet-config `reset-chat-e2ee.sh`), but this app persists Matrix state locally and
     * never sees deleted account data -- a phone that used chat before would keep its stale
     * copy of the old secret storage and show the one-time "enter your old key" prompt.
     *
     * Same end state as logout's [clearSession]: the old device is logged out server-side
     * (one last JWT login to it, then `logout()` -- the only way to delete a device on these
     * JWT-only accounts, which have no UIA flow for `DELETE /devices`), then the local store
     * and device id are discarded so [ensureClient] continues as a brand-new device. The 60s
     * JWT is reusable within its lifetime, so the caller's fresh login right after still works.
     * Best-effort on the server side: if that logout fails, the local reset still happens.
     */
    private suspend fun discardLocalSession(identity: MatrixLoginResponse) {
        val oldDeviceId = tokenStore.matrixDeviceId
        if (oldDeviceId != null) {
            val dir = sessionDirectory(identity.userId)
            runCatching {
                val old = ClientBuilder()
                    .homeserverUrl(identity.homeserver)
                    .sessionPaths(dir.absolutePath, dir.absolutePath)
                    .build()
                try {
                    old.customLoginWithJwt(identity.token, "larpnet Android", oldDeviceId)
                    old.logout()
                } finally {
                    old.close()
                }
            }.onFailure { Log.w("MatrixRepository", "logging out the old chat device failed", it) }
        }
        File(context.filesDir, "matrix_session").deleteRecursively()
        tokenStore.clearMatrixDeviceId()
    }

    /**
     * Makes the SDK's event cache (where every room timeline reads its events from) start
     * recording synced events. The SDK only does that once some room's timeline has been
     * built, and the plain v2 sync this app uses never builds one -- so everything synced
     * before the first chat was opened in a run went unrecorded. A room that already had
     * cached events then showed those and nothing newer, for good: back-pagination only
     * fills in *before* the oldest cached event (confirmed on the emulator, 2026-10-13: a
     * message received while the app was closed never appeared, even after reopening).
     *
     * The FFI has no direct call for this, so: build one room's timeline and close it right
     * away -- the subscription it starts lasts as long as the client. No-op with no rooms yet.
     */
    private suspend fun startEventCache(client: Client) {
        val rooms = client.rooms()
        try {
            val room = rooms.firstOrNull() ?: return
            runCatching { room.timeline().close() }
                .onFailure { Log.w("MatrixRepository", "starting the event cache failed", it) }
        } finally {
            rooms.forEach { it.close() }
        }
    }

    /** One-time removal of the event cache database (only the timeline cache -- not the
     * crypto or state stores), for caches written before [startEventCache] existed. The SDK
     * recreates it empty and refills it from the server. Must run before the client is built. */
    private fun discardEventCache(sessionDir: File) {
        sessionDir.listFiles { f -> f.name.startsWith("matrix-sdk-event-cache.sqlite3") }
            ?.forEach { it.delete() }
    }

    /** Room ids currently being joined by [acceptLocalInvites] -- [rooms] runs on every sync
     * update, so the same invite would otherwise be joined concurrently several times. */
    private val joiningInvites = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * Auto-accepts invites from other users on this homeserver -- the actual reason "messages
     * never arrive": starting a chat creates an encrypted room and only *invites* the other
     * person, and no client of ours ever joined an invited room (this one didn't even list
     * them, see [rooms]). An invited user sees none of a room's timeline, so the recipient's side
     * stayed empty forever. Invites from other servers are left alone (prod federates;
     * auto-joining arbitrary remote invites would be a spam vector). `Room.join()` marks the room
     * as a DM in our own `m.direct` itself when the invite had `is_direct`, so
     * [openOrCreateDirectRoom] then resolves to the same room. Same policy as the web client's
     * `autoJoinLocalInvites()` and larpnet-iOS's `MatrixClientStore.acceptLocalInvites()`.
     */
    private suspend fun acceptLocalInvites(client: Client) {
        val ownServer = serverName ?: return
        for (room in client.rooms()) {
            room.use {
                if (it.membership() != Membership.INVITED || !joiningInvites.add(it.id())) return@use
                try {
                    val inviter = runCatching { it.inviter() }.getOrNull()?.userId
                    if (inviter != null && inviter.substringAfter(':') == ownServer) {
                        it.join()
                    }
                } catch (e: Exception) {
                    Log.w("MatrixRepository", "auto-joining invite ${it.id()} failed", e)
                } finally {
                    joiningInvites.remove(it.id())
                }
            }
        }
    }

    suspend fun rooms(): List<ChatRoom> {
        val activeClient = ensureClient()
        acceptLocalInvites(activeClient)
        val mutes = muteStates(activeClient)
        val result = mutableListOf<ChatRoom>()
        for (room in activeClient.rooms()) {
            room.use {
                if (it.membership() == Membership.INVITED && it.id() !in joiningInvites) {
                    // Still an invite after acceptLocalInvites: from another server, or the join
                    // failed. Listed so it can be accepted rather than only reachable from a push.
                    val inviter = runCatching { it.inviter() }.getOrNull()
                    result.add(
                        ChatRoom(
                            id = it.id(), name = displayNameFor(it), preview = null,
                            timestampMillis = previewFor(it).second, avatarUrl = it.avatarUrl(),
                            isInvite = true, inviterName = inviter?.let { m -> resolvedName(m.userId, m.displayName) },
                        ),
                    )
                } else if (it.membership() == Membership.JOINED) {
                    val name = displayNameFor(it)
                    val (previewText, timestampMillis) = previewFor(it)
                    val muted = it.id() in mutes
                    val unread = if (muted) 0 else unreadCountOf(it)
                    val avatarUrl = avatarUrlFor(it)
                    val dmPeerUserId = peerUserIdFor(it)
                    val peerUserId = if (it.avatarUrl() == null) dmPeerUserId else null
                    result.add(
                        ChatRoom(
                            id = it.id(), name = name, preview = previewText,
                            timestampMillis = timestampMillis, unreadCount = unread, avatarUrl = avatarUrl,
                            peerUserId = peerUserId, dmPeerUserId = dmPeerUserId,
                            muted = muted, mutedUntilMillis = mutes[it.id()],
                        ),
                    )
                }
            }
        }
        _unreadCount.value = result.count { it.unreadCount > 0 }
        return result.sortedByDescending { it.timestampMillis ?: Long.MIN_VALUE }
    }

    /**
     * Up to [limit] Friendica nicknames (localparts) of the most recently active 1:1 DM
     * partners, most-recent first -- the "most interacted with" proxy the new-chat picker
     * suggests before any search text is typed. True message-frequency per contact isn't
     * tracked anywhere in this SDK binding (only last-activity timestamp is available per room,
     * via [rooms], which this reuses); recency is the pragmatic signal actually available.
     */
    suspend fun suggestedDmNicknames(limit: Int): List<String> {
        val seen = LinkedHashSet<String>()
        for (room in rooms()) {
            if (seen.size >= limit) break
            val nickname = room.dmPeerUserId?.let { localpartOf(it) } ?: continue
            seen.add(nickname)
        }
        return seen.toList()
    }

    /**
     * Cleans up the leftover duplicate DM rooms from before [openOrCreateDirectRoom] reliably
     * used `getDmRoom()`/`m.direct` -- same story as the web client's `findOrCreateDirectRoom()`
     * (see its doc comment in `matrix.js`): a client that fails to find an existing DM creates a
     * fresh one instead, and that duplicate is a real, separate room on the server, not just a
     * display glitch. Confirmed live on a real account: the same contact had 4+ separate DM
     * rooms, and which one a given client happened to open depended on lookup order --
     * explaining reports like "this conversation is empty" on one client while another shows
     * real history for what looks like the same person.
     *
     * Run once per session, after login. For every 1:1-shaped room (exactly one other member)
     * grouped by that member: if more than one room has a message, this is ambiguous (possibly
     * two genuinely separate historical conversations) -- leave them all alone, just repoint
     * `m.direct` at whichever was most recently active so new chats go to the right place.
     * Otherwise the one room with a message (or, if none have one, a deterministic pick by room
     * ID) is canonical: point `m.direct` at it and leave the empty duplicates, since a room with
     * no messages has nothing to lose by leaving it (the same action [leaveRoom] already
     * performs on purpose from the room list's own swipe-to-delete).
     */
    suspend fun consolidateDuplicateDirectRooms() {
        val activeClient = runCatching { ensureClient() }.getOrNull() ?: return
        val selfId = runCatching { activeClient.userId() }.getOrNull() ?: return

        val byTarget = mutableMapOf<String, MutableList<Room>>()
        for (room in activeClient.rooms()) {
            if (room.membership() != Membership.JOINED && room.membership() != Membership.INVITED) {
                room.close()
                continue
            }
            val all = mutableListOf<RoomMember>()
            val iterator = runCatching { room.members() }.getOrNull()
            if (iterator != null) {
                while (true) {
                    val chunk = iterator.nextChunk(10u)
                    if (chunk.isNullOrEmpty()) break
                    all.addAll(chunk)
                }
            }
            val active = all.filter { it.membership == MembershipState.Join || it.membership == MembershipState.Invite }
            val other = active.singleOrNull { it.userId != selfId }
            if (active.size != 2 || other == null) {
                room.close()
                continue
            }
            byTarget.getOrPut(other.userId) { mutableListOf() }.add(room)
        }

        for ((targetMxid, roomsForTarget) in byTarget) {
            if (roomsForTarget.size < 2) {
                roomsForTarget.forEach { it.close() }
                continue
            }

            val withTimestamps = roomsForTarget.map { it to previewFor(it) }
            // Checks for a message-shaped event whether or not it's currently decryptable --
            // this device may not have unlocked chat history yet (see the "Unlock chat history"
            // flow), in which case a room with real history still previews as UnableToDecrypt
            // rather than the real text. Both still count as "has content", to avoid
            // misclassifying that room as empty and risking leaving it instead of the
            // actually-empty duplicate.
            val withMessage = withTimestamps.filter { (_, preview) -> preview.first != null }

            val canonical: Room
            val duplicatesToLeave: List<Room>
            when {
                withMessage.size > 1 -> {
                    canonical = withMessage.maxBy { (_, preview) -> preview.second ?: Long.MIN_VALUE }.first
                    duplicatesToLeave = emptyList()
                }
                withMessage.size == 1 -> {
                    canonical = withMessage[0].first
                    duplicatesToLeave = roomsForTarget.filter { it.id() != canonical.id() }
                }
                else -> {
                    val sorted = roomsForTarget.sortedBy { it.id() }
                    canonical = sorted[0]
                    duplicatesToLeave = sorted.drop(1)
                }
            }

            setDirectRoomAccountData(activeClient, targetMxid, canonical.id())

            for (dup in duplicatesToLeave) {
                runCatching { dup.leave() }
            }
            roomsForTarget.forEach { it.close() }
        }
    }

    private suspend fun setDirectRoomAccountData(client: Client, targetMxid: String, roomId: String) {
        val raw = runCatching { client.accountData("m.direct") }.getOrNull()
        val direct = raw?.let { runCatching { Json.decodeFromString<Map<String, List<String>>>(it) }.getOrNull() } ?: emptyMap()
        if (direct[targetMxid] == listOf(roomId)) return
        val updated = direct + (targetMxid to listOf(roomId))
        val encoded = Json.encodeToString(updated)
        runCatching { client.setAccountData("m.direct", encoded) }
    }

    /**
     * Finds the existing 1:1 room with this nickname, or creates one -- same "1:1 == exactly
     * this other member" heuristic and encrypted-by-default behavior as the web client's
     * `findOrCreateDirectRoom()`. [nickname] is a plain Friendica nickname (e.g. from
     * `Account.username`), not a full mxid -- this builds the mxid itself from [serverName],
     * same division of responsibility as `larpnet_matrix_dm_localpart()`'s doc comment
     * describes for the web client.
     */
    suspend fun openOrCreateDirectRoom(nickname: String): String {
        val activeClient = ensureClient()
        val resolvedServerName = serverName ?: error("Not logged in")
        val targetMxid = "@${nickname.lowercase()}:$resolvedServerName"

        activeClient.getDmRoom(targetMxid)?.use { return it.id() }

        return activeClient.createRoom(
            CreateRoomParameters(
                name = null,
                isEncrypted = true,
                isDirect = true,
                visibility = RoomVisibility.Private,
                preset = RoomPreset.PRIVATE_CHAT,
                invite = listOf(targetMxid),
            ),
        )
    }

    /**
     * Members (join+invite, excluding self) plus the raw room-name state event and whether
     * this is a group (more than one other member) -- mirrors the web client's
     * `RoomInfoModal.jsx` (`others`/`isGroup` computed the same way). [ChatRoomInfo.rawName],
     * not `room.displayName()`, because for a 1:1 DM `displayName()` always prefers the other
     * person's own name -- same reason `RoomInfoModal.jsx` hides rename there.
     */
    /** The invite for [roomId] when this account is invited but hasn't joined, else null. */
    suspend fun pendingInvite(roomId: String): ChatInvite? {
        val activeClient = ensureClient()
        return activeClient.getRoom(roomId)?.use { room ->
            if (room.membership() != Membership.INVITED) return@use null
            val inviter = runCatching { room.inviter() }.getOrNull()
            ChatInvite(
                roomId = roomId,
                roomName = displayNameFor(room),
                inviterName = inviter?.let { resolvedName(it.userId, it.displayName) },
                isLocal = inviter != null && serverName != null && inviter.userId.substringAfter(':') == serverName,
            )
        }
    }

    /** Joins [roomId] (accepting its invite). */
    suspend fun acceptInvite(roomId: String) {
        val activeClient = ensureClient()
        val room = activeClient.getRoom(roomId) ?: error("Room not found: $roomId")
        try {
            room.join()
        } finally {
            room.close()
        }
    }

    /** The same name the room list shows for [roomId] (see [displayNameFor]). */
    suspend fun roomDisplayName(roomId: String): String? {
        val activeClient = ensureClient()
        return activeClient.getRoom(roomId)?.use { displayNameFor(it) }
    }

    suspend fun roomInfo(roomId: String): ChatRoomInfo {
        val activeClient = ensureClient()
        val room = activeClient.getRoom(roomId) ?: error("Room not found: $roomId")
        return try {
            val selfId = activeClient.userId()
            val iterator = room.members()
            val all = mutableListOf<RoomMember>()
            while (true) {
                val chunk = iterator.nextChunk(100u)
                if (chunk.isNullOrEmpty()) break
                all.addAll(chunk)
            }
            val others = all.filter {
                (it.membership == MembershipState.Join || it.membership == MembershipState.Invite) && it.userId != selfId
            }
            val members = others.map {
                ChatRoomMember(userId = it.userId, displayName = resolvedName(it.userId, it.displayName), avatarUrl = it.avatarUrl)
            }
            ChatRoomInfo(
                roomId = roomId, rawName = room.rawName().orEmpty(), isGroup = members.size != 1, members = members,
                avatarUrl = room.avatarUrl(),
            )
        } finally {
            room.close()
        }
    }

    /** Group photo: uploads [jpeg] as the room avatar (`m.room.avatar`). */
    suspend fun setRoomAvatar(roomId: String, jpeg: ByteArray, width: Int, height: Int) {
        val activeClient = ensureClient()
        val room = activeClient.getRoom(roomId) ?: error("Room not found: $roomId")
        val info = ImageInfo(
            height = height.toULong(), width = width.toULong(), mimetype = "image/jpeg",
            size = jpeg.size.toULong(), thumbnailInfo = null, thumbnailSource = null,
            blurhash = null, isAnimated = false,
        )
        try {
            room.uploadAvatar("image/jpeg", jpeg, info)
        } finally {
            info.destroy()
            room.close()
        }
    }

    /** A new encrypted group conversation with [nicknames] (Friendica nicknames) invited. Not a
     * DM (`isDirect = false`), so it never shows up as someone's 1:1 chat. */
    suspend fun createGroupRoom(name: String?, nicknames: List<String>): String {
        val activeClient = ensureClient()
        val resolvedServerName = serverName ?: error("Not logged in")
        return activeClient.createRoom(
            CreateRoomParameters(
                name = name?.trim()?.takeIf { it.isNotEmpty() },
                isEncrypted = true,
                isDirect = false,
                visibility = RoomVisibility.Private,
                preset = RoomPreset.PRIVATE_CHAT,
                invite = nicknames.map { "@${it.lowercase()}:$resolvedServerName" },
            ),
        )
    }

    suspend fun renameRoom(roomId: String, name: String) {
        val activeClient = ensureClient()
        val room = activeClient.getRoom(roomId) ?: error("Room not found: $roomId")
        try {
            room.setName(name)
        } finally {
            room.close()
        }
    }

    /** [nickname] is a plain Friendica nickname, same convention as [openOrCreateDirectRoom]. */
    suspend fun inviteMember(roomId: String, nickname: String) {
        val activeClient = ensureClient()
        val room = activeClient.getRoom(roomId) ?: error("Room not found: $roomId")
        val resolvedServerName = serverName ?: error("Not logged in")
        try {
            room.inviteUserById("@${nickname.lowercase()}:$resolvedServerName")
        } finally {
            room.close()
        }
    }

    suspend fun removeMember(roomId: String, userId: String) {
        val activeClient = ensureClient()
        val room = activeClient.getRoom(roomId) ?: error("Room not found: $roomId")
        try {
            room.kickUser(userId, null)
        } finally {
            room.close()
        }
    }

    suspend fun leaveRoom(roomId: String) {
        val activeClient = ensureClient()
        val room = activeClient.getRoom(roomId) ?: error("Room not found: $roomId")
        try {
            room.leave()
        } finally {
            room.close()
        }
    }

    /**
     * Which recovery prompt (if any) `ChatScreen` should show right after login -- mirrors the
     * web client's `getRecoveryStatus()`/`recoveryPrompt` (`recovery.js`/`App.jsx`).
     * [RecoveryPromptKind.NEEDS_SETUP] means this account has never set up recovery anywhere;
     * [RecoveryPromptKind.NEEDS_RESTORE] means recovery exists (set up on another device, or by
     * this device in a past install) but this device hasn't unlocked it yet. `null` means
     * either it's already unlocked here, or the state is still `UNKNOWN` (nothing to prompt).
     */
    /** [NEEDS_RESTORE_LEGACY]: standard mode, but the account still has the user's own key from
     * before encryption modes existed and this device was never unlocked -- see [ensureEncryption]. */
    enum class RecoveryPromptKind { NEEDS_SETUP, NEEDS_RESTORE, NEEDS_RESTORE_LEGACY }

    /** Thrown by [switchToPrivate]/[switchToStandard] when this device isn't unlocked -- both
     * rotate secret storage via [resetRecovery], which is only clean from a device that already
     * holds the cross-signing private keys. */
    class DeviceLockedException : Exception("Chat history is not unlocked on this device")

    suspend fun fetchEncryptionInfo(): MatrixEncryptionInfo? =
        runCatching { apiProvider().matrixEncryption("get") }.getOrNull()?.also { encryptionInfo = it }

    /**
     * Runs once per session after login (replaces the old unconditional [recoveryPromptKind]
     * prompt). Same decision tree as the web client's `ensureEncryption()`
     * (friendica-larpnet `addon/larpnet_matrix/client/src/encryption.js`) and larpnet-iOS's
     * `MatrixClientStore.ensureEncryption()` -- keep the three in step:
     *
     * - Private mode / no escrow: returns the old manual prompt kind, unchanged.
     * - Standard, `pending`: set up (DISABLED) or force-reset (ENABLED -- migrates a legacy
     *   user-chosen key, re-uploading this device's own keys) with the server passphrase, then
     *   confirm. INCOMPLETE: try restoring with it (another device may have applied it already);
     *   otherwise [RecoveryPromptKind.NEEDS_RESTORE_LEGACY] -- never reset from a locked device,
     *   it would create secret storage without the cross-signing keys, and these JWT-only
     *   accounts can't re-create cross-signing (no UIA flow).
     * - Standard, `active`: restore silently if INCOMPLETE -- on failure fall back to the manual
     *   prompt, **never** reset, so a transient error can't wipe history.
     */
    suspend fun ensureEncryption(): RecoveryPromptKind? = encryptionMutex.withLock {
        ensureEncryptionLocked()
    }

    private suspend fun ensureEncryptionLocked(): RecoveryPromptKind? {
        // Lets the post-login cross-signing bootstrap (see the class doc) finish first, so
        // enableRecovery() below stores the cross-signing keys in secret storage too.
        ensureClient().encryption().waitForE2eeInitializationTasks()
        val enc = encryptionInfo
        if (enc == null || !enc.isStandard) {
            return recoveryPromptKind()
        }
        val passphrase = enc.passphrase!!
        val status = waitForRecoveryState()
        val api = apiProvider()

        if (enc.state == MatrixEncryptionInfo.STATE_PENDING) {
            when (status) {
                RecoveryState.DISABLED -> setUpRecovery(passphrase)
                RecoveryState.ENABLED -> resetRecovery(passphrase)
                else -> {
                    if (runCatching { restoreRecovery(passphrase) }.isFailure) {
                        return RecoveryPromptKind.NEEDS_RESTORE_LEGACY
                    }
                }
            }
            encryptionInfo = api.matrixEncryption("confirm")
            return null
        }

        return when (status) {
            RecoveryState.INCOMPLETE ->
                if (runCatching { restoreRecovery(passphrase) }.isSuccess) {
                    storeMissingCrossSigningSecrets(passphrase)
                    null
                } else {
                    RecoveryPromptKind.NEEDS_RESTORE
                }
            RecoveryState.DISABLED -> {
                // Secret storage vanished server-side; recreate it under the same passphrase.
                setUpRecovery(passphrase)
                null
            }
            else -> {
                storeMissingCrossSigningSecrets(passphrase)
                null
            }
        }
    }

    /**
     * One-time repair for accounts whose first chat client was an app build without
     * `autoEnableCrossSigning` (before 0.29.2): their secret storage holds only the backup key,
     * no cross-signing keys. This device has since bootstrapped cross-signing itself (see the
     * class doc), so it re-exports every secret it holds under the same server passphrase --
     * otherwise a new web/iOS device restoring from secret storage would get no cross-signing
     * keys and could never create them (that needs UIA).
     *
     * Non-destructive: with backups already enabled locally, `enableRecovery()` skips the
     * backup entirely and only re-creates secret storage (see [resetRecovery]'s point 2), so
     * nothing here touches the key backup. Skipped unless this device is verified, i.e. holds
     * the cross-signing private keys -- a device without them would rewrite secret storage
     * with nothing new on every launch.
     */
    private suspend fun storeMissingCrossSigningSecrets(passphrase: String) {
        runCatching {
            val activeClient = ensureClient()
            val encryption = activeClient.encryption()
            if (activeClient.accountData("m.cross_signing.master") != null) return
            if (!awaitVerified(encryption)) return
            if (encryption.backupState() != BackupState.ENABLED) return
            encryption.enableRecovery(true, passphrase, NoOpRecoveryProgressListener)
        }.onFailure { Log.w("MatrixRepository", "storing cross-signing keys in secret storage failed", it) }
    }

    /** Right after the cross-signing bootstrap, `verificationState()` still reads UNVERIFIED for
     * a moment (seen live on the first launch after upgrading) -- give it a few seconds to flip. */
    private suspend fun awaitVerified(encryption: Encryption): Boolean {
        val verified = CompletableDeferred<Unit>()
        val handle = encryption.verificationStateListener(object : VerificationStateListener {
            override fun onUpdate(status: VerificationState) {
                if (status == VerificationState.VERIFIED) verified.complete(Unit)
            }
        })
        try {
            if (encryption.verificationState() == VerificationState.VERIFIED) return true
            return withTimeoutOrNull(10_000) { verified.await() } != null
        } finally {
            handle.cancel()
            handle.close()
        }
    }

    /** Standard -> private. Drops the server's copy only AFTER the rotation succeeded (the
     * other order could leave the account behind a passphrase nobody has). Returns the key to
     * show the user once. */
    suspend fun switchToPrivate(passphrase: String?): String {
        requireUnlocked()
        val key = resetRecovery(passphrase)
        encryptionInfo = apiProvider().matrixEncryption("set_private")
        return key
    }

    /** Private -> standard, with a brand-new server passphrase. If the reset fails after
     * `prepare_standard`, the server stays `pending` and the next [ensureEncryption] on any
     * unlocked device finishes the switch. */
    suspend fun switchToStandard() {
        requireUnlocked()
        val api = apiProvider()
        val enc = api.matrixEncryption("prepare_standard")
        resetRecovery(enc.passphrase ?: error("Server returned no passphrase"))
        encryptionInfo = api.matrixEncryption("confirm")
    }

    private suspend fun requireUnlocked() {
        ensureClient()
        if (waitForRecoveryState() != RecoveryState.ENABLED) throw DeviceLockedException()
    }

    suspend fun recoveryPromptKind(): RecoveryPromptKind? = when (waitForRecoveryState()) {
        RecoveryState.DISABLED -> RecoveryPromptKind.NEEDS_SETUP
        RecoveryState.INCOMPLETE -> RecoveryPromptKind.NEEDS_RESTORE
        RecoveryState.ENABLED, RecoveryState.UNKNOWN -> null
    }

    /**
     * Sets up recovery for the first time on this account (`RecoveryState.DISABLED`) -- a
     * random key if [passphrase] is null, otherwise derived from the phrase. Returns the
     * encoded recovery key/phrase to show the user once (there's no way to see it again).
     */
    suspend fun setUpRecovery(passphrase: String?): String {
        val activeClient = ensureClient()
        return activeClient.encryption().enableRecovery(true, passphrase, NoOpRecoveryProgressListener)
    }

    /**
     * Unlocks this device's access to existing cross-device history, using either the raw
     * recovery key or the original passphrase -- `Encryption.recover()` accepts either as the
     * same string (the underlying Rust crate's own doc comment gives the exact example
     * `recovery.recover("my recovery key or passphrase")`).
     */
    suspend fun restoreRecovery(input: String) {
        ensureClient().encryption().recover(input)
    }

    /**
     * Resets recovery when the user has forgotten their key/phrase -- same scope as web's
     * `resetRecovery()` (see its doc comment in `client/src/recovery.js`/the addon's
     * `CLAUDE.md`): this is "let me set a new key", not a guarantee that a device which already
     * has the old keys locally loses access to old history.
     *
     * Two distinct problems had to be fixed here, both confirmed by reading the actual Rust
     * source (`Backups`/`Recovery` in `matrix-sdk`), not guessed:
     *
     * 1. **Server-side backup deletion must not trust the local crypto store.**
     *    `Backups::disable()` only deletes the *one* backup version this device's local crypto
     *    store currently happens to know about; it never asks the server what actually exists.
     *    A stale local record (plausible on any account that's been through several earlier
     *    reset attempts) makes disabling "succeed" while an orphaned version remains on the
     *    server, and the next `enableRecovery()` correctly refuses to overwrite it
     *    (`BackupExistsOnServer`). Fixed the same way `matrix-js-sdk` already does it
     *    (`deleteAllKeyBackupVersions()` in `rust-crypto/backup.js`): ask the *server* directly,
     *    in a loop -- "what's the current version? delete it. ask again. repeat until there
     *    isn't one." The Rust SDK's own equivalent (`Backups::disable_and_delete()`) exists but
     *    was never exposed through this FFI, so [deleteAllServerSideBackups] replicates it with
     *    plain authenticated HTTP calls using the session's own access token.
     *
     * 2. **`enableRecovery()` must be told the old backup is gone, not just have it deleted out
     *    from under it.** `Enable`'s Rust source only touches the backup at all when the
     *    *local* `backups().are_enabled()` flag is false -- if a previous session already
     *    activated a backup, that flag stays true regardless of what [deleteAllServerSideBackups]
     *    just did to the server, and `enableRecovery()` silently skips recreating a backup
     *    entirely, rotating only the secret-storage key. Confirmed live: two resets in a row
     *    each returned a distinct-looking "new" recovery key while zero calls touched
     *    `room_keys/version` and the account was left with no working backup at all -- worse
     *    than the original bug, since it also discards whatever backup existed. Fixed by calling
     *    `disableRecovery()` first purely to flip that local flag to false; its own server-side
     *    deletion is the same unreliable one-version attempt as above, which is why
     *    [deleteAllServerSideBackups] still runs unconditionally afterward. `disableRecovery()`
     *    is expected to throw here (e.g. `BackupNotEnabled` when local state was already stale,
     *    exactly the account shape problem 1 fixes) -- read from source that the local flag flips
     *    to `Unknown` before that error ever propagates, so the throw is safe to ignore.
     */
    suspend fun resetRecovery(passphrase: String?): String {
        val activeClient = ensureClient()
        try {
            activeClient.encryption().disableRecovery()
        } catch (e: Exception) {
            // Expected -- see doc comment point 2. The local "backup enabled" flag is already
            // flipped to false by this point regardless of why this threw.
        }
        deleteAllServerSideBackups()
        return activeClient.encryption().enableRecovery(true, passphrase, NoOpRecoveryProgressListener)
    }

    @Serializable
    private data class BackupVersionResponse(val version: String)

    /**
     * Deletes every key-backup version this account has on the server, asking the server fresh
     * each time rather than trusting the SDK's local cache -- see [resetRecovery]'s doc comment
     * for the full "why". Bypasses `Encryption`/`Backups` entirely via plain authenticated
     * Matrix Client-Server API calls, using the already-logged-in session's own access token
     * ([Client.session]) against its own homeserver ([Client.homeserver]) -- no new auth, just
     * the same credentials the SDK is already using internally.
     *
     * Capped at [MAX_SERVER_BACKUP_DELETE_ATTEMPTS] rounds as a sanity backstop against a
     * genuinely pathological server response -- never expected to matter in practice.
     */
    private suspend fun deleteAllServerSideBackups() {
        val activeClient = ensureClient()
        val accessToken = activeClient.session().accessToken
        val homeserver = activeClient.homeserver().trimEnd('/')
        val json = Json { ignoreUnknownKeys = true }
        val versionUrl = "$homeserver/_matrix/client/v3/room_keys/version"

        fun authedRequest(url: String) = Request.Builder().url(url).header("Authorization", "Bearer $accessToken")

        suspend fun currentVersion(): String? = withContext(Dispatchers.IO) {
            backupCleanupHttpClient.newCall(authedRequest(versionUrl).build()).execute().use { response ->
                when {
                    response.code == 404 -> null
                    response.isSuccessful -> json.decodeFromString<BackupVersionResponse>(response.body!!.string()).version
                    else -> null // Unexpected shape -- don't loop on something we can't interpret.
                }
            }
        }

        for (unused in 0 until MAX_SERVER_BACKUP_DELETE_ATTEMPTS) {
            val version = currentVersion() ?: return
            val deleteUrl = "$homeserver/_matrix/client/v3/room_keys/version/$version"
            val deleted = withContext(Dispatchers.IO) {
                backupCleanupHttpClient.newCall(authedRequest(deleteUrl).delete().build()).execute().use { it.isSuccessful }
            }
            if (!deleted) break // A delete that didn't actually succeed isn't safe to loop past silently.
        }

        // Re-check once more: either we exhausted the attempt cap, or a delete failed above --
        // confirm the end state before deciding whether this is actually a problem.
        if (currentVersion() != null) {
            error("Couldn't clear all server-side key backups before resetting recovery")
        }
    }

    /**
     * [Encryption.recoveryState] starts at `UNKNOWN` right after login until the SDK's
     * background crypto tasks resolve it -- waits for that via [RecoveryStateListener] rather
     * than polling.
     */
    private suspend fun waitForRecoveryState(): RecoveryState {
        val activeClient = ensureClient()
        val encryption = activeClient.encryption()
        return suspendCancellableCoroutine { continuation ->
            // Registers the listener *before* checking the current value (rather than the
            // other way around) so a transition happening in between the two can't be missed.
            val fired = AtomicBoolean(false)
            var handle: TaskHandle? = null
            val listener = object : RecoveryStateListener {
                override fun onUpdate(status: RecoveryState) {
                    if (status == RecoveryState.UNKNOWN) return
                    if (fired.compareAndSet(false, true)) {
                        handle?.cancel()
                        continuation.resume(status)
                    }
                }
            }
            handle = encryption.recoveryStateListener(listener)
            val current = encryption.recoveryState()
            if (current != RecoveryState.UNKNOWN && fired.compareAndSet(false, true)) {
                handle.cancel()
                continuation.resume(current)
            }
        }
    }

    /** [loadHistory]: wait for the first back-pagination before returning (see
     * [ChatTimelineHandle.start]). */
    suspend fun openTimeline(roomId: String, loadHistory: Boolean = true): ChatTimelineHandle {
        val activeClient = ensureClient()
        val room = activeClient.getRoom(roomId) ?: error("Room not found: $roomId")
        val timeline = try {
            room.timeline()
        } finally {
            room.close()
        }
        // Same Friendica-name-first resolution the room list uses (resolvedName, via
        // displayNameFor) -- without this, a per-message sender falls back straight to their
        // bare mxid localpart whenever they haven't set a Matrix displayname yet (the common
        // case for anyone who's never opened chat themselves), instead of the full name the
        // room list already knows how to show.
        val handle = ChatTimelineHandle(
            timeline,
            resolveDisplayName = ::resolvedName,
            ownUserId = runCatching { activeClient.userId() }.getOrNull(),
            onReadReceiptSent = { onRoomCaughtUp?.invoke(roomId) },
        )
        handle.start(loadHistory)
        return handle
    }

    /**
     * Registers this device's FCM token as a Matrix pusher, so Synapse starts calling
     * larpnet_matrix's push gateway for new messages in any room this account is in. A no-op
     * if the server hasn't got the gateway configured yet ([pushGatewayUrl] null) -- same
     * "safe until configured" convention the gateway itself follows.
     *
     * `format = EVENT_ID_ONLY` tells Synapse to never include full event content in the
     * gateway call, matching the gateway's own guarantee independently -- both sides agree
     * message content never reaches Apple/Google, not just this one.
     *
     * `append = false`: replaces any existing pusher for this (app_id, pushkey) pair rather
     * than accumulating duplicates across re-logins/token refreshes -- the pushkey (FCM token)
     * is the actual identity here, not the device id, so there's nothing worth keeping from a
     * previous registration.
     */
    suspend fun registerPusher(pushToken: String) {
        val activeClient = ensureClient()
        val gatewayUrl = pushGatewayUrl ?: return
        activeClient.setPusher(
            identifiers = PusherIdentifiers(pushkey = pushToken, appId = BuildConfig.APPLICATION_ID),
            kind = PusherKind.Http(HttpPusherData(url = gatewayUrl, format = PushFormat.EVENT_ID_ONLY, defaultPayload = "{}")),
            appDisplayName = "Larpnet Android",
            deviceDisplayName = "Larpnet Android",
            profileTag = null,
            lang = context.getString(R.string.push_language),
            append = false,
        )
    }

    /** Called when the user turns off push notifications (Settings) without logging out
     * entirely -- [clearSession]'s own `logout()` call already removes every pusher for that
     * device server-side, so this is only needed for the "still logged in, just disabled push"
     * case. */
    suspend fun unregisterPusher(pushToken: String) {
        val activeClient = ensureClient()
        activeClient.deletePusher(PusherIdentifiers(pushkey = pushToken, appId = BuildConfig.APPLICATION_ID))
    }

    /**
     * Decrypts and resolves a single event referenced by a Matrix push (FCM data message, or the
     * ntfy-delivered web pusher on the GitHub build) into what a local notification shows --
     * never the push payload itself, which only ever carries `event_id`/`room_id` (see
     * `larpnet_matrix_push_notify()`'s own doc comment for why). Returns null for anything not
     * worth surfacing (the room/event no longer exists, was redacted, or the push arrived for a
     * room this device has since left/filtered). Throws if it couldn't be decrypted at all, so
     * the caller can still show a generic notification rather than drop the message.
     *
     * Fast path for a killed app (the usual case for a push): instead of [ensureClient]'s full
     * Friendica + Synapse login and blocking full-state sync -- several seconds, easily past
     * FCM's ~10 s window -- this restores the session saved at the last login
     * ([saveSession]) into a short-lived client, fetches and decrypts just this one event, and
     * closes it again. Holds [clientMutex] meanwhile, so the app opening at the same moment
     * waits instead of building a second client on the same store. Falls back to
     * [ensureClient] when there's no usable saved session.
     */
    suspend fun notificationPreview(roomId: String, eventId: String): ChatNotificationContent? {
        client?.let { return previewWith(it, roomId, eventId) }

        val fast = clientMutex.withLock {
            if (client != null) return@withLock null
            val saved = loadSession() ?: return@withLock null
            runCatching {
                val dir = sessionDirectory(saved.userId)
                ClientBuilder()
                    .homeserverUrl(saved.homeserverUrl)
                    .sessionPaths(dir.absolutePath, dir.absolutePath)
                    .slidingSyncVersionBuilder(NOTIFICATION_SLIDING_SYNC)
                    .build()
                    .use { restored ->
                        restored.restoreSession(saved)
                        Result.success(previewWith(restored, roomId, eventId))
                    }
            }.onFailure { Log.w("MatrixRepository", "notification fast path failed, falling back to full login", it) }
                .getOrNull()
        }
        fast?.let { return it.getOrNull() }

        return previewWith(ensureClient(), roomId, eventId)
    }

    private suspend fun previewWith(activeClient: Client, roomId: String, eventId: String): ChatNotificationContent? {
        val item = activeClient.notificationClient(NotificationProcessSetup.MultipleProcesses).use { notificationClient ->
            (notificationClient.getNotification(roomId, eventId) as? NotificationStatus.Event)?.item
        } ?: return null

        // No raw mxid available here to run through resolvedName()'s Friendica-name lookup
        // the way room-list rows do (NotificationSenderInfo only carries a display name, not
        // a user id) -- relying instead on larpnet_matrix_sync_profile()'s own server-side
        // sync (throttled hourly, or via its cron hook for everyone) already having given
        // this sender a real Matrix displayname by the time push notifications matter.
        val senderName = item.senderInfo.displayName?.takeIf { it.isNotBlank() } ?: return null
        val roomName = item.roomInfo.displayName?.takeIf { it.isNotBlank() && !item.roomInfo.isDm }

        // Still encrypted: the room key hadn't arrived when the notification client fetched the
        // event. Shown as a generic placeholder (ChatPush retries, and a later push for the same
        // event swaps in the text) instead of a bare lock.
        val stillEncrypted = (item.event as? NotificationEvent.Timeline)?.event?.content()
            ?.let { (it as? TimelineEventContent.MessageLike)?.content is MessageLikeEventContent.RoomEncrypted } == true
        if (stillEncrypted) {
            return ChatNotificationContent(
                roomId = roomId, eventId = eventId, senderName = senderName, roomName = roomName,
                body = context.getString(R.string.chat_notification_fallback), placeholder = true,
            )
        }

        val body = when (val event = item.event) {
            is NotificationEvent.Invite -> context.getString(R.string.chat_invite_pending)
            is NotificationEvent.Timeline -> {
                val content = event.event.content()
                if (isAddedToRoom(content, activeClient.userId())) context.getString(R.string.chat_notification_added) else bodyFor(content)
            }
        } ?: return null

        return ChatNotificationContent(roomId = roomId, eventId = eventId, senderName = senderName, roomName = roomName, body = body)
    }

    /** Persists [activeClient]'s session for [notificationPreview]'s fast path. Best-effort. */
    private fun saveSession(activeClient: Client) {
        runCatching {
            val session = activeClient.session()
            tokenStore.matrixSessionJson = Json.encodeToString(
                StoredMatrixSession(
                    accessToken = session.accessToken,
                    refreshToken = session.refreshToken,
                    userId = session.userId,
                    deviceId = session.deviceId,
                    homeserverUrl = session.homeserverUrl,
                ),
            )
        }.onFailure { Log.w("MatrixRepository", "saving the Matrix session failed", it) }
    }

    private fun loadSession(): Session? {
        val stored = tokenStore.matrixSessionJson
            ?.let { runCatching { Json.decodeFromString<StoredMatrixSession>(it) }.getOrNull() }
            ?: return null
        if (stored.deviceId != tokenStore.matrixDeviceId) return null
        return Session(
            accessToken = stored.accessToken,
            refreshToken = stored.refreshToken,
            userId = stored.userId,
            deviceId = stored.deviceId,
            homeserverUrl = stored.homeserverUrl,
            oauthData = null,
            slidingSyncVersion = SlidingSyncVersion.NATIVE,
        )
    }

    /**
     * Every muted room id -> epoch millis its mute ends (null = permanent), read from local
     * account data: the per-room override push rules in `m.push_rules` (what
     * `larpnet_matrix_set_mute()` writes, and what Element/the Rust SDK call Mute -- a rule with
     * no `notify` action), and the expiries in `pl.larpnet.mute_until`. Same rule the server's
     * `larpnet_matrix_list_mutes()` and the web client's `isRoomMuted()` apply.
     */
    private suspend fun muteStates(activeClient: Client): Map<String, Long?> {
        val rules = runCatching { activeClient.accountData("m.push_rules") }.getOrNull()
            ?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
            ?: return emptyMap()
        val overrides = (rules["global"] as? JsonObject)?.get("override") as? JsonArray ?: return emptyMap()
        val expiries = runCatching { activeClient.accountData(MUTE_ACCOUNT_DATA) }.getOrNull()
            ?.let { runCatching { Json.parseToJsonElement(it).jsonObject["rooms"]?.jsonObject }.getOrNull() }

        val result = mutableMapOf<String, Long?>()
        for (element in overrides) {
            val rule = element as? JsonObject ?: continue
            val id = (rule["rule_id"] as? JsonPrimitive)?.contentOrNull ?: continue
            if (!id.startsWith("!")) continue
            if ((rule["enabled"] as? JsonPrimitive)?.booleanOrNull == false) continue
            val notifies = (rule["actions"] as? JsonArray)?.any { (it as? JsonPrimitive)?.contentOrNull == "notify" } ?: false
            if (!notifies) {
                result[id] = (expiries?.get(id) as? JsonPrimitive)?.longOrNull
            }
        }
        return result
    }

    /** Mutes [roomId] until [untilMillis] (null = until unmuted) via `POST larpnet_matrix/mute`.
     * The push rule it writes comes back over sync, which refreshes the room list. */
    suspend fun muteRoom(roomId: String, untilMillis: Long?): Map<String, Long?> =
        apiProvider().matrixMute(MatrixMuteRequest(MatrixMuteRequest.ACTION_MUTE, roomId, untilMillis)).mutes
            .also { onRoomCaughtUp?.invoke(roomId) }

    /** Returns the server's updated mute map (same shape as [muteStates]), so a caller can show
     * the change right away instead of waiting for the push rule to come back over sync. */
    suspend fun unmuteRoom(roomId: String): Map<String, Long?> =
        apiProvider().matrixMute(MatrixMuteRequest(MatrixMuteRequest.ACTION_UNMUTE, roomId)).mutes

    /** Muted state of a single room, for the room info screen. */
    suspend fun muteState(roomId: String): Pair<Boolean, Long?> {
        val mutes = muteStates(ensureClient())
        return (roomId in mutes) to mutes[roomId]
    }

    /** Label for a media message (push body and room-list preview), null for text-like ones. */
    private fun mediaLabel(messageType: MessageType): String? = when (messageType) {
        is MessageType.Image -> "📷 " + context.getString(R.string.chat_image)
        is MessageType.File -> "📎 " + context.getString(R.string.chat_media_file)
        is MessageType.Audio -> "🎤 " + context.getString(R.string.chat_media_audio)
        is MessageType.Video -> "🎬 " + context.getString(R.string.chat_media_video)
        else -> null
    }

    /** Our own invite, seen from a room we're already in: the homeserver accepts invites between
     * Larpnet users at once (Synapse `auto_accept_invites`), so by the time the push is handled
     * it's an ordinary state event, not [NotificationEvent.Invite]. */
    private fun isAddedToRoom(content: TimelineEventContent, ownUserId: String): Boolean {
        val member = (content as? TimelineEventContent.State)?.content as? StateEventContent.RoomMemberContent ?: return false
        return member.userId == ownUserId && member.membershipState == MembershipState.Invite
    }

    private fun bodyFor(content: TimelineEventContent): String? {
        val messageLike = (content as? TimelineEventContent.MessageLike)?.content ?: return null
        return when (messageLike) {
            is MessageLikeEventContent.RoomMessage -> when (val messageType = messageLike.messageType) {
                is MessageType.Text -> messageType.content.body
                else -> mediaLabel(messageType) ?: context.getString(R.string.chat_notification_fallback)
            }
            is MessageLikeEventContent.RoomEncrypted -> "🔒"
            else -> null
        }
    }

    /**
     * Called alongside [TokenStore.clear] at logout (see `SettingsScreen`) -- deletes the
     * on-disk crypto store and the persisted device id, so a different account logging into
     * this device next doesn't inherit either. Best-effort server-side `logout()` first (so
     * the device is also cleanly removed from the account -- Synapse deletes that device's
     * pushers as part of this too, so [unregisterPusher] is never needed here), but the local
     * cleanup below runs regardless of whether that network call succeeds.
     */
    fun clearSession() {
        syncWatchdog?.cancel()
        syncWatchdog = null
        syncHandle?.cancel()
        syncHandle?.close()
        syncHandle = null
        contactsByLocalpart = emptyMap()
        serverName = null
        pushGatewayUrl = null

        val oldClient = client
        client = null

        CoroutineScope(Dispatchers.IO).launch {
            val userId = runCatching { oldClient?.userId() }.getOrNull()
            runCatching { oldClient?.logout() }
            oldClient?.close()
            userId?.let { sessionDirectory(it).deleteRecursively() }
        }
        tokenStore.clearMatrixDeviceId()
    }

    private fun startSyncLoop(client: Client) {
        syncHandle?.cancel()
        syncHandle?.close()
        val handle = client.syncV2(
            SyncSettingsV2(fullState = false),
            object : SyncListenerV2 {
                override fun onUpdate(response: SyncResponseV2) {
                    syncRestartBackoffMs = SYNC_WATCHDOG_MIN_MS
                    _roomListUpdates.tryEmit(Unit)
                    scheduleUnreadRecount(client, fromSyncResponse = true)
                }
            },
        )
        syncHandle = handle
        startSyncWatchdog(client, handle)
        // Local state may be stale here (the loop is only just (re)starting, e.g. on a push that
        // arrived before this device synced the event), so this one only refreshes the badge
        // and never reconciles notifications away.
        scheduleUnreadRecount(client, fromSyncResponse = false)
    }

    @Volatile
    private var syncRestartBackoffMs = SYNC_WATCHDOG_MIN_MS

    /**
     * The SDK's `syncV2` loop ends for good on the first failed request ("Sync loop ended with
     * error" -- any network drop: Wi-Fi/mobile handover, Doze, a suspended emulator) and has no
     * error callback; before this, only the next push or thread resume restarted it, so the
     * room list, badge and notification reconcile all went stale in between (confirmed on the
     * emulator, 2026-10-18). Polls [TaskHandle.isFinished] and restarts the loop with backoff
     * (15 s doubling to 2 min, reset by any successful sync response).
     */
    private fun startSyncWatchdog(client: Client, handle: TaskHandle) {
        syncWatchdog?.cancel()
        syncWatchdog = backgroundScope.launch {
            while (true) {
                delay(syncRestartBackoffMs)
                if (this@MatrixRepository.client !== client || syncHandle !== handle) return@launch
                if (runCatching { handle.isFinished() }.getOrDefault(false)) {
                    Log.i("MatrixRepository", "sync loop ended, restarting (backoff ${syncRestartBackoffMs} ms)")
                    syncRestartBackoffMs = (syncRestartBackoffMs * 2).coerceAtMost(SYNC_WATCHDOG_MAX_MS)
                    startSyncLoop(client)
                    return@launch
                }
            }
        }
    }

    /**
     * Fires a brand-new sync request right away instead of waiting on whatever cadence
     * [syncHandle]'s existing long-poll happens to resume at. Doze/background network
     * restrictions can leave that in-flight request stalled for a long time after the process
     * is backgrounded; a chat push's FCM delivery briefly lifts those restrictions
     * (`LarpnetFirebaseMessagingService`'s own doc comment), and resuming a thread screen is
     * another moment worth a fresh attempt. [startSyncLoop] already cancels the stale handle
     * before creating a new one, so calling this repeatedly is safe. No-op before the first
     * login ([client] still null) -- [ensureClient]'s own blocking `syncOnceV2` already covers
     * that case.
     */
    fun triggerCatchUpSync() {
        client?.let { startSyncLoop(it) }
    }

    /**
     * For a `chat_counts` push (unread counts changed, i.e. something was read on another
     * device): syncs now and returns once that sync response's recount has gone to
     * [onUnreadRoomsChanged] -- which removes the notifications of rooms that are now read --
     * or after [timeoutMs]. Logs in first when the process was started just for this push.
     * @return whether the reconcile ran in time.
     */
    suspend fun catchUpUnread(timeoutMs: Long): Boolean {
        val waiter = CompletableDeferred<Unit>()
        reconcileWaiters += waiter
        val done = withTimeoutOrNull(timeoutMs) {
            val existing = client
            if (existing != null) startSyncLoop(existing) else ensureClient()
            waiter.await()
        } != null
        reconcileWaiters -= waiter
        return done
    }

    /**
     * Unread count for one room: Synapse's own notification count from the sync response
     * (`unread_notifications`), which already respects push rules, so a muted room is 0 here.
     * Not `numUnreadMessages`: the SDK computes that client-side from its event cache, which
     * the plain v2 sync used here never fills, so it stayed 0 for every room (confirmed on the
     * emulator against test.larpnet.pl, 2026-10-13).
     */
    private suspend fun unreadCountOf(room: Room): Int =
        runCatching { room.roomInfo().notificationCount.toInt() }.getOrDefault(0)

    /** Recomputes [unreadCount] off the sync callback thread; at most one recount in flight,
     * extra requests while one runs are dropped (the running one reads the latest state, and the
     * next sync response recounts again). Only a recount following a real sync response
     * ([fromSyncResponse]) reports to [onUnreadRoomsChanged]. */
    private fun scheduleUnreadRecount(activeClient: Client, fromSyncResponse: Boolean) {
        if (!unreadRecountPending.compareAndSet(false, true)) {
            if (fromSyncResponse) syncRecountRequested.set(true)
            return
        }
        backgroundScope.launch {
            try {
                val snapshotAt = System.currentTimeMillis()
                val mutes = muteStates(activeClient)
                val unreadRooms = mutableSetOf<String>()
                for (room in activeClient.rooms()) {
                    room.use {
                        if (it.membership() == Membership.JOINED && it.id() !in mutes && unreadCountOf(it) > 0) {
                            unreadRooms += it.id()
                        }
                    }
                }
                _unreadCount.value = unreadRooms.size
                if (fromSyncResponse) {
                    onUnreadRoomsChanged?.invoke(unreadRooms, snapshotAt)
                    while (true) reconcileWaiters.poll()?.complete(Unit) ?: break
                }
            } catch (e: Exception) {
                Log.w("MatrixRepository", "unread recount failed", e)
            } finally {
                unreadRecountPending.set(false)
            }
            if (syncRecountRequested.getAndSet(false)) scheduleUnreadRecount(activeClient, fromSyncResponse = true)
        }
    }

    private fun deviceId(): String {
        tokenStore.matrixDeviceId?.let { return it }
        val generated = UUID.randomUUID().toString()
        tokenStore.matrixDeviceId = generated
        return generated
    }

    /** One app-private subdirectory per Matrix user id -- reused across launches (see this
     * class's own doc comment) and removed wholesale by [clearSession]. */
    private fun sessionDirectory(userId: String): File {
        val safe = userId.removePrefix("@").replace(":", "_")
        val dir = File(context.filesDir, "matrix_session/$safe")
        dir.mkdirs()
        return dir
    }

    /** Everyone in [room] but us (joined or invited, bots excluded). Not `room.heroes()`: under
     * the plain v2 sync this app uses, Synapse sends no room-summary heroes, so `heroes()` was
     * always empty (confirmed on the emulator, 2026-10-14) -- every 1:1 row fell through to the
     * SDK's computed name (the partner's bare localpart, e.g. "borsuk") with initials only.
     * Locally-known members first; the network `/members` fetch only for a room whose member
     * list was never loaded (the SDK caches it afterwards). */
    private suspend fun otherMemberIds(room: Room): List<String> {
        val own = room.ownUserId()
        val local = runCatching { room.activeHumanMemberIdsNoSync() }.getOrDefault(emptyList()).filter { it != own }
        if (local.isNotEmpty()) return local
        return runCatching { room.activeHumanMemberIds() }.getOrDefault(emptyList()).filter { it != own }
    }

    /** The other member of a 1:1 room, null for groups -- used for the Friendica-photo avatar on
     * room-list rows (see [friendicaAvatarUrl]). */
    private suspend fun peerUserIdFor(room: Room): String? = otherMemberIds(room).singleOrNull()

    /** Real room avatar: for a 1:1 DM the room itself rarely has its own avatar set, so fall
     * back to the other person's. */
    private suspend fun avatarUrlFor(room: Room): String? {
        room.avatarUrl()?.let { return it }
        val peer = peerUserIdFor(room) ?: return null
        return runCatching { room.memberAvatarUrl(peer) }.getOrNull()
    }

    /** Fetches a real avatar image's bytes for a `mxc://` URL (a sender's or room's) -- callers
     * decode this into a `Bitmap` and cache it themselves (see `MatrixAvatarImage`); this layer
     * only knows how to talk to the SDK's media loader, not about Compose/caching. */
    suspend fun avatarThumbnail(mxcUrl: String, size: Int = 96): ByteArray {
        val activeClient = ensureClient()
        val source = MediaSource.fromUrl(mxcUrl)
        return activeClient.getMediaThumbnail(source, size.toULong(), size.toULong())
    }

    /** Full bytes of a chat image (see [ChatImage]). Always the original, not a server
     * thumbnail: an encrypted image has no server-side thumbnail, and the apps send none of
     * their own (same as the web client), so callers downscale locally. */
    suspend fun chatImage(image: ChatImage): ByteArray {
        val activeClient = ensureClient()
        return MediaSource.fromJson(image.sourceJson).use { activeClient.getMediaContent(it) }
    }

    /** The homeserver's upload limit (`m.upload.size`), as the web composer checks it. */
    suspend fun maxUploadSize(): Long = ensureClient().getMaxMediaUploadSize().toLong()

    /** Room-list display name -- same algorithm as the web client's `roomDisplayName()`: for
     * a 1:1 DM, the partner's name via [resolvedName] (Friendica name first, so it also covers
     * someone who's never opened chat themselves); for a group, its own name if it has one,
     * else its members' resolved names -- not the SDK's computed name, which is built from the
     * (here always empty, see [otherMemberIds]) heroes and so ends up as bare localparts. */
    private suspend fun displayNameFor(room: Room): String {
        // A room with its own name is a group: use the name even when only one other member is
        // known -- an invite shows us only the inviter, and a group of two has one other member,
        // so both were named after that person and looked like a DM (toperz, 2026-12-04).
        // Direct chats keep the partner's name, even if someone named them.
        room.rawName()?.takeIf { it.isNotBlank() }?.let { name ->
            if (!runCatching { room.isDirect() }.getOrDefault(false)) return name
        }
        val others = otherMemberIds(room)
        if (others.size == 1) {
            val peer = others[0]
            return resolvedName(peer, runCatching { room.memberDisplayName(peer) }.getOrNull())
        }
        room.rawName()?.takeIf { it.isNotBlank() }?.let { return it }
        if (others.isNotEmpty()) {
            // "Both" would read as a wall of "(@...)" in a joined list -- full names only there.
            val mode = tokenStore.chatNameDisplay.let { if (it == ChatNameDisplay.BOTH) ChatNameDisplay.FULL else it }
            val names = others.take(3).map { resolvedName(it, runCatching { room.memberDisplayName(it) }.getOrNull(), mode) }
            return if (others.size > 3) names.joinToString(", ") + " +${others.size - 3}" else names.joinToString(", ")
        }
        room.displayName()?.takeIf { it.isNotBlank() }?.let { return it }
        return "Chat"
    }

    /** Shared by the room-list hero name above and [roomInfo]'s member list: prefer the
     * Friendica name we already know (covers a member who's never opened chat themselves, so
     * has no Matrix displayname yet) over the SDK-reported displayname, then fall back to the
     * bare localpart. */
    private fun resolvedName(
        userId: String,
        fallbackDisplayName: String?,
        mode: ChatNameDisplay = tokenStore.chatNameDisplay,
    ): String {
        val localpart = localpartOf(userId)
        val fullName = contactsByLocalpart[localpart]
            ?: fallbackDisplayName?.takeIf { it.isNotBlank() }
            ?: return localpart ?: userId
        if (localpart == null) return fullName
        return when (mode) {
            ChatNameDisplay.FULL -> fullName
            ChatNameDisplay.HANDLE -> localpart
            ChatNameDisplay.BOTH -> if (fullName.equals(localpart, ignoreCase = true)) fullName else "$fullName (@$localpart)"
        }
    }

    /** Settings' chat name style -- also nudges the room list to re-resolve its names now,
     * rather than only on the next sync. */
    fun setChatNameDisplay(mode: ChatNameDisplay) {
        tokenStore.chatNameDisplay = mode
        _roomListUpdates.tryEmit(Unit)
    }

    /** The Friendica profile photo (80px `/photo/avatar/<nickname>.jpg`) for a user on this
     * homeserver, null for anyone else. Every local Matrix account is a Friendica account whose
     * localpart is the lowercased nickname (`larpnet_matrix_localpart()` server-side), and that
     * photo URL is public -- unlike the SDK's sender/hero profiles, which under plain v2 sync's
     * lazy-loaded members are usually not loaded yet, so a Matrix `avatar_url` alone mostly
     * left chat showing initials only. Same source the web client's `avatarUrlForUserId()` uses. */
    fun friendicaAvatarUrl(userId: String?): String? {
        if (userId == null) return null
        val localpart = localpartOf(userId) ?: return null
        if (userId.substringAfter(':') != serverName) return null
        val base = tokenStore.instanceBaseUrl?.let(InstanceUrl::normalize) ?: return null
        return "${base}photo/avatar/${Uri.encode(localpart)}.jpg"
    }

    /** The Friendica nickname behind a local Matrix user (localpart == lowercased nickname, see
     * [friendicaAvatarUrl]), null for a user on another homeserver -- what the chat screens pass
     * to open that person's profile (resolved via `accounts/lookup`). */
    fun friendicaNickname(userId: String?): String? {
        if (userId == null || userId.substringAfter(':') != serverName) return null
        return localpartOf(userId)
    }

    /** Public Larpnet profile URL (`<instance>/profile/<nickname>`) for a local Matrix user, null
     * otherwise -- what "copy profile link" in chat copies, same as the web client's
     * `profileUrlForUserId()`. */
    fun friendicaProfileUrl(userId: String?): String? {
        val nickname = friendicaNickname(userId) ?: return null
        val base = tokenStore.instanceBaseUrl?.let(InstanceUrl::normalize) ?: return null
        return "${base}profile/${Uri.encode(nickname)}"
    }

    private suspend fun previewFor(room: Room): Pair<String?, Long?> = when (val latest = room.latestEvent()) {
        is LatestEventValue.None -> null to null
        is LatestEventValue.RemoteInvite -> null to latest.timestamp.toLong()
        is LatestEventValue.Remote -> previewText(latest.content) to latest.timestamp.toLong()
        is LatestEventValue.Local -> previewText(latest.content) to latest.timestamp.toLong()
    }

    private fun previewText(content: TimelineItemContent): String? {
        val msgLike = (content as? TimelineItemContent.MsgLike)?.content ?: return null
        return when (val kind = msgLike.kind) {
            is MsgLikeKind.Message -> mediaLabel(kind.content.msgType) ?: kind.content.body
            is MsgLikeKind.UnableToDecrypt -> "🔒"
            else -> null
        }
    }

    private fun localpartOf(mxid: String): String? {
        if (!mxid.startsWith("@")) return null
        val colon = mxid.indexOf(':')
        if (colon < 0) return null
        return mxid.substring(1, colon).lowercase()
    }
}

/** [MatrixRepository.setUpRecovery]/[MatrixRepository.resetRecovery] don't need progress
 * updates -- the caller already shows its own busy state while awaiting the suspend call. */
private object NoOpRecoveryProgressListener : EnableRecoveryProgressListener {
    override fun onUpdate(status: EnableRecoveryProgress) {}
}
