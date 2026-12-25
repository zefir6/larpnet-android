package pl.larpnet.android.ui.directory

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pl.larpnet.android.R
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.ui.common.AccountRow
import pl.larpnet.android.ui.nav.AppDestination
import pl.larpnet.android.ui.nav.NotificationsBellAction
import pl.larpnet.android.ui.nav.TopBarMenuButton
import pl.larpnet.android.ui.theme.larpnetTopAppBarColors
import pl.larpnet.android.ui.common.readableWidth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectoryScreen(
    onOpenProfile: (String) -> Unit,
    topBar: List<AppDestination> = emptyList(),
    onOpenTopBarDestination: (AppDestination) -> Unit = {},
    onOpenNotifications: () -> Unit = {},
) {
    val appContainer = rememberAppContainer()
    val viewModel: DirectoryViewModel = viewModel(
        factory = viewModelFactory {
            initializer { DirectoryViewModel(appContainer.profileRepository) }
        },
    )
    val state = viewModel.uiState
    val listState = rememberLazyListState()
    val current = state.current
    val accounts = state.accounts

    LaunchedEffect(listState, state.category, accounts.size, current.next) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { last ->
                if (last != null && accounts.isNotEmpty() && last >= accounts.size - 3) viewModel.loadMore()
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_directory)) },
                colors = larpnetTopAppBarColors(),
                navigationIcon = { TopBarMenuButton(topBar, onOpenTopBarDestination) },
                actions = { NotificationsBellAction(onOpenNotifications) },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).readableWidth()) {
            // Categories: everyone, your follows and followers, friends of friends, requests
            // (only when there are any), who you don't follow back.
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PeopleCategory.entries
                    .filter { it != PeopleCategory.REQUESTS || state.requestCount > 0 || state.category == it }
                    .forEach { category ->
                        FilterChip(
                            selected = state.category == category,
                            onClick = { viewModel.select(category) },
                            label = {
                                val label = stringResource(category.labelRes)
                                Text(if (category == PeopleCategory.REQUESTS && state.requestCount > 0) "$label (${state.requestCount})" else label)
                            },
                        )
                    }
            }
            PullToRefreshBox(
                isRefreshing = current.isLoading && accounts.isNotEmpty(),
                onRefresh = viewModel::refresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    current.isLoading && accounts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }

                    current.error != null && accounts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(current.error, color = MaterialTheme.colorScheme.error)
                            Button(onClick = viewModel::refresh, modifier = Modifier.padding(top = 8.dp)) {
                                Text(stringResource(R.string.timeline_error_retry))
                            }
                        }
                    }

                    accounts.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(state.category.emptyRes), textAlign = TextAlign.Center)
                    }

                    else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(accounts, key = { it.id }) { account ->
                            if (state.category == PeopleCategory.REQUESTS) {
                                Column {
                                    AccountRow(
                                        account = account,
                                        relationship = null,
                                        onClick = { onOpenProfile(account.id) },
                                        onToggleFollow = {},
                                    )
                                    Row(
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(onClick = { viewModel.answerRequest(account, accept = true) }) {
                                            Text(stringResource(R.string.people_accept))
                                        }
                                        OutlinedButton(onClick = { viewModel.answerRequest(account, accept = true, followBack = true) }) {
                                            Text(stringResource(R.string.people_accept_follow_back))
                                        }
                                        TextButton(onClick = { viewModel.answerRequest(account, accept = false) }) {
                                            Text(stringResource(R.string.people_decline))
                                        }
                                    }
                                }
                            } else {
                                Column {
                                    AccountRow(
                                        account = account,
                                        relationship = state.relationships[account.id],
                                        onClick = { onOpenProfile(account.id) },
                                        onToggleFollow = { viewModel.toggleFollow(account) },
                                    )
                                    val via = state.suggestedVia[account.id]
                                    if (state.category == PeopleCategory.SUGGESTED && !via.isNullOrEmpty()) {
                                        Text(
                                            stringResource(R.string.people_followed_by, via.take(3).joinToString()),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            modifier = Modifier.padding(start = 76.dp, end = 16.dp, bottom = 8.dp),
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        if (current.isLoadingMore) {
                            item {
                                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val PeopleCategory.labelRes: Int
    get() = when (this) {
        PeopleCategory.EVERYONE -> R.string.people_everyone
        PeopleCategory.FOLLOWING -> R.string.people_following
        PeopleCategory.FOLLOWERS -> R.string.people_followers
        PeopleCategory.SUGGESTED -> R.string.people_suggested
        PeopleCategory.REQUESTS -> R.string.people_requests
        PeopleCategory.NOT_FOLLOWING_BACK -> R.string.people_not_following_back
    }

private val PeopleCategory.emptyRes: Int
    get() = when (this) {
        PeopleCategory.EVERYONE -> R.string.directory_empty
        PeopleCategory.FOLLOWING -> R.string.people_following_empty
        PeopleCategory.FOLLOWERS -> R.string.people_followers_empty
        PeopleCategory.SUGGESTED -> R.string.people_suggested_empty
        PeopleCategory.REQUESTS -> R.string.people_requests_empty
        PeopleCategory.NOT_FOLLOWING_BACK -> R.string.people_not_following_back_empty
    }
