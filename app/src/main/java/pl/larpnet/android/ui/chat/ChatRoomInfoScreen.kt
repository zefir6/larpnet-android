package pl.larpnet.android.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pl.larpnet.android.R
import pl.larpnet.android.data.matrix.ChatRoomMember
import pl.larpnet.android.data.matrix.MatrixRepository
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.ui.common.CopyProfileLinkButton
import pl.larpnet.android.ui.common.MatrixAvatarImage
import pl.larpnet.android.ui.theme.larpnetTopAppBarColors
import pl.larpnet.android.ui.common.readableWidth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRoomInfoScreen(
    roomId: String,
    onBack: () -> Unit,
    onAddMember: () -> Unit,
    onLeft: () -> Unit,
    onOpenProfile: (nickname: String) -> Unit,
) {
    val appContainer = rememberAppContainer()
    val viewModel: ChatRoomInfoViewModel = viewModel(
        key = "chat_room_info_$roomId",
        factory = viewModelFactory {
            initializer { ChatRoomInfoViewModel(roomId, appContainer.matrixRepository) }
        },
    )
    val state = viewModel.uiState

    LaunchedEffect(state.didLeave) {
        if (state.didLeave) onLeft()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = larpnetTopAppBarColors(),
                title = { Text(stringResource(R.string.chat_room_info)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxWidth().padding(padding).readableWidth()) {
            if (state.isGroup) {
                item {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    val photoPicker = androidx.activity.compose.rememberLauncherForActivityResult(
                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
                    ) { uri -> if (uri != null) viewModel.setPhoto(context.contentResolver, uri) }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MatrixAvatarImage(
                            avatarUrl = state.avatarUrl, name = state.rawName.ifBlank { "?" },
                            repository = appContainer.matrixRepository, size = 56.dp, userId = null,
                        )
                        TextButton(
                            enabled = !state.isBusy,
                            onClick = {
                                photoPicker.launch(
                                    androidx.activity.result.PickVisualMediaRequest(
                                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly,
                                    ),
                                )
                            },
                        ) {
                            Text(stringResource(if (state.avatarUrl == null) R.string.chat_group_photo_add else R.string.chat_group_photo_change))
                        }
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = state.nameInput,
                            onValueChange = viewModel::onNameInputChange,
                            placeholder = { Text(stringResource(R.string.chat_room_name_hint)) },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = viewModel::rename,
                            enabled = !state.isBusy && state.nameInput.isNotBlank() && state.nameInput != state.rawName,
                        ) {
                            Text(stringResource(R.string.chat_room_save))
                        }
                    }
                }
            }
            item {
                var muteMenuOpen by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.chat_notifications_section), style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (state.muted) muteLabel(state.mutedUntilMillis) else stringResource(R.string.chat_notifications_on),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (state.muted) {
                        TextButton(onClick = viewModel::unmute, enabled = !state.isBusy) {
                            Text(stringResource(R.string.chat_unmute))
                        }
                    } else {
                        Box {
                            TextButton(onClick = { muteMenuOpen = true }, enabled = !state.isBusy) {
                                Text(stringResource(R.string.chat_mute))
                            }
                            MuteDurationMenu(expanded = muteMenuOpen, onDismiss = { muteMenuOpen = false }, onPick = viewModel::mute)
                        }
                    }
                }
            }
            item {
                Text(
                    text = stringResource(R.string.chat_room_participants),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(state.members, key = { it.userId }) { member ->
                ChatRoomMemberRow(
                    member = member,
                    repository = appContainer.matrixRepository,
                    enabled = !state.isBusy,
                    canRemove = state.isGroup,
                    onRemove = { viewModel.remove(member.userId) },
                    onOpenProfile = onOpenProfile,
                )
            }
            item {
                TextButton(onClick = onAddMember, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(stringResource(R.string.chat_room_add_member))
                }
            }
            state.error?.let { error ->
                item {
                    Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                }
            }
            item {
                TextButton(
                    onClick = viewModel::leave,
                    enabled = !state.isBusy,
                    modifier = Modifier.padding(16.dp),
                ) {
                    Text(stringResource(R.string.chat_room_leave), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/**
 * Tapping the avatar/name opens the person's profile and the link icon copies their profile URL
 * (web: the info panel's member rows). Remove is offered in groups only -- in a 1:1 it would just
 * end the conversation for the other person, which "leave" already covers (same as the web).
 */
@Composable
private fun ChatRoomMemberRow(
    member: ChatRoomMember,
    repository: MatrixRepository,
    enabled: Boolean,
    canRemove: Boolean,
    onRemove: () -> Unit,
    onOpenProfile: (nickname: String) -> Unit,
) {
    val nickname = repository.friendicaNickname(member.userId)
    val profileUrl = repository.friendicaProfileUrl(member.userId)
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .then(
                    if (nickname != null) {
                        Modifier.clickable(onClickLabel = stringResource(R.string.view_profile)) { onOpenProfile(nickname) }
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MatrixAvatarImage(
                avatarUrl = member.avatarUrl, name = member.displayName, repository = repository, size = 40.dp,
                userId = member.userId,
            )
            Text(
                member.displayName,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (profileUrl != null) {
            CopyProfileLinkButton(profileUrl)
        }
        if (canRemove) {
            TextButton(onClick = onRemove, enabled = enabled) {
                Text(stringResource(R.string.chat_room_remove_member), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
