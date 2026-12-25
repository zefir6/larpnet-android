package pl.larpnet.android.ui.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pl.larpnet.android.R
import pl.larpnet.android.data.model.Account
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.ui.common.AvatarImage
import pl.larpnet.android.ui.theme.larpnetTopAppBarColors
import pl.larpnet.android.ui.common.readableWidth

/** A profile's followers and following, opened from the counts on the profile. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileContactsScreen(
    accountId: String,
    initialTab: ContactsTab,
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit,
) {
    val appContainer = rememberAppContainer()
    val viewModel: ProfileContactsViewModel = viewModel(
        key = "profile_contacts_$accountId",
        factory = viewModelFactory {
            initializer { ProfileContactsViewModel(accountId, initialTab, appContainer.profileRepository) }
        },
    )
    val state = viewModel.uiState
    val current = state.current
    val listState = rememberLazyListState()

    LaunchedEffect(listState, state.tab, current.accounts.size, current.next) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { last ->
                if (last != null && current.accounts.isNotEmpty() && last >= current.accounts.size - 3) viewModel.loadMore()
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = larpnetTopAppBarColors(),
                title = { Text(stringResource(R.string.profile_contacts_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).readableWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ContactsTab.entries.forEach { tab ->
                    FilterChip(
                        selected = state.tab == tab,
                        onClick = { viewModel.select(tab) },
                        label = {
                            Text(
                                stringResource(
                                    if (tab == ContactsTab.FOLLOWERS) R.string.profile_followers else R.string.profile_following,
                                ),
                            )
                        },
                    )
                }
            }
            PullToRefreshBox(
                isRefreshing = current.isLoading && current.accounts.isNotEmpty(),
                onRefresh = viewModel::refresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    current.isLoading && current.accounts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }

                    current.error != null && current.accounts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(current.error, color = MaterialTheme.colorScheme.error)
                            Button(onClick = viewModel::refresh, modifier = Modifier.padding(top = 8.dp)) {
                                Text(stringResource(R.string.timeline_error_retry))
                            }
                        }
                    }

                    current.accounts.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(R.string.profile_contacts_empty),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(current.accounts, key = { it.id }) { account ->
                            ContactRow(account, onClick = { onOpenProfile(account.id) })
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactRow(account: Account, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarImage(url = account.avatar, contentDescription = account.displayName)
        Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
            Text(account.displayName.ifBlank { account.username }, style = MaterialTheme.typography.bodyLarge)
            Text(
                "@${account.acct}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
