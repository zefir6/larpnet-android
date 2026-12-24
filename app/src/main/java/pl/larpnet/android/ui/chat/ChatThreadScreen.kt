package pl.larpnet.android.ui.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import pl.larpnet.android.data.matrix.ChatReplyPreview
import pl.larpnet.android.data.matrix.ChatMentions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.LinkAnnotation
import pl.larpnet.android.data.matrix.ChatLinks
import pl.larpnet.android.data.matrix.ChatTextSegment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.launch
import pl.larpnet.android.R
import pl.larpnet.android.data.matrix.ChatInvite
import pl.larpnet.android.data.matrix.ChatMessage
import pl.larpnet.android.data.matrix.MatrixRepository
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.push.PushNotifications
import pl.larpnet.android.ui.common.MatrixAvatarImage
import pl.larpnet.android.ui.theme.LarpnetAccent
import pl.larpnet.android.ui.theme.larpnetTopAppBarColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatThreadScreen(
    target: ChatThreadTarget,
    onBack: () -> Unit,
    onOpenInfo: (String) -> Unit,
    onOpenProfile: (nickname: String) -> Unit,
) {
    val appContainer = rememberAppContainer()
    val viewModelKey = when (target) {
        is ChatThreadTarget.Room -> "chat_thread_room_${target.id}"
        is ChatThreadTarget.Nickname -> "chat_thread_nickname_${target.nickname}"
    }
    val viewModel: ChatThreadViewModel = viewModel(
        key = viewModelKey,
        factory = viewModelFactory {
            initializer { ChatThreadViewModel(target, appContainer.matrixRepository) }
        },
    )
    val state = viewModel.uiState
    LaunchedEffect(state.declined) {
        if (state.declined) onBack()
    }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val groups = remember(state.messages) { ChatMessageGrouping.build(state.messages) }

    // While this room is on screen: no push notification for it (PushNotifications drops one
    // for visibleChatRoomId), any already showing is cleared, and read receipts go out.
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val visibleRoomId = state.roomId
    DisposableEffect(lifecycleOwner, visibleRoomId) {
        fun setVisible(visible: Boolean) {
            viewModel.onVisibilityChanged(visible)
            if (visibleRoomId == null) return
            if (visible) {
                PushNotifications.visibleChatRoomId = visibleRoomId
                PushNotifications.cancelChat(context, visibleRoomId)
            } else if (PushNotifications.visibleChatRoomId == visibleRoomId) {
                PushNotifications.visibleChatRoomId = null
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> setVisible(true)
                Lifecycle.Event.ON_PAUSE -> setVisible(false)
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) setVisible(true)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            setVisible(false)
        }
    }

    // Keyboard (tracker #22): edge-to-edge (targetSdk 36) plus the default soft-input mode made
    // Android pan the whole window up by the keyboard's height -- top bar and earlier messages
    // went off screen. adjustResize on this screen only (other screens rely on the pan); the
    // Column below pads itself by the keyboard instead.
    val activity = LocalContext.current as? android.app.Activity
    DisposableEffect(activity) {
        val window = activity?.window
        val previous = window?.attributes?.softInputMode
        @Suppress("DEPRECATION")
        window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { if (previous != null) window.setSoftInputMode(previous) }
    }

    // Flattened row list backing the LazyColumn, oldest first. The list itself is drawn
    // bottom-up (reverseLayout, newest = index 0): it opens at the newest message, back-pagination
    // and late-loading images only grow it upwards, and a cluster that gains a message grows up
    // from the bottom edge. Scrolling to the top of the last cluster instead (the old approach)
    // landed on the *first* message of a long run from one sender, both on open and whenever
    // a new message joined that run (2026-10-28).
    val rows = remember(groups) {
        buildList {
            groups.forEach { day ->
                add(ChatRow.DaySeparator(day.dayStartMillis))
                day.clusters.forEach { add(ChatRow.ClusterRow(it)) }
            }
        }
    }

    // Newest message timestamp already accounted for. "New" means newer than this -- not "the
    // list got longer": back-pagination prepends up to ~90 older messages and a timeline
    // Reset/Clear rebuilds the whole list, and counting those as new made the banner climb
    // ("25 nowych", growing) on a conversation with nothing unread.
    var newestSeenMillis by remember { mutableLongStateOf(Long.MIN_VALUE) }
    var pendingNewMessages by remember { mutableIntStateOf(0) }
    // Newest cluster (index 0) shown down to its bottom edge, give or take the list padding.
    val bottomSlackPx = with(LocalDensity.current) { 48.dp.toPx() }
    val isAtBottom by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < bottomSlackPx
        }
    }
    // isAtBottom as of the last time scrolling stopped. A new message that starts its own cluster
    // is inserted at index 0, and the list keeps the previous first item in place by key, so
    // isAtBottom already reads false by the time the messages effect below runs -- deciding on
    // that turned "new message while at the bottom" into the "N new" banner.
    var stuckToBottom by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) stuckToBottom = isAtBottom
        }
    }

    var lastMessageCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(state.messages) {
        val messages = state.messages
        val grew = messages.size > lastMessageCount
        lastMessageCount = messages.size
        val newest = messages.maxOfOrNull { it.timestampMillis } ?: return@LaunchedEffect
        val previous = newestSeenMillis
        newestSeenMillis = maxOf(previous, newest)
        if (rows.isEmpty()) return@LaunchedEffect
        val firstLoad = previous == Long.MIN_VALUE
        val arrived = if (firstLoad) emptyList() else messages.filter { it.timestampMillis > previous }
        if (firstLoad || (grew && stuckToBottom) || arrived.any { it.isOwn }) {
            listState.animateScrollToItem(0)
            pendingNewMessages = 0
        } else if (!stuckToBottom) {
            pendingNewMessages += arrived.count { !it.isOwn }
        }
    }
    LaunchedEffect(isAtBottom) {
        if (isAtBottom) pendingNewMessages = 0
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = larpnetTopAppBarColors(),
                title = {
                    val title = state.roomName ?: stringResource(R.string.chat_title)
                    // 1:1: the person's avatar + name open their profile (web: the header's
                    // `lnc-header-person` link).
                    val peerNickname = if (state.isGroup) null else appContainer.matrixRepository.friendicaNickname(state.peerUserId)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = if (peerNickname != null) {
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClickLabel = stringResource(R.string.view_profile)) { onOpenProfile(peerNickname) }
                        } else {
                            Modifier
                        },
                    ) {
                        if (state.roomId != null) {
                            MatrixAvatarImage(
                                avatarUrl = state.avatarUrl, name = title, repository = appContainer.matrixRepository,
                                size = 32.dp, userId = state.peerUserId,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        }
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                actions = {
                    state.roomId?.let { roomId ->
                        IconButton(onClick = { onOpenInfo(roomId) }) {
                            Icon(Icons.Filled.Info, contentDescription = stringResource(R.string.chat_room_info))
                        }
                    }
                },
            )
        },
    ) { padding ->
        state.invite?.let { invite ->
            InvitePrompt(
                invite = invite,
                busy = state.isAnsweringInvite,
                error = state.error,
                onAccept = viewModel::acceptInvite,
                onDecline = viewModel::declineInvite,
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        // imePadding: the list shrinks above the keyboard and stays on the newest message
        // (with adjustResize set below) -- tracker #22.
        Column(modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.isLoading && state.messages.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }

                    !state.isLoading && state.messages.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.chat_thread_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    else -> LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        reverseLayout = true,
                    ) {
                        rows.asReversed().forEach { row ->
                            when (row) {
                                is ChatRow.DaySeparator -> item(key = "day_${row.dayStartMillis}") {
                                    DaySeparator(row.dayStartMillis)
                                }
                                is ChatRow.ClusterRow -> item(key = "cluster_${row.cluster.id}") {
                                    ClusterView(
                                        row.cluster, isGroup = state.isGroup, repository = appContainer.matrixRepository,
                                        onOpenProfile = onOpenProfile,
                                        onReply = viewModel::setReplyingTo,
                                        onReact = viewModel::toggleReaction,
                                    )
                                }
                            }
                        }
                    }
                }

                if (pendingNewMessages > 0) {
                    Button(
                        onClick = {
                            coroutineScope.launch {
                                if (rows.isNotEmpty()) listState.animateScrollToItem(0)
                            }
                            pendingNewMessages = 0
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = LarpnetAccent),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                    ) {
                        Icon(Icons.Filled.ArrowDownward, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.chat_new_messages, pendingNewMessages))
                    }
                }
            }

            (state.errorRes?.let { stringResource(it) } ?: state.error)?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
            }

            state.replyingTo?.let { replying -> ReplyBar(replying, onCancel = { viewModel.setReplyingTo(null) }) }

            val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                if (uri != null) viewModel.sendImage(context.contentResolver, uri)
            }
            // Reply (tracker #19): focus the message box and open the keyboard.
            val inputFocus = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current
            LaunchedEffect(state.replyFocusRequest) {
                if (state.replyFocusRequest > 0) {
                    runCatching { inputFocus.requestFocus() }
                    keyboard?.show()
                }
            }
            if (state.mentionSuggestions.isNotEmpty()) {
                MentionSuggestions(state.mentionSuggestions, onPick = viewModel::acceptMention)
            }
            // Bottom-aligned so the photo and send buttons stay next to the last line while the
            // message box grows (up to 6 lines, then it scrolls).
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                IconButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = !state.isSending && state.roomId != null,
                    // 48dp button next to the 56dp one-line field: 4dp lifts it to its middle.
                    modifier = Modifier.padding(bottom = 4.dp),
                ) {
                    Icon(Icons.Filled.AddPhotoAlternate, contentDescription = stringResource(R.string.chat_send_image))
                }
                OutlinedTextField(
                    value = state.draft,
                    onValueChange = viewModel::onDraftChange,
                    placeholder = { Text(stringResource(R.string.message_hint)) },
                    shape = RoundedCornerShape(28.dp),
                    maxLines = 6,
                    modifier = Modifier.weight(1f).focusRequester(inputFocus).semantics { testTag = "chat_message_input" },
                )
                if (state.isSending) {
                    Box(modifier = Modifier.padding(bottom = 4.dp).size(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                } else {
                    IconButton(onClick = viewModel::send, enabled = state.draft.text.isNotBlank(), modifier = Modifier.padding(bottom = 4.dp)) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.message_send))
                    }
                }
            }
        }
    }
}

