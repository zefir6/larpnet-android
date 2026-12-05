package pl.larpnet.android.ui.chat

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import pl.larpnet.android.data.matrix.ChatRoom
import pl.larpnet.android.data.matrix.MatrixRepository

data class ChatUiState(
    val rooms: List<ChatRoom> = emptyList(),
    val isLoading: Boolean = false,
    /** A pull-to-refresh in progress. Material3 only hides the indicator when this goes back
     * from true to false, so it must become true on every pull (tracker #23). */
    val isRefreshing: Boolean = false,
    val error: String? = null,
    /** null once resolved (nothing to show) -- see [MatrixRepository.ensureEncryption]. */
    val recoveryPrompt: MatrixRepository.RecoveryPromptKind? = null,
)

/**
 * Room list for native Matrix chat -- shaped like `ConversationsViewModel` (Friendica DMs),
 * but backed by [MatrixRepository] instead of the Mastodon-API conversations endpoint.
 * Refreshes live via [MatrixRepository.roomListUpdates] (fed by the SDK's own background sync
 * loop) rather than pull-to-refresh alone, since there's no Link-header pagination here to
 * drive a "load more" gesture off of.
 */
class ChatViewModel(private val repository: MatrixRepository) : ViewModel() {

    var uiState by mutableStateOf(ChatUiState())
        private set

    private var subscribedToUpdates = false

    init {
        uiState = uiState.copy(isLoading = true)
        viewModelScope.launch {
            // Runs once per session, before the first room-list load -- see its own doc comment
            // for why leftover duplicate DM rooms exist at all, and how it picks which one
            // survives.
            runCatching { repository.consolidateDuplicateDirectRooms() }
            refresh()
        }
        subscribeToUpdates()
        checkRecovery()
    }

    fun dismissRecoveryPrompt() {
        uiState = uiState.copy(recoveryPrompt = null)
    }

    private fun checkRecovery() {
        viewModelScope.launch {
            // Standard encryption mode unlocks silently with the server-held passphrase; only
            // private mode (or a legacy key on a locked device) yields a prompt here.
            val kind = runCatching { repository.ensureEncryption() }
                .onFailure { Log.w("ChatViewModel", "ensureEncryption failed", it) }
                .getOrNull()
            uiState = uiState.copy(recoveryPrompt = kind)
        }
    }

    fun refresh() = load(pulled = false)

    /** Pull-to-refresh: also asks the sync loop to catch up, so the list shows what's new. */
    fun pullToRefresh() = load(pulled = true)

    private fun load(pulled: Boolean) {
        uiState = uiState.copy(isLoading = uiState.rooms.isEmpty(), isRefreshing = pulled || uiState.isRefreshing, error = null)
        viewModelScope.launch {
            try {
                if (pulled) runCatching { repository.triggerCatchUpSync() }
                uiState = uiState.copy(rooms = repository.rooms(), isLoading = false, isRefreshing = false)
            } catch (e: Exception) {
                uiState = uiState.copy(isLoading = false, isRefreshing = false, error = e.message)
            }
        }
    }

    /** Mutes [roomId] for [durationMillis] (null = until unmuted) from the row's long-press
     * menu. The server's answer is applied to the row at once; sync confirms it shortly after. */
    fun mute(roomId: String, durationMillis: Long?) {
        updateMute { repository.muteRoom(roomId, durationMillis?.let { System.currentTimeMillis() + it }) }
    }

    fun unmute(roomId: String) {
        updateMute { repository.unmuteRoom(roomId) }
    }

    /**
     * "Mark as read" from the row's long-press menu, without opening the thread -- sends the
     * same explicit-event-id read receipt [ChatThreadViewModel.markReadIfVisible] does (not
     * `Timeline.markAsRead`/`Room.markAsRead`, which silently no-op on this app's plain-v2-sync
     * setup, see [ChatTimelineHandle.sendReadReceipt]'s doc comment), just driven headlessly:
     * open the room's timeline only long enough to read its loaded snapshot's newest event id,
     * send the receipt, then close it again.
     */
    fun markAsRead(roomId: String) {
        viewModelScope.launch {
            try {
                val handle = repository.openTimeline(roomId)
                try {
                    handle.messages.value.lastOrNull { it.eventId != null }?.eventId?.let {
                        handle.sendReadReceipt(it)
                    }
                } finally {
                    handle.close()
                }
                // Optimistic, same as mute/unmute above -- the next sync tick confirms it via
                // Synapse's own notification count.
                uiState = uiState.copy(rooms = uiState.rooms.map { if (it.id == roomId) it.copy(unreadCount = 0) else it })
            } catch (e: Exception) {
                uiState = uiState.copy(error = e.message)
            }
        }
    }

    private fun updateMute(call: suspend () -> Map<String, Long?>) {
        viewModelScope.launch {
            try {
                val mutes = call()
                uiState = uiState.copy(
                    rooms = uiState.rooms.map {
                        val muted = it.id in mutes
                        it.copy(muted = muted, mutedUntilMillis = mutes[it.id], unreadCount = if (muted) 0 else it.unreadCount)
                    },
                )
            } catch (e: Exception) {
                uiState = uiState.copy(error = e.message)
            }
        }
    }

    private fun subscribeToUpdates() {
        if (subscribedToUpdates) return
        subscribedToUpdates = true
        viewModelScope.launch {
            repository.roomListUpdates.collect { refresh() }
        }
    }
}
