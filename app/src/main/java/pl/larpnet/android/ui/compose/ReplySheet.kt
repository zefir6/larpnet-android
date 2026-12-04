package pl.larpnet.android.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.jsoup.Jsoup
import pl.larpnet.android.R
import pl.larpnet.android.data.model.Status
import pl.larpnet.android.data.repository.StatusRepository

/**
 * The quick way to answer a post: a small sheet with the post being answered, one text field and
 * Send. "Full editor" hands the draft over to [ComposeScreen] (visibility, pictures, tags, polls),
 * which used to be the only way to reply -- a whole screen for a one-line answer.
 *
 * Posts like the full composer does for a reply with no options touched (default visibility; the
 * server gives a comment its thread's audience anyway).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReplySheet(
    replyTo: Status,
    initialText: String,
    statusRepository: StatusRepository,
    onDraftChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onExpand: (text: String) -> Unit,
    onPosted: () -> Unit,
) {
    var text by remember { mutableStateOf(initialText) }
    var isPosting by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // No swipe-away while a send is in flight: cancelling it there could still leave the reply
    // posted, with the sheet gone and the draft kept.
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !isPosting },
    )
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    val author = replyTo.account.displayName.ifBlank { replyTo.account.acct }
    val excerpt = remember(replyTo.id) {
        Jsoup.parse(replyTo.content).text().ifBlank { replyTo.spoilerText }
    }

    fun send() {
        if (text.isBlank() || isPosting) return
        isPosting = true
        failed = false
        scope.launch {
            statusRepository.post(text = text, inReplyToId = replyTo.id).fold(
                onSuccess = {
                    isPosting = false
                    onPosted()
                },
                onFailure = {
                    isPosting = false
                    failed = true
                },
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isPosting) onDismiss() },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.reply_sheet_to, author),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (excerpt.isNotBlank()) {
                Text(
                    excerpt,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    onDraftChange(it)
                },
                placeholder = { Text(stringResource(R.string.reply_sheet_hint)) },
                enabled = !isPosting,
                minLines = 2,
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .testTag("reply_sheet_text"),
            )
            if (failed) {
                Text(
                    stringResource(R.string.compose_error),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextButton(onClick = { onExpand(text) }, enabled = !isPosting) {
                    Icon(Icons.Filled.OpenInFull, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.reply_sheet_full_editor))
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = ::send,
                    enabled = text.isNotBlank() && !isPosting,
                    modifier = Modifier.testTag("reply_sheet_send"),
                ) {
                    if (isPosting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.reply_sheet_send))
                }
            }
        }
    }
}
