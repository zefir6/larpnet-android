package pl.larpnet.android.ui.groups

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pl.larpnet.android.R
import pl.larpnet.android.data.model.LinkedAccount
import pl.larpnet.android.data.repository.LinkedAccountsRepository
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.network.InstanceUrl
import pl.larpnet.android.ui.common.AvatarImage
import pl.larpnet.android.ui.common.readableWidth

/**
 * Settings -> "Grupy i strony": the person's groups and pages, acting as one of them, and
 * creating a new one. See LinkedAccountsRepository.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkedAccountsScreen(onBack: () -> Unit, onCreate: (isGroup: Boolean) -> Unit) {
    val appContainer = rememberAppContainer()
    val repository = appContainer.linkedAccountsRepository
    val actingAs by repository.actingAs.collectAsState()
    val scope = rememberCoroutineScope()
    var accounts by remember { mutableStateOf<List<LinkedAccount>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var switchingUid by remember { mutableStateOf<String?>(null) }
    val loadFailed = stringResource(R.string.linked_load_failed)
    val switchFailed = stringResource(R.string.linked_switch_failed)

    LaunchedEffect(Unit) {
        repository.list()
            .onSuccess { accounts = it; error = null }
            .onFailure { error = LinkedAccountsRepository.serverMessage(it) ?: loadFailed; accounts = emptyList() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.linked_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.register_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .readableWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            actingAs?.let { acting ->
                Text(
                    stringResource(if (acting.isGroup) R.string.linked_acting_group else R.string.linked_acting_page, acting.displayName),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Button(onClick = { repository.actAsMe() }, modifier = Modifier.fillMaxWidth().testTag("linked-back-to-me")) {
                    Text(stringResource(R.string.linked_back_to_me))
                }
                HorizontalDivider()
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Text(stringResource(R.string.linked_yours), style = MaterialTheme.typography.titleMedium)
            when (val list = accounts) {
                null -> CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                else -> {
                    if (list.isEmpty()) {
                        Text(stringResource(R.string.linked_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    list.forEach { account ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            AvatarImage(url = account.avatar, contentDescription = account.displayName, size = 40.dp)
                            Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                                Text(account.displayName, fontWeight = FontWeight.Bold)
                                Text(
                                    "@${account.username} · ${stringResource(kindShortLabel(account.kind))}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            when {
                                actingAs?.uid == account.uid -> Text(stringResource(R.string.linked_active), color = MaterialTheme.colorScheme.primary)
                                switchingUid == account.uid -> CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                else -> OutlinedButton(
                                    onClick = {
                                        switchingUid = account.uid
                                        scope.launch {
                                            repository.actAs(account).onFailure { error = switchFailed }
                                            switchingUid = null
                                        }
                                    },
                                    modifier = Modifier.testTag("linked-switch-${account.username}"),
                                ) { Text(stringResource(R.string.linked_switch)) }
                            }
                        }
                    }
                }
            }
            Text(stringResource(R.string.linked_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            HorizontalDivider()
            TextButton(onClick = { onCreate(true) }, modifier = Modifier.testTag("linked-new-group")) {
                Icon(Icons.Filled.Groups, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.linked_new_group))
            }
            TextButton(onClick = { onCreate(false) }, modifier = Modifier.testTag("linked-new-page")) {
                Icon(Icons.Filled.Flag, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.linked_new_page))
            }
        }
    }
}

/** "Nowa grupa" / "Nowa strona": name, address and kind -- same as the website's short form. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateLinkedAccountScreen(isGroup: Boolean, onBack: () -> Unit, onDone: () -> Unit) {
    val appContainer = rememberAppContainer()
    val repository = appContainer.linkedAccountsRepository
    val scope = rememberCoroutineScope()
    val kinds = LinkedAccount.Kind.entries.filter { it.isGroup == isGroup }
    var name by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(kinds.first()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var created by remember { mutableStateOf<LinkedAccount?>(null) }
    val host = appContainer.tokenStore.instanceBaseUrl
        ?.let { runCatching { java.net.URI(InstanceUrl.normalize(it)).host }.getOrNull() } ?: "larpnet.pl"
    val createFailed = stringResource(R.string.linked_create_failed)
    val canCreate = !busy && name.trim().length >= 3 && username.length >= 3

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (isGroup) R.string.linked_new_group else R.string.linked_new_page)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.register_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .readableWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val done = created
            if (done != null) {
                Text(stringResource(R.string.linked_created, done.displayName), style = MaterialTheme.typography.bodyLarge)
                Button(
                    onClick = {
                        scope.launch {
                            repository.actAs(done).onSuccess { onDone() }.onFailure { error = createFailed }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("linked-switch-created"),
                ) { Text(stringResource(R.string.linked_switch_to, done.displayName)) }
                TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.register_close)) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                return@Column
            }

            Text(stringResource(if (isGroup) R.string.linked_group_intro else R.string.linked_page_intro), style = MaterialTheme.typography.bodyMedium)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(if (isGroup) R.string.linked_group_name else R.string.linked_page_name)) },
                supportingText = { Text(stringResource(if (isGroup) R.string.linked_group_example else R.string.linked_page_example)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("linked-name"),
            )
            OutlinedTextField(
                value = username,
                onValueChange = { value -> username = value.lowercase().filter { it in 'a'..'z' || it.isDigit() || it == '_' } },
                label = { Text(stringResource(R.string.linked_address)) },
                supportingText = { Text(stringResource(R.string.linked_address_hint, username.ifEmpty { "nazwa" }, host)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth().testTag("linked-username"),
            )
            Text(stringResource(if (isGroup) R.string.linked_who_can_join else R.string.linked_kind_of_page), style = MaterialTheme.typography.titleSmall)
            kinds.forEach { option ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = kind == option, role = Role.RadioButton, onClick = { kind = option }),
                ) {
                    RadioButton(selected = kind == option, onClick = null)
                    Column(modifier = Modifier.padding(start = 8.dp)) {
                        Text(stringResource(kindLabel(option)))
                        Text(stringResource(kindExplanation(option)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Button(
                onClick = {
                    busy = true
                    scope.launch {
                        repository.create(name, username, kind)
                            .onSuccess { created = it; error = null }
                            .onFailure { error = LinkedAccountsRepository.serverMessage(it) ?: createFailed }
                        busy = false
                    }
                },
                enabled = canCreate,
                modifier = Modifier.fillMaxWidth().testTag("linked-create"),
            ) {
                if (busy) CircularProgressIndicator(modifier = Modifier.size(20.dp)) else Text(stringResource(if (isGroup) R.string.linked_create_group else R.string.linked_create_page))
            }
        }
    }
}

/** Shown above every screen while the app acts as a group or page. */
@Composable
fun ActingAsBanner(account: LinkedAccount, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onBack)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("acting-as-banner"),
    ) {
        AvatarImage(url = account.avatar, contentDescription = null, size = 24.dp)
        Text(
            stringResource(R.string.linked_acting_as, account.displayName),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.padding(start = 10.dp).weight(1f),
            maxLines = 1,
        )
        Text(
            stringResource(R.string.linked_back_to_me),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.testTag("acting-back-to-me"),
        )
    }
}

