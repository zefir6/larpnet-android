package pl.larpnet.android.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pl.larpnet.android.R
import pl.larpnet.android.data.matrix.ChatRoom
import pl.larpnet.android.data.matrix.MatrixRepository
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.ui.nav.AppDestination
import pl.larpnet.android.ui.nav.NotificationsBellAction
import pl.larpnet.android.ui.nav.TopBarMenuButton
import pl.larpnet.android.ui.common.MatrixAvatarImage
import pl.larpnet.android.ui.common.RelativeTime
import pl.larpnet.android.ui.theme.LarpnetAccent
import pl.larpnet.android.ui.theme.larpnetTopAppBarColors
import kotlinx.datetime.Instant
import pl.larpnet.android.ui.common.readableWidth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    onOpenRoom: (ChatRoom) -> Unit,
    onNewChat: () -> Unit,
    topBar: List<AppDestination> = emptyList(),
    onOpenTopBarDestination: (AppDestination) -> Unit = {},
    onOpenNotifications: () -> Unit = {},
) {
    val appContainer = rememberAppContainer()
    val viewModel: ChatViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ChatViewModel(appContainer.matrixRepository) }
        },
    )
    val state = viewModel.uiState

    state.recoveryPrompt?.let { kind ->
        RecoveryKeyDialog(
            mode = if (kind == MatrixRepository.RecoveryPromptKind.NEEDS_SETUP) RecoveryKeyMode.SETUP else RecoveryKeyMode.RESTORE,
            repository = appContainer.matrixRepository,
            onDone = viewModel::dismissRecoveryPrompt,
            onSkip = if (kind != MatrixRepository.RecoveryPromptKind.NEEDS_SETUP) viewModel::dismissRecoveryPrompt else null,
            legacy = kind == MatrixRepository.RecoveryPromptKind.NEEDS_RESTORE_LEGACY,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = larpnetTopAppBarColors(),
                title = { Text(stringResource(R.string.chat_title)) },
                navigationIcon = { TopBarMenuButton(topBar, onOpenTopBarDestination) },
                actions = { NotificationsBellAction(onOpenNotifications) },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onNewChat) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.chat_new))
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = viewModel::pullToRefresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            when {
                state.isLoading && state.rooms.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

                state.error != null && state.rooms.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(state.error, color = MaterialTheme.colorScheme.error)
                }

                state.rooms.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.chat_empty))
                }

                else -> LazyColumn(modifier = Modifier.fillMaxSize().readableWidth()) {
                    items(state.rooms, key = { it.id }) { room ->
                        ChatRoomRow(
                            room = room,
                            repository = appContainer.matrixRepository,
                            showTimestamp = appContainer.tokenStore.showChatTimestamps,
                            onClick = { onOpenRoom(room) },
                            onMute = { duration -> viewModel.mute(room.id, duration) },
                            onUnmute = { viewModel.unmute(room.id) },
                            onMarkAsRead = { viewModel.markAsRead(room.id) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

/** Long-press opens the mute menu (unmute, for a muted room) -- same shared per-room mute as
 * the room info screen and the web client. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRoomRow(
    room: ChatRoom,
    repository: MatrixRepository,
    showTimestamp: Boolean,
    onClick: () -> Unit,
    onMute: (Long?) -> Unit,
    onUnmute: () -> Unit,
    onMarkAsRead: () -> Unit,
) {
    val hasUnread = room.unreadCount > 0
    var muteMenuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = { muteMenuOpen = true })
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MuteDurationMenu(
            expanded = muteMenuOpen,
            onDismiss = { muteMenuOpen = false },
            onPick = onMute,
            onUnmute = if (room.muted) onUnmute else null,
            onMarkAsRead = if (hasUnread) onMarkAsRead else null,
        )
        MatrixAvatarImage(avatarUrl = room.avatarUrl, name = room.name, repository = repository, userId = room.peerUserId)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = room.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Medium,
            )
            val preview = if (room.isInvite) {
                room.inviterName?.let { stringResource(R.string.chat_invite_from, it) }
                    ?: stringResource(R.string.chat_invite_pending)
            } else {
                room.preview
            }
            preview?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            if (room.muted) {
                Icon(
                    imageVector = Icons.Filled.NotificationsOff,
                    contentDescription = muteLabel(room.mutedUntilMillis),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
            if (showTimestamp && room.timestampMillis != null) {
                RelativeTime(
                    instant = Instant.fromEpochMilliseconds(room.timestampMillis),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (hasUnread) {
                Text(
                    text = if (room.unreadCount > 99) "99+" else room.unreadCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .background(LarpnetAccent, CircleShape)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }
    }
}
