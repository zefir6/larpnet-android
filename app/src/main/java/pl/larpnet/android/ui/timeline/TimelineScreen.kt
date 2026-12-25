package pl.larpnet.android.ui.timeline

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import pl.larpnet.android.R
import pl.larpnet.android.data.model.Status
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.ui.moderation.PostModerationDialogs
import pl.larpnet.android.ui.moderation.rememberPostModerationHost
import pl.larpnet.android.ui.nav.AppDestination
import pl.larpnet.android.ui.nav.NotificationsBellAction
import pl.larpnet.android.ui.nav.TopBarMenuButton
import pl.larpnet.android.ui.theme.larpnetTopAppBarColors
import pl.larpnet.android.ui.common.readableWidth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(
    kind: TimelineKind,
    onOpenThread: (Status) -> Unit,
    onOpenProfile: (String) -> Unit,
    onReply: (Status) -> Unit,
    onSearch: () -> Unit = {},
    onOpenHashtag: (String) -> Unit = {},
    // Only set for the two tab-root timelines (Home, Local) -- the hashtag timeline is a pushed
    // detail screen and gets neither the top-bar menu nor the notifications shortcut.
    topBar: List<AppDestination> = emptyList(),
    onOpenTopBarDestination: (AppDestination) -> Unit = {},
    onOpenNotifications: (() -> Unit)? = null,
) {
    val appContainer = rememberAppContainer()
    val viewModel: TimelineViewModel = viewModel(
        key = "timeline_$kind",
        factory = viewModelFactory {
            initializer {
                TimelineViewModel(
                    kind,
                    appContainer.timelineRepository,
                    appContainer.statusRepository,
                    appContainer.hiddenPostsStore,
                    appContainer.blockedPostsStore,
                )
            }
        },
    )

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.startPolling()
                Lifecycle.Event.ON_STOP -> viewModel.stopPolling()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val state = viewModel.uiState
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val moderationHost = rememberPostModerationHost(
        appContainer.profileRepository,
        appContainer.hiddenPostsStore,
        appContainer.blockedPostsStore,
        onAccountBlocked = viewModel::removeStatuses,
    )

    LaunchedEffect(listState, state.visibleItems.size, state.canLoadMore) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { lastVisible ->
                if (lastVisible != null && state.visibleItems.isNotEmpty() && lastVisible >= state.visibleItems.size - 3) {
                    viewModel.loadMore()
                }
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = larpnetTopAppBarColors(),
                title = { Text(timelineTitle(kind)) },
                navigationIcon = { TopBarMenuButton(topBar, onOpenTopBarDestination) },
                actions = {
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search_title))
                    }
                    onOpenNotifications?.let { NotificationsBellAction(it) }
                },
            )
        },
    ) { padding ->
    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = viewModel::refresh,
        modifier = Modifier.fillMaxSize().padding(padding),
    ) {
        // Chips, banner and posts share one readable column, so on a tablet they line up.
        Column(modifier = Modifier.fillMaxSize().readableWidth()) {
            if (kind is TimelineKind.Home && state.homeFiltersAvailable) {
                HomeFilterRow(
                    view = state.homeView,
                    filter = state.filter,
                    sections = state.filterSections,
                    onSelectView = { view ->
                        viewModel.selectHomeView(view)
                        scope.launch { listState.scrollToItem(0) }
                    },
                    onSelectFilter = { filter ->
                        viewModel.selectFilter(filter)
                        scope.launch { listState.scrollToItem(0) }
                    },
                )
            }
            if (kind is TimelineKind.Local) {
                SubviewRow(
                    selected = state.subview,
                    channels = state.channels,
                    manageUrl = state.manageChannelsUrl,
                    onSelect = { subview ->
                        viewModel.selectSubview(subview)
                        scope.launch { listState.scrollToItem(0) }
                    },
                )
            }
            NewPostsBanner(
                count = state.pendingNewCount,
                onClick = {
                    viewModel.showPendingNewItems()
                    scope.launch { listState.animateScrollToItem(0) }
                },
            )

            when {
                state.isLoading && state.visibleItems.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }

                state.error != null && state.visibleItems.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.error)
                        Button(onClick = viewModel::loadInitial, modifier = Modifier.padding(top = 8.dp)) {
                            Text(stringResource(R.string.timeline_error_retry))
                        }
                    }
                }

                state.visibleItems.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(R.string.timeline_empty))
                }

                else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(state.visibleItems, key = { it.id }) { status ->
                        StatusCard(
                            status = status,
                            onOpenThread = onOpenThread,
                            onOpenProfile = onOpenProfile,
                            onReply = onReply,
                            onToggleFavourite = viewModel::toggleFavourite,
                            onToggleReblog = viewModel::toggleReblog,
                            onToggleBookmark = viewModel::toggleBookmark,
                            onVotePoll = viewModel::votePoll,
                            moderationActions = moderationHost.actionsFor(status),
                            onOpenHashtag = onOpenHashtag,
                        )
                    }
                    if (state.isLoadingMore) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    }
    PostModerationDialogs(moderationHost)
}

@Composable
private fun timelineTitle(kind: TimelineKind): String = when (kind) {
    is TimelineKind.Home -> stringResource(R.string.nav_home)
    is TimelineKind.Local -> stringResource(R.string.nav_local)
    is TimelineKind.Tag -> "#${kind.hashtag}"
}
