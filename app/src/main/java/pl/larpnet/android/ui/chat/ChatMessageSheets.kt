package pl.larpnet.android.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pl.larpnet.android.R
import pl.larpnet.android.data.matrix.ChatReaction

/** One person's reaction in [ChatReactionsSheet]. */
internal data class ChatReactionRow(val key: String, val name: String, val mine: Boolean)

/** Everyone who reacted, one row per person and emoji, yours first. */
internal fun reactionRows(reactions: List<ChatReaction>, you: String, onlyKey: String? = null): List<ChatReactionRow> =
    reactions
        .filter { onlyKey == null || it.key == onlyKey }
        .flatMap { r -> (if (r.mine) listOf(ChatReactionRow(r.key, you, true)) else emptyList()) + r.others.map { ChatReactionRow(r.key, it, false) } }
        .sortedBy { if (it.mine) 0 else 1 }

/**
 * Messenger-style "who reacted": opened by tapping a reaction under a message. "All" plus a tab
 * per emoji; your own rows take your reaction back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatReactionsSheet(
    reactions: List<ChatReaction>,
    onRemove: (key: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val you = stringResource(R.string.chat_reaction_you)
    var tab by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val total = reactions.sumOf { (if (it.mine) 1 else 0) + it.others.size }
            ReactionTab(stringResource(R.string.chat_reactions_all, total), selected = tab == null) { tab = null }
            reactions.forEach { r ->
                ReactionTab("${r.key} ${(if (r.mine) 1 else 0) + r.others.size}", selected = tab == r.key) { tab = r.key }
            }
        }
        HorizontalDivider()
        LazyColumn(modifier = Modifier.heightIn(max = 420.dp).padding(bottom = 24.dp)) {
            items(reactionRows(reactions, you, tab), key = { it.key + it.name + it.mine }) { row ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (row.mine) Modifier.clickable(role = Role.Button) { onRemove(row.key) } else Modifier)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (row.mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Text(row.name.take(1).uppercase(), fontWeight = FontWeight.Bold)
                    }
                    Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(row.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (row.mine) {
                            Text(
                                stringResource(R.string.chat_reaction_tap_to_remove),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(row.key, fontSize = 24.sp)
                }
            }
        }
    }
}

@Composable
private fun ReactionTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .height(3.dp)
                .widthIn(min = 24.dp)
                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(2.dp)),
        )
    }
}

/**
 * Messenger-style hold on a message: the message in the middle of a dimmed screen, quick
 * reactions above it (yours highlighted; picking it again takes it back) and Reply / Copy below.
 */
@Composable
internal fun ChatMessageActions(
    isOwn: Boolean,
    preview: String,
    quickReactions: List<String>,
    myReactions: Set<String>,
    onReact: (String) -> Unit,
    onReply: (() -> Unit)?,
    onCopy: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                .padding(16.dp),
        ) {
            Column(
                horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (quickReactions.isNotEmpty()) Surface(shape = RoundedCornerShape(50), shadowElevation = 6.dp, tonalElevation = 2.dp) {
                    Row(modifier = Modifier.padding(4.dp)) {
                        quickReactions.forEach { key ->
                            val mine = key in myReactions
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(if (mine) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                    .clickable(role = Role.Button) { onReact(key) }
                                    .semantics { selected = mine },
                            ) {
                                Text(key, fontSize = 26.sp)
                            }
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isOwn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.widthIn(max = 300.dp),
                ) {
                    Text(
                        preview,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                Surface(shape = RoundedCornerShape(14.dp), shadowElevation = 6.dp, tonalElevation = 2.dp) {
                    // As wide as its longest item (the divider would otherwise fill the screen).
                    Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                        if (onReply != null) ActionRow(Icons.AutoMirrored.Filled.Reply, stringResource(R.string.chat_reply), onReply)
                        if (onCopy != null) {
                            if (onReply != null) HorizontalDivider()
                            ActionRow(Icons.Filled.ContentCopy, stringResource(R.string.chat_copy), onCopy)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(min = 200.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Text(label, modifier = Modifier.padding(start = 12.dp))
    }
}
