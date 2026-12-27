package pl.larpnet.android.ui.profile

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.larpnet.android.ui.common.MediaGalleryDialog
import pl.larpnet.android.ui.common.GalleryContext
import pl.larpnet.android.data.model.MediaAttachment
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
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pl.larpnet.android.R
import pl.larpnet.android.data.model.ProfileDetailField
import pl.larpnet.android.data.model.Status
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.domain.html.HtmlParser
import pl.larpnet.android.ui.common.AvatarImage
import pl.larpnet.android.ui.common.CopyProfileLinkButton
import pl.larpnet.android.ui.common.HtmlContent
import pl.larpnet.android.ui.moderation.PostModerationDialogs
import pl.larpnet.android.ui.moderation.rememberPostModerationHost
import pl.larpnet.android.ui.theme.larpnetTopAppBarColors
import pl.larpnet.android.ui.timeline.StatusCard
import pl.larpnet.android.ui.common.readableWidth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    accountId: String?,
    onBack: (() -> Unit)? = null,
    onOpenThread: (Status) -> Unit,
    onOpenProfile: (String) -> Unit,
    onReply: (Status) -> Unit,
    onEditProfile: () -> Unit,
    onSearch: () -> Unit = {},
    onOpenHashtag: (String) -> Unit = {},
    onOpenAlbums: () -> Unit = {},
    onOpenMedia: () -> Unit = {},
    onOpenChat: (String) -> Unit = {},
    onOpenContacts: (accountId: String, tab: ContactsTab) -> Unit = { _, _ -> },
) {
    val appContainer = rememberAppContainer()
    val viewModel: ProfileViewModel = viewModel(
        key = "profile_${accountId ?: "me"}",
        factory = viewModelFactory {
            initializer {
                ProfileViewModel(
                    accountId,
                    appContainer.profileRepository,
                    appContainer.timelineRepository,
                    appContainer.statusRepository,
                    appContainer.authRepository,
                    appContainer.hiddenPostsStore,
                    appContainer.blockedPostsStore,
                )
            }
        },
    )
    val state = viewModel.uiState
    val listState = rememberLazyListState()
    val moderationHost = rememberPostModerationHost(
        appContainer.profileRepository,
        appContainer.hiddenPostsStore,
        appContainer.blockedPostsStore,
        onAccountBlocked = viewModel::removeStatuses,
    )
    val avatarVersion by appContainer.avatarVersion.collectAsState()

    // Fires once per fresh composition of this screen -- Navigation-Compose disposes and
    // recomposes this composable's body on every visit (unlike the bottom-tab destinations,
    // which use saveState/restoreState), while the ViewModel instance itself persists across
    // that round trip. So this re-fetches on every return to Profile, including after Edit
    // Profile changes the avatar/bio -- mirrors the iOS app's ProfileView.onAppear reload.
    LaunchedEffect(Unit) { viewModel.load() }

    LaunchedEffect(listState, state.visibleStatuses.size, state.canLoadMore) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { last ->
                if (last != null && state.visibleStatuses.isNotEmpty() && last >= state.visibleStatuses.size - 3) {
                    viewModel.loadMore()
                }
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = larpnetTopAppBarColors(),
                title = { Text(stringResource(R.string.nav_profile)) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search_title))
                    }
                    if (state.isOwn) {
                        IconButton(onClick = onOpenAlbums) {
                            Icon(Icons.Filled.PhotoLibrary, contentDescription = stringResource(R.string.albums_title))
                        }
                        IconButton(onClick = onOpenMedia) {
                            Icon(Icons.Filled.Collections, contentDescription = stringResource(R.string.media_title))
                        }
                        IconButton(onClick = onEditProfile) {
                            Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.profile_edit))
                        }
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.isLoading && state.account == null -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            state.account == null -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(state.error.orEmpty())
            }

            else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(padding).readableWidth()) {
                item {
                    ProfileHeader(
                        state = state,
                        avatarVersion = avatarVersion,
                        onToggleFollow = viewModel::toggleFollow,
                        onOpenChat = onOpenChat,
                        onOpenContacts = onOpenContacts,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                items(state.visibleStatuses, key = { it.id }) { status ->
                    StatusCard(
                        status = status,
                        onOpenThread = onOpenThread,
                        onOpenProfile = onOpenProfile,
                        onReply = onReply,
                        onToggleFavourite = viewModel::toggleFavourite,
                        onToggleReblog = viewModel::toggleReblog,
                        onToggleBookmark = viewModel::toggleBookmark,
                        onVotePoll = viewModel::votePoll,
                        onDelete = if (state.isOwn) viewModel::deleteStatus else null,
                        moderationActions = if (state.isOwn) null else moderationHost.actionsFor(status),
                        onOpenHashtag = onOpenHashtag,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
    PostModerationDialogs(moderationHost)
}

@Composable
private fun ProfileHeader(
    state: ProfileUiState,
    avatarVersion: Long,
    onToggleFollow: () -> Unit,
    onOpenChat: (String) -> Unit,
    onOpenContacts: (accountId: String, tab: ContactsTab) -> Unit,
) {
    val account = state.account ?: return
    val bioNodes = remember(account.note) { HtmlParser.parse(account.note) }
    // Cache-busts only the logged-in user's own avatar -- see AppContainer.avatarVersion.
    val avatarUrl = if (state.isOwn && avatarVersion > 0 && account.avatar.isNotBlank()) {
        "${account.avatar}${if ("?" in account.avatar) "&" else "?"}_v=$avatarVersion"
    } else {
        account.avatar
    }

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        // Tap: the profile picture full size (Friendica serves the original without the size
        // segment, /photo/contact/<guid>), in the same viewer as post photos.
        var showAvatar by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(enabled = avatarUrl.isNotBlank(), onClickLabel = stringResource(R.string.profile_avatar_full)) { showAvatar = true },
        ) {
            AvatarImage(url = avatarUrl, contentDescription = account.displayName, size = 72.dp)
        }
        if (showAvatar) {
            MediaGalleryDialog(
                context = GalleryContext(listOf(MediaAttachment(id = "avatar", mediaType = "image", url = fullSizeAvatarUrl(avatarUrl))), 0),
                onDismiss = { showAvatar = false },
            )
        }
        Text(
            text = account.displayName.ifBlank { account.username },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 8.dp),
        )
        // "@acct" + copy-link icon (web: "Kopiuj link do profilu" on the profile card).
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "@${account.acct}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (account.url.isNotBlank()) {
                CopyProfileLinkButton(account.url)
            }
        }

        if (account.note.isNotBlank()) {
            HtmlContent(bioNodes, modifier = Modifier.padding(top = 8.dp))
        }

        val details = state.details
        if (details != null && details.fields.isNotEmpty()) {
            ProfileDetailsSection(details.fields, modifier = Modifier.padding(top = 12.dp))
        }

        // Followers/following open the contact lists (web: the profile's "Kontakty" tab), unless
        // the person hides their contacts.
        val contactsVisible = details?.contactsVisible != false
        Row(modifier = Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ProfileStat(account.statusesCount, stringResource(R.string.profile_posts))
            ProfileStat(
                account.followersCount,
                stringResource(R.string.profile_followers),
                onClick = if (contactsVisible) ({ onOpenContacts(account.id, ContactsTab.FOLLOWERS) }) else null,
            )
            ProfileStat(
                account.followingCount,
                stringResource(R.string.profile_following),
                onClick = if (contactsVisible) ({ onOpenContacts(account.id, ContactsTab.FOLLOWING) }) else null,
            )
        }
        if (!contactsVisible) {
            Text(
                stringResource(R.string.profile_contacts_hidden),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (!state.isOwn) {
            val isFollowing = state.relationship?.following == true
            val isRequested = state.relationship?.requested == true
            val label = stringResource(
                when {
                    isFollowing -> R.string.profile_unfollow
                    isRequested -> R.string.profile_follow_requested
                    else -> R.string.profile_follow
                },
            )
            Row(modifier = Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isFollowing || isRequested) {
                    OutlinedButton(onClick = onToggleFollow) { Text(label) }
                } else {
                    Button(onClick = onToggleFollow) { Text(label) }
                }
                // No follow relationship required -- chat works for any local account,
                // mirroring the web client's profile "Chat" deep link
                // (`Profile::getMatrixChatLink()`), which has the same rule.
                OutlinedButton(onClick = { onOpenChat(account.username) }) {
                    Text(stringResource(R.string.profile_chat))
                }
            }
            if (isRequested && !isFollowing) {
                Text(
                    stringResource(R.string.profile_follow_requested_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/** Birthday, location, homepage, custom fields... -- the web profile's "Profil" tab. */
@Composable
private fun ProfileDetailsSection(fields: List<ProfileDetailField>, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fields.forEach { field ->
            val nodes = remember(field.value) { HtmlParser.parse(field.value) }
            Column {
                Text(
                    text = field.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HtmlContent(nodes)
            }
        }
    }
}

@Composable
private fun ProfileStat(count: Long, label: String, onClick: (() -> Unit)? = null) {
    Column(modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier) {
        Text(text = count.toString(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Friendica's avatar URLs carry a pixel size (`/photo/contact/320/<guid>`); without it the
 * server answers with the original picture. Other URLs are left as they are. */
internal fun fullSizeAvatarUrl(url: String): String = url.replaceFirst(Regex("/photo/contact/\\d+/"), "/photo/contact/")