private fun kindLabel(kind: LinkedAccount.Kind): Int = when (kind) {
    LinkedAccount.Kind.Group -> R.string.linked_kind_group
    LinkedAccount.Kind.GroupRestricted -> R.string.linked_kind_group_restricted
    LinkedAccount.Kind.GroupPrivate -> R.string.linked_kind_group_private
    LinkedAccount.Kind.Page -> R.string.linked_kind_page
    LinkedAccount.Kind.NewsPage -> R.string.linked_kind_news
}

private fun kindExplanation(kind: LinkedAccount.Kind): Int = when (kind) {
    LinkedAccount.Kind.Group -> R.string.linked_kind_group_hint
    LinkedAccount.Kind.GroupRestricted -> R.string.linked_kind_group_restricted_hint
    LinkedAccount.Kind.GroupPrivate -> R.string.linked_kind_group_private_hint
    LinkedAccount.Kind.Page -> R.string.linked_kind_page_hint
    LinkedAccount.Kind.NewsPage -> R.string.linked_kind_news_hint
}

private fun kindShortLabel(kind: LinkedAccount.Kind?): Int = when (kind) {
    LinkedAccount.Kind.GroupPrivate -> R.string.linked_short_private_group
    LinkedAccount.Kind.Page -> R.string.linked_short_page
    LinkedAccount.Kind.NewsPage -> R.string.linked_short_news
    else -> R.string.linked_short_group
}
