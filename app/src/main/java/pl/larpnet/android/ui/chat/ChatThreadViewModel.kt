package pl.larpnet.android.ui.chat

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import pl.larpnet.android.data.matrix.ChatMentions
import pl.larpnet.android.data.matrix.MentionCandidate
import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.larpnet.android.R
import pl.larpnet.android.ui.common.UploadImageEncoder
import pl.larpnet.android.data.matrix.ChatInvite
import pl.larpnet.android.data.matrix.ChatMessage
import pl.larpnet.android.data.matrix.ChatTimelineHandle
import pl.larpnet.android.data.matrix.MatrixRepository

/**
 * Either an already-known room (opened from the room list, which already has its display
 * name) or a bare Friendica nickname (opened from a profile's "Chat" button or the new-chat
 * picker) -- [ChatThreadViewModel]'s init resolves the latter to a room id itself via
 * [MatrixRepository.openOrCreateDirectRoom], creating the room on first contact.
 */
sealed class ChatThreadTarget {
    data class Room(val id: String, val name: String) : ChatThreadTarget()
    data class Nickname(val nickname: String) : ChatThreadTarget()
}

data class ChatThreadUiState(
    val roomId: String? = null,
    val roomName: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    /** Whether this room has more than one other member -- drives whether message clusters
     * show a sender avatar/name (group chats only; a 1:1's incoming sender is already obvious
     * from the room itself). */
    val isGroup: Boolean = false,
    /** Header avatar: the room's own `mxc://` avatar (groups) or the 1:1 partner's, plus the
     * partner's mxid for the Friendica-photo lookup (see `MatrixAvatarImage`). */
    val avatarUrl: String? = null,
    val peerUserId: String? = null,
    val isLoading: Boolean = false,
    /** The message box, with its caret (for @mention suggestions). */
    val draft: TextFieldValue = TextFieldValue(),
    /** People offered for the "@query" before the caret, empty when none is open. */
    val mentionSuggestions: List<MentionCandidate> = emptyList(),
    /** Bumped each time Reply is picked: the screen focuses the message box and opens the
     * keyboard (tracker #19). */
    val replyFocusRequest: Int = 0,
    val isSending: Boolean = false,
    val error: String? = null,
    /** Set instead of [error] for a failure with a fixed, localized message. */
    val errorRes: Int? = null,
    /** The message the next send replies to (chosen from a message's long-press menu). */
    val replyingTo: ChatMessage? = null,
    /** Set while this room is an invite not accepted yet: the screen shows Accept / Decline
     * instead of the timeline and send box, which can't work before joining. */
    val invite: ChatInvite? = null,
    val isAnsweringInvite: Boolean = false,
    /** The invite was declined: the screen goes back. */
    val declined: Boolean = false,
)

/**
 * Direct port of `ConversationThreadViewModel`'s shape for native Matrix chat: loads a room's
 * timeline, tracks a send box. Unlike Friendica DMs, the timeline here is a live subscription
 * ([ChatTimelineHandle.messages]), not a one-shot fetch -- [onCleared] stops it when this
 * ViewModel (and so the thread screen) goes away, mirroring larpnet-iOS's
 * `ChatThreadViewModel.close()` but tied to the platform's own lifecycle hook instead of a
 * Composable's `onDisappear`.
 */