/** An invite not accepted yet: who invited you, and Accept / Decline. Shown instead of the
 * timeline and send box, which only work once the room is joined. */
@Composable
private fun InvitePrompt(
    invite: ChatInvite,
    busy: Boolean,
    error: String?,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(invite.roomName, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.size(8.dp))
        Text(
            invite.inviterName?.let { stringResource(R.string.chat_invite_from, it) }
                ?: stringResource(R.string.chat_invite_pending),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(24.dp))
        if (busy) {
            CircularProgressIndicator()
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onDecline) { Text(stringResource(R.string.chat_invite_decline)) }
                Button(
                    onClick = onAccept,
                    colors = ButtonDefaults.buttonColors(containerColor = LarpnetAccent),
                ) { Text(stringResource(R.string.chat_invite_accept)) }
            }
        }
        error?.let {
            Spacer(Modifier.size(12.dp))
            Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }
    }
}

private sealed class ChatRow {
    data class DaySeparator(val dayStartMillis: Long) : ChatRow()
    data class ClusterRow(val cluster: ChatMessageGrouping.Cluster) : ChatRow()
}

@Composable
private fun DaySeparator(dayStartMillis: Long) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text = ChatMessageGrouping.dayLabel(dayStartMillis),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun ClusterView(
    cluster: ChatMessageGrouping.Cluster,
    isGroup: Boolean,
    repository: MatrixRepository,
    onOpenProfile: (nickname: String) -> Unit,
    onReply: (ChatMessage) -> Unit,
    onReact: (ChatMessage, String) -> Unit,
) {
    // Group rooms: the sender's avatar and name open their profile.
    val senderNickname = if (isGroup && !cluster.isOwn) repository.friendicaNickname(cluster.senderId) else null
    val profileClick = if (senderNickname != null) {
        Modifier.clickable(onClickLabel = stringResource(R.string.view_profile)) { onOpenProfile(senderNickname) }
    } else {
        Modifier
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (cluster.isOwn) Arrangement.End else Arrangement.Start,
    ) {
        if (!cluster.isOwn) {
            if (isGroup) {
                Box(modifier = Modifier.clip(CircleShape).then(profileClick)) {
                    MatrixAvatarImage(
                        avatarUrl = cluster.senderAvatarUrl, name = cluster.senderDisplayName ?: "?",
                        repository = repository, size = 28.dp, userId = cluster.senderId,
                    )
                }
            } else {
                Spacer(modifier = Modifier.size(28.dp))
            }
            Spacer(modifier = Modifier.width(8.dp))
        }
        Column(
            horizontalAlignment = if (cluster.isOwn) Alignment.End else Alignment.Start,
            modifier = Modifier.wrapContentWidth(),
        ) {
            if (!cluster.isOwn && isGroup && cluster.senderDisplayName != null) {
                Text(
                    text = cluster.senderDisplayName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).then(profileClick).padding(horizontal = 4.dp),
                )
            }
            cluster.messages.forEachIndexed { index, message ->
                ChatMessageBubble(
                    message, isLastInCluster = index == cluster.messages.size - 1, repository = repository,
                    onReply = onReply, onReact = onReact, onOpenProfile = onOpenProfile,
                )
            }
        }
    }
}

