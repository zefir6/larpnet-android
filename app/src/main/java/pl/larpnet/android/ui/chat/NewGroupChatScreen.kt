package pl.larpnet.android.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import pl.larpnet.android.R
import pl.larpnet.android.data.model.Account
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.ui.common.AvatarImage
import pl.larpnet.android.ui.search.SearchViewModel
import pl.larpnet.android.ui.theme.larpnetTopAppBarColors
import pl.larpnet.android.ui.common.readableWidth

/**
 * "New group": pick several people (ticks, not one tap = one 1:1 chat like the new-chat
 * picker), optionally name the group, create it and open it. Same as the iOS app's group mode
 * of `NewChatView`. Only local accounts: Matrix identities exist only for them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewGroupChatScreen(onBack: () -> Unit, onCreated: (roomId: String, name: String) -> Unit) {
    val appContainer = rememberAppContainer()
    val viewModel: SearchViewModel = viewModel(
        factory = viewModelFactory {
            initializer { SearchViewModel(appContainer.profileRepository, matrixRepository = appContainer.matrixRepository) }
        },
    )
    val state = viewModel.uiState
    val selected = remember { mutableStateListOf<Account>() }
    var groupName by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val shown = (if (state.query.isBlank()) state.suggestions else state.results).filter { !it.acct.contains('@') }
    // Ticked people stay visible even when the current search doesn't match them.
    val rows = selected.filter { picked -> shown.none { it.id == picked.id } } + shown

    Scaffold(
        topBar = {
            TopAppBar(
                colors = larpnetTopAppBarColors(),
                title = { Text(stringResource(R.string.chat_new_group)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = groupName,
                onValueChange = { groupName = it },
                label = { Text(stringResource(R.string.chat_group_name_optional)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (selected.size < 2) stringResource(R.string.chat_group_pick_two) else selected.joinToString { it.displayName.ifBlank { it.username } },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    enabled = selected.size >= 2 && !creating,
                    onClick = {
                        creating = true
                        failed = false
                        scope.launch {
                            runCatching {
                                appContainer.matrixRepository.createGroupRoom(groupName, selected.map { it.username })
                            }.onSuccess { roomId ->
                                val title = groupName.trim().ifEmpty { selected.joinToString { it.displayName.ifBlank { it.username } } }
                                onCreated(roomId, title)
                            }.onFailure { failed = true }
                            creating = false
                        }
                    },
                ) {
                    if (creating) CircularProgressIndicator(modifier = Modifier.size(18.dp)) else Text(stringResource(R.string.chat_create_group, selected.size))
                }
            }
            if (failed) {
                Text(
                    stringResource(R.string.chat_create_group_failed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
            LazyColumn(modifier = Modifier.fillMaxSize().readableWidth()) {
                items(rows, key = { it.id }) { account ->
                    val ticked = selected.any { it.id == account.id }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (ticked) selected.removeAll { it.id == account.id } else selected.add(account)
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AvatarImage(url = account.avatar, contentDescription = account.displayName)
                        Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(account.displayName.ifBlank { account.username }, style = MaterialTheme.typography.bodyLarge)
                            Text("@${account.acct}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Checkbox(checked = ticked, onCheckedChange = null)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}