class ChatThreadViewModel(
    private val target: ChatThreadTarget,
    private val repository: MatrixRepository,
) : ViewModel() {
    /** The room's people for @mentions, and the ones picked from the suggestions since the
     * last send (see [ChatMentions.build]). */
    private var mentionCandidates: List<MentionCandidate> = emptyList()
    private val pickedMentions = mutableListOf<MentionCandidate>()


    var uiState by mutableStateOf(ChatThreadUiState())
        private set

    private var handle: ChatTimelineHandle? = null

    /** Whether the thread screen is resumed (in the foreground) -- read receipts are only sent
     * then, so a message that arrives while the app is in the background stays unread. */
    private var isVisible = false
    private var lastReadMessageId: String? = null
    private var isMarkingRead = false

    init {
        load()
    }

    private fun load() {
        uiState = uiState.copy(isLoading = true, error = null)
        viewModelScope.launch {
            try {
                val roomId = when (target) {
                    is ChatThreadTarget.Room -> {
                        uiState = uiState.copy(roomName = target.name)
                        // Opened from a chat notification, which only knows the room id.
                        if (target.name.isBlank()) {
                            runCatching { repository.roomDisplayName(target.id) }.getOrNull()
                                ?.let { uiState = uiState.copy(roomName = it) }
                        }
                        target.id
                    }
                    is ChatThreadTarget.Nickname -> {
                        uiState = uiState.copy(roomName = target.nickname)
                        val roomId = repository.openOrCreateDirectRoom(target.nickname)
                        // Placeholder only: the nickname is all a profile's "Chat" button knows.
                        // Swap in the same name the room list shows (full name by default).
                        runCatching { repository.roomDisplayName(roomId) }.getOrNull()
                            ?.let { uiState = uiState.copy(roomName = it) }
                        roomId
                    }
                }
                // Opened from a notification (or a remote invite in the list): an invited room
                // has no timeline we can read or send to until it's joined. Local invites are
                // joined straight away, same policy as the room list's acceptLocalInvites.
                val invite = runCatching { repository.pendingInvite(roomId) }.getOrNull()
                if (invite != null) {
                    uiState = uiState.copy(roomName = invite.roomName)
                    if (!invite.isLocal || runCatching { repository.acceptInvite(roomId) }.isFailure) {
                        uiState = uiState.copy(invite = invite, isLoading = false)
                        return@launch
                    }
                    runCatching { repository.roomDisplayName(roomId) }.getOrNull()
                        ?.let { uiState = uiState.copy(roomName = it) }
                }
                openRoom(roomId)
            } catch (e: Exception) {
                uiState = uiState.copy(isLoading = false, error = e.message)
            }
        }
    }

    /** Accept: join, then load the room as usual. */
    fun acceptInvite() {
        val invite = uiState.invite ?: return
        uiState = uiState.copy(isAnsweringInvite = true, error = null)
        viewModelScope.launch {
            try {
                repository.acceptInvite(invite.roomId)
                runCatching { repository.roomDisplayName(invite.roomId) }.getOrNull()
                    ?.let { uiState = uiState.copy(roomName = it) }
                uiState = uiState.copy(invite = null, isAnsweringInvite = false, isLoading = true)
                openRoom(invite.roomId)
            } catch (e: Exception) {
                uiState = uiState.copy(isAnsweringInvite = false, isLoading = false, error = e.message)
            }
        }
    }

    /** Decline: leave the invited room; the screen then goes back. */
    fun declineInvite() {
        val invite = uiState.invite ?: return
        uiState = uiState.copy(isAnsweringInvite = true, error = null)
        viewModelScope.launch {
            try {
                repository.leaveRoom(invite.roomId)
                uiState = uiState.copy(isAnsweringInvite = false, declined = true)
            } catch (e: Exception) {
                uiState = uiState.copy(isAnsweringInvite = false, error = e.message)
            }
        }
    }

    /**
     * Loads a joined room's header and live timeline. The timeline shows as soon as the SDK has
     * any of it; older history is fetched in the background, and the spinner only stays while
     * there's nothing at all and that fetch hasn't finished (tracker #21: it used to wait for
     * three back-pagination pages, without a time limit, before showing anything).
     */
    private suspend fun openRoom(roomId: String) {
        // Header, group flag and @mention candidates: not needed to show messages.
        viewModelScope.launch {
            val info = runCatching { repository.roomInfo(roomId) }.getOrNull() ?: return@launch
            val isGroup = info.isGroup
            val peer = info.members.singleOrNull()?.takeIf { !isGroup }
            mentionCandidates = ChatMentions.candidates(info.members)
            uiState = uiState.copy(isGroup = isGroup, avatarUrl = info.avatarUrl ?: peer?.avatarUrl, peerUserId = peer?.userId)
        }
        val newHandle = repository.openTimeline(roomId, loadHistory = false)
        handle = newHandle
        uiState = uiState.copy(roomId = roomId)
        // Lives as long as the screen -- viewModelScope is cancelled in onCleared().
        viewModelScope.launch {
            newHandle.messages.collect { snapshot ->
                uiState = uiState.copy(messages = snapshot, isLoading = uiState.isLoading && snapshot.isEmpty())
                markReadIfVisible()
            }
        }
        runCatching { newHandle.loadInitialHistory() }
            .onFailure { Log.w("ChatThreadViewModel", "initial history failed", it) }
        uiState = uiState.copy(isLoading = false)
    }

    /** Called by the screen on resume/pause. */
    fun onVisibilityChanged(visible: Boolean) {
        isVisible = visible
        if (visible) {
            lastReadMessageId = null
            markReadIfVisible()
            // The sync loop can sit stalled after a backgrounded spell (Doze); resuming this
            // screen is exactly the moment a reply might be missing, so kick a fresh request
            // rather than trusting whatever cadence the existing loop resumes at on its own.
            // Fire-and-forget: the already-rendered cached state stays on screen either way,
            // this just makes a real update arrive sooner once it lands via the Timeline
            // listener this screen is already subscribed to.
            repository.triggerCatchUpSync()
        }
    }

    /**
     * Read receipt for the newest message, once per new message while on screen. Deliberately
     * does *not* set [lastReadMessageId] until [ChatTimelineHandle.sendReadReceipt] actually
     * succeeds: marking it read locally before the server confirms would permanently poison the
     * `newest == lastReadMessageId` guard above on a transient failure (network hiccup, sync
     * loop mid-restart) -- the room's unread bubble would then never clear until a newer message
     * bumped `newest` to a different id, exactly the "opening the conversation doesn't clear the
     * badge" symptom reported on iOS 2026-10-17 and fixed there the same way.
     */
    private fun markReadIfVisible() {
        if (!isVisible || isMarkingRead || uiState.roomId == null) return
        val newest = uiState.messages.lastOrNull { it.eventId != null }?.eventId ?: return
        if (newest == lastReadMessageId) return
        val activeHandle = handle ?: return
        isMarkingRead = true
        viewModelScope.launch {
            try {
                activeHandle.sendReadReceipt(newest)
                lastReadMessageId = newest
            } catch (e: Exception) {
                // lastReadMessageId left unset on purpose -- see doc comment above. The next
                // message update (or re-opening the thread) retries.
                Log.w("ChatThreadViewModel", "read receipt failed", e)
            } finally {
                isMarkingRead = false
            }
        }
    }

    fun onDraftChange(value: TextFieldValue) {
        val open = if (value.selection.collapsed) ChatMentions.openQuery(value.text, value.selection.start) else null
        val suggestions = open?.let { ChatMentions.search(mentionCandidates, it.second) }.orEmpty()
        uiState = uiState.copy(draft = value, mentionSuggestions = suggestions)
    }

    /** Puts "@Name " in place of the open "@query" and remembers who was meant. */
    fun acceptMention(candidate: MentionCandidate) {
        val draft = uiState.draft
        val open = ChatMentions.openQuery(draft.text, draft.selection.start) ?: return
        val insert = "@" + candidate.name + " "
        val text = draft.text.substring(0, open.first) + insert + draft.text.substring(draft.selection.start)
        pickedMentions += candidate
        uiState = uiState.copy(
            draft = TextFieldValue(text, TextRange(open.first + insert.length)),
            mentionSuggestions = emptyList(),
        )
    }

    fun setReplyingTo(message: ChatMessage?) {
        uiState = uiState.copy(
            replyingTo = message,
            replyFocusRequest = if (message != null) uiState.replyFocusRequest + 1 else uiState.replyFocusRequest,
        )
    }

    /** Adds [key] to [message], or removes yours. Only for messages the server already has. */
    fun toggleReaction(message: ChatMessage, key: String) {
        val activeHandle = handle ?: return
        val eventId = message.eventId ?: return
        viewModelScope.launch {
            try {
                activeHandle.toggleReaction(eventId, key)
            } catch (e: Exception) {
                uiState = uiState.copy(error = e.message)
            }
        }
    }

    fun send() {
        val activeHandle = handle ?: return
        val text = uiState.draft.text.trim()
        if (text.isEmpty() || uiState.isSending) return
        uiState = uiState.copy(isSending = true, error = null, errorRes = null)
        viewModelScope.launch {
            try {
                val replying = uiState.replyingTo
                val replyEventId = replying?.eventId
                val mentions = ChatMentions.build(text, pickedMentions, mentionCandidates)
                if (replyEventId != null) {
                    activeHandle.sendReply(text, replyEventId, mentions, replying.senderId)
                } else {
                    activeHandle.send(text, mentions)
                }
                pickedMentions.clear()
                uiState = uiState.copy(draft = TextFieldValue(), mentionSuggestions = emptyList(), isSending = false, replyingTo = null)
            } catch (e: Exception) {
                uiState = uiState.copy(isSending = false, error = e.message)
            }
        }
    }

    /** Sends a photo from the picker as `m.image`: re-encoded as JPEG and downscaled to at most
     * [MAX_IMAGE_SIDE] px (a full-resolution camera photo is 5-10 MB of mostly wasted upload),
     * then checked against the server's upload limit the way the web composer does. */
    fun sendImage(contentResolver: ContentResolver, uri: Uri) {
        val activeHandle = handle ?: return
        if (uiState.isSending) return
        uiState = uiState.copy(isSending = true, error = null, errorRes = null)
        viewModelScope.launch {
            try {
                val jpeg = withContext(Dispatchers.IO) { encodeJpeg(contentResolver, uri) }
                if (jpeg == null) {
                    uiState = uiState.copy(isSending = false, errorRes = R.string.chat_image_unreadable)
                    return@launch
                }
                val limit = runCatching { repository.maxUploadSize() }.getOrNull()
                if (limit != null && jpeg.bytes.size > limit) {
                    uiState = uiState.copy(isSending = false, errorRes = R.string.chat_image_too_large)
                    return@launch
                }
                activeHandle.sendImage(jpeg.bytes, jpeg.width, jpeg.height)
                uiState = uiState.copy(isSending = false)
            } catch (e: Exception) {
                uiState = uiState.copy(isSending = false, error = e.message)
            }
        }
    }

    private class EncodedImage(val bytes: ByteArray, val width: Int, val height: Int)

    /** Upright and sRGB via [UploadImageEncoder] (not every Matrix client honours EXIF
     * orientation or colour profiles), always JPEG. */
    private fun encodeJpeg(contentResolver: ContentResolver, uri: Uri): EncodedImage? = runCatching {
        val bitmap = UploadImageEncoder.decodeSrgb(contentResolver, uri, MAX_IMAGE_SIDE) ?: return@runCatching null
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        EncodedImage(out.toByteArray(), bitmap.width, bitmap.height).also { bitmap.recycle() }
    }.getOrNull()

    override fun onCleared() {
        super.onCleared()
        handle?.close()
    }
}

private const val MAX_IMAGE_SIDE = 2048