private val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ChatMessageBubble(
    message: ChatMessage,
    isLastInCluster: Boolean,
    repository: MatrixRepository,
    onReply: (ChatMessage) -> Unit,
    onReact: (ChatMessage, String) -> Unit,
    onOpenProfile: (nickname: String) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    // Long-press: quick reactions, reply, copy. Only for messages the server already has.
    val longPress = Modifier.combinedClickable(onClick = {}, onLongClick = { menuOpen = true })
    Column(horizontalAlignment = if (message.isOwn) Alignment.End else Alignment.Start) {
        Box {
            Column(horizontalAlignment = if (message.isOwn) Alignment.End else Alignment.Start) {
                if (message.isUndecryptable) {
                    UndecryptableNote()
                } else if (message.image != null) {
                    message.replyTo?.let { ReplyQuote(it, modifier = Modifier.padding(bottom = 4.dp)) }
                    Box(modifier = longPress) { ChatImageBubble(message.image, repository) }
                }
                if (!message.isUndecryptable && (message.image == null || message.body.isNotBlank())) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (message.isOwn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            )
                            .then(
                                // A message that mentions you (or replies to you): accent ring.
                                if (message.mentionsMe) Modifier.border(2.dp, LarpnetAccent, RoundedCornerShape(16.dp)) else Modifier,
                            )
                            .then(longPress)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        if (message.image == null) {
                            message.replyTo?.let { ReplyQuote(it, modifier = Modifier.padding(bottom = 4.dp)) }
                        }
                        Text(text = messageText(message, repository, onOpenProfile), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (message.eventId != null) {
                    Row(modifier = Modifier.padding(horizontal = 8.dp)) {
                        QUICK_REACTIONS.forEach { key ->
                            Text(
                                text = key,
                                fontSize = 24.sp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { menuOpen = false; onReact(message, key) }
                                    .padding(6.dp),
                            )
                        }
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_reply)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null) },
                        onClick = { menuOpen = false; onReply(message) },
                    )
                }
                if (message.body.isNotBlank()) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_copy)) },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                        onClick = { menuOpen = false; clipboard.setText(AnnotatedString(message.body)) },
                    )
                }
            }
        }
        if (message.reactions.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 2.dp).widthIn(max = 280.dp),
            ) {
                message.reactions.forEach { reaction ->
                    val chipColor = if (reaction.mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    var showWho by remember { mutableStateOf(false) }
                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(chipColor)
                                .then(
                                    if (reaction.mine) {
                                        Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(50))
                                    } else {
                                        Modifier
                                    },
                                )
                                // Tap toggles yours; long press shows who reacted.
                                .combinedClickable(
                                    onClick = { onReact(message, reaction.key) },
                                    onLongClick = { showWho = true },
                                    onLongClickLabel = stringResource(R.string.chat_reaction_who),
                                )
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(reaction.key, fontSize = 14.sp)
                            if (reaction.count > 1) {
                                Text(
                                    " ${reaction.count}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                        DropdownMenu(expanded = showWho, onDismissRequest = { showWho = false }) {
                            Text(
                                reaction.key,
                                fontSize = 24.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                            val you = stringResource(R.string.chat_reaction_you)
                            (if (reaction.mine) listOf(you) + reaction.others else reaction.others).forEach { name ->
                                Text(
                                    name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).widthIn(min = 120.dp, max = 260.dp),
                                )
                            }
                    }
                    }
                }
            }
        }
        if (isLastInCluster) {
            Text(
                text = remember(message.timestampMillis) {
                    SimpleDateFormat("HH:mm", Locale.getDefault()).format(message.timestampMillis)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

/** The quoted original above a reply's text. */
@Composable
private fun ReplyQuote(reply: ChatReplyPreview, modifier: Modifier = Modifier) {
    Row(modifier = modifier.height(IntrinsicSize.Min)) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
        )
        Column(modifier = Modifier.padding(start = 6.dp)) {
            reply.senderName?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(
                reply.body.ifBlank { "…" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Above the composer while replying: who and what, with a button to cancel. */
@Composable
private fun ReplyBar(message: ChatMessage, onCancel: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(32.dp)
                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
        )
        Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
            Text(
                if (message.isOwn) {
                    stringResource(R.string.chat_replying_to_self)
                } else {
                    stringResource(R.string.chat_replying_to, message.senderDisplayName.orEmpty())
                },
                style = MaterialTheme.typography.labelMedium,
            )
            Text(
                if (message.image != null && message.body.isBlank()) "📷" else message.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onCancel) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.chat_cancel_reply))
        }
    }
}

/**
 * Deliberately not a colored bubble like a real message -- a plain inline note (small,
 * secondary-colored, lock icon) reads as "this thread has a gap", not as content from the
 * sender. Shown per-message rather than hiding it outright: a silently missing message would
 * look like nothing was ever sent, which is worse than a visible, explained gap.
 */
@Composable
private fun UndecryptableNote() {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        Icon(
            Icons.Filled.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = stringResource(R.string.chat_message_undecryptable),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

/**
 * The body with @mentions in bold accent (a mention of a Larpnet account opens its profile) and
 * web addresses as underlined links that open in the browser (larpnet.pl ones in the app).
 */
@Composable
private fun messageText(message: ChatMessage, repository: MatrixRepository, onOpenProfile: (String) -> Unit): AnnotatedString {
    val mentionStyle = SpanStyle(color = LarpnetAccent, fontWeight = FontWeight.SemiBold)
    val linkStyle = TextLinkStyles(
        style = SpanStyle(
            color = if (message.isOwn) Color.Unspecified else LarpnetAccent,
            textDecoration = TextDecoration.Underline,
        ),
    )
    return remember(message.body, message.mentionLinks, message.isOwn) {
        buildAnnotatedString {
            fun appendWithLinks(text: String) {
                for (part in ChatLinks.split(text)) {
                    val url = part.url
                    if (url == null) append(part.text) else withLink(LinkAnnotation.Url(url, linkStyle)) { append(part.text) }
                }
            }
            val segments = if (message.mentionLinks.isEmpty()) {
                listOf(ChatTextSegment(message.body))
            } else {
                ChatMentions.split(message.body, message.mentionLinks)
            }
            for (segment in segments) {
                val userId = segment.userId
                if (userId == null) {
                    appendWithLinks(segment.text)
                    continue
                }
                val nickname = repository.friendicaNickname(userId)
                if (nickname != null) {
                    withLink(LinkAnnotation.Clickable("mention:$userId") { onOpenProfile(nickname) }) {
                        withStyle(mentionStyle) { append(segment.text) }
                    }
                } else {
                    withStyle(mentionStyle) { append(segment.text) }
                }
            }
        }
    }
}

/** "@" suggestions above the message box: the room's people matching what was typed. */
@Composable
private fun MentionSuggestions(people: List<pl.larpnet.android.data.matrix.MentionCandidate>, onPick: (pl.larpnet.android.data.matrix.MentionCandidate) -> Unit) {
    Surface(tonalElevation = 3.dp, shadowElevation = 3.dp, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
            items(people, key = { it.userId }) { person ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(person) }
                        .semantics { testTag = "mention_suggestion" }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(person.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text("@" + person.localpart, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
            }
        }
    }
}
