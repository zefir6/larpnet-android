package pl.larpnet.android.ui.notifications

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.jsoup.Jsoup
import pl.larpnet.android.R
import pl.larpnet.android.data.model.Notification
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.ui.common.AvatarImage
import pl.larpnet.android.ui.common.RelativeTime
import pl.larpnet.android.ui.nav.AppDestination
import pl.larpnet.android.ui.nav.TopBarMenuButton
import pl.larpnet.android.ui.theme.larpnetTopAppBarColors
import pl.larpnet.android.ui.common.readableWidth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    onOpenStatus: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onSearch: () -> Unit = {},
    onOpenMessages: () -> Unit = {},
    onOpenChat: () -> Unit = {},
    topBar: List<AppDestination> = emptyList(),
    onOpenTopBarDestination: (AppDestination) -> Unit = {},
) {
    val appContainer = rememberAppContainer()
    val viewModel: NotificationsViewModel = viewModel(
        factory = viewModelFactory {
            initializer { NotificationsViewModel(appContainer.notificationRepository, appContainer.profileRepository) }
        },
    )
    val state = viewModel.uiState
    val listState = rememberLazyListState()
    val chatUnreadCount by appContainer.matrixRepository.unreadCount.collectAsState()

    LaunchedEffect(listState, state.items.size, state.canLoadMore) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { last ->
                if (last != null && state.items.isNotEmpty() && last >= state.items.size - 3) {
                    viewModel.loadMore()
                }
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = larpnetTopAppBarColors(),
                title = { Text(stringResource(R.string.nav_notifications)) },
                navigationIcon = { TopBarMenuButton(topBar, onOpenTopBarDestination) },
                actions = {
                    IconButton(onClick = onOpenChat) {
                        BadgedBox(badge = {
                            if (chatUnreadCount > 0) {
                                Badge { Text(if (chatUnreadCount > 99) "99+" else chatUnreadCount.toString()) }
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = stringResource(R.string.chat_title))
                        }
                    }
                    IconButton(onClick = onOpenMessages) {
                        Icon(Icons.Filled.MailOutline, contentDescription = stringResource(R.string.messages_title))
                    }
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search_title))
                    }
                    TextButton(
                        onClick = viewModel::clearAll,
                        colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                    ) {
                        Text(stringResource(R.string.notifications_clear))
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                state.isLoading && state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

                state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.notifications_empty))
                }

                else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize().readableWidth()) {
                    items(state.items, key = { it.id }) { notification ->
                        NotificationRow(
                            notification = notification,
                            selfAccountId = state.selfAccountId,
                            onClick = {
                                val statusId = notification.status?.id
                                if (statusId != null) onOpenStatus(statusId) else onOpenProfile(notification.account.id)
                            },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(notification: Notification, selfAccountId: String?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        AvatarImage(url = notification.account.avatar, contentDescription = notification.account.displayName)
        Column(modifier = Modifier.padding(start = 12.dp)) {
            Text(
                text = "${notification.account.displayName.ifBlank { notification.account.username }} " +
                    notificationTypeLabel(notification, selfAccountId),
                style = MaterialTheme.typography.bodyLarge,
            )
            RelativeTime(notification.createdAt)
            notification.status?.let { status ->
                if (status.content.isNotBlank()) {
                    Text(
                        text = status.spoilerText.ifBlank { Jsoup.parse(status.content).text().take(140) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/**
 * For `favourite`/`reblog`, Friendica's notification API only ever embeds the *thread's* status
 * -- for a reaction to a reply (not the thread's own root post), that's someone else's post, not
 * the user's (there's no way to ask the API which specific reply was reacted to). Saying
 * "favourited your post" would be flatly wrong in that case, so this checks whether the embedded
 * status is actually authored by the logged-in user ([selfAccountId]) before claiming it's theirs.
 */
@Composable
private fun notificationTypeLabel(notification: Notification, selfAccountId: String?): String {
    val isOwnStatus = notification.status?.account?.id != null && notification.status.account.id == selfAccountId
    return when (notification.type) {
        "favourite" -> stringResource(if (isOwnStatus) R.string.notification_favourite else R.string.notification_favourite_reply)
        "reblog" -> stringResource(if (isOwnStatus) R.string.notification_reblog else R.string.notification_reblog_reply)
        "mention" -> stringResource(R.string.notification_mention)
        "follow" -> stringResource(R.string.notification_follow)
        "follow_request" -> stringResource(R.string.notification_follow_request)
        "poll" -> stringResource(R.string.notification_poll)
        "quote", "quoted_update" -> stringResource(R.string.notification_quote)
        else -> stringResource(R.string.notification_generic)
    }
}
