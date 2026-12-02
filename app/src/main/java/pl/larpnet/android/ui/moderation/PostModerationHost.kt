package pl.larpnet.android.ui.moderation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import kotlinx.coroutines.delay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import pl.larpnet.android.R
import pl.larpnet.android.data.model.Account
import pl.larpnet.android.data.model.Status
import pl.larpnet.android.data.repository.ProfileRepository
import pl.larpnet.android.ui.common.ReportSheet
import pl.larpnet.android.ui.timeline.StatusModerationActions

data class ReportTarget(val accountId: String, val accountAcct: String, val statusIds: List<String>)

/**
 * Per-screen state holder (not a ViewModel -- it only owns transient dialog/sheet state, nothing
 * that needs to survive a config change) for the block/report affordances on [StatusCard]'s
 * overflow menu. One instance is created per screen root (Timeline/Thread/Profile) via
 * [rememberPostModerationHost] and its dialogs rendered once via [PostModerationDialogs], mirroring
 * how [pl.larpnet.android.ui.common.MediaGalleryDialog] is already rendered once per StatusCard
 * rather than duplicated per menu item.
 *
 * Doesn't gate on "is this my own post" -- Timeline/Thread have no cheap way to know the current
 * user's account id at this layer, so the overflow menu appears on every post there (only
 * ProfileScreen's own-profile branch swaps it for the existing onDelete-only path). Blocking or
 * reporting yourself is a harmless edge case the server rejects, not a crash.
 */
class PostModerationHost(
    private val profileRepository: ProfileRepository,
    private val hiddenPostsStore: LocalPostFilterStore,
    private val blockedPostsStore: LocalPostFilterStore,
    private val scope: CoroutineScope,
    private val onAccountBlocked: (accountId: String) -> Unit,
) {
    var reportTarget by mutableStateOf<ReportTarget?>(null)
        private set
    var blockPostTarget by mutableStateOf<Status?>(null)
        private set
    var blockAccountTarget by mutableStateOf<Account?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** The post just hidden, for the "Post hidden · Undo" message; cleared when it goes away. */
    var justHidden by mutableStateOf<String?>(null)
        private set

    fun actionsFor(status: Status): StatusModerationActions {
        val display = status.reblog ?: status
        return StatusModerationActions(
            onHidePost = {
                hiddenPostsStore.add(display.id)
                justHidden = display.id
            },
            onBlockPost = { blockPostTarget = display },
            onBlockAccount = { blockAccountTarget = display.account },
            onReportPost = { reportTarget = ReportTarget(display.account.id, display.account.acct, listOf(display.id)) },
            onReportAccount = { reportTarget = ReportTarget(display.account.id, display.account.acct, emptyList()) },
        )
    }

    fun dismissBlockPost() {
        blockPostTarget = null
    }

    fun confirmBlockPost() {
        blockPostTarget?.let { blockedPostsStore.add(it.id) }
        blockPostTarget = null
    }

    fun dismissBlockAccount() {
        blockAccountTarget = null
    }

    fun confirmBlockAccount() {
        val account = blockAccountTarget ?: return
        blockAccountTarget = null
        scope.launch {
            profileRepository.block(account.id)
                .onSuccess { onAccountBlocked(account.id) }
                .onFailure { error = it.message }
        }
    }

    fun dismissReport() {
        reportTarget = null
    }

    fun submitReport(category: String, comment: String) {
        val target = reportTarget ?: return
        reportTarget = null
        scope.launch {
            profileRepository.report(target.accountId, comment, category, target.statusIds)
                .onFailure { error = it.message }
        }
    }

    fun dismissError() {
        error = null
    }

    fun undoHide() {
        justHidden?.let { hiddenPostsStore.remove(it) }
        justHidden = null
    }

    fun dismissHidden() {
        justHidden = null
    }
}

@Composable
fun rememberPostModerationHost(
    profileRepository: ProfileRepository,
    hiddenPostsStore: LocalPostFilterStore,
    blockedPostsStore: LocalPostFilterStore,
    onAccountBlocked: (accountId: String) -> Unit,
): PostModerationHost {
    val scope = rememberCoroutineScope()
    return remember {
        PostModerationHost(profileRepository, hiddenPostsStore, blockedPostsStore, scope, onAccountBlocked)
    }
}

/** Renders every dialog/sheet [host]'s state can trigger. Attach once per screen root, alongside
 * the [StatusCard][pl.larpnet.android.ui.timeline.StatusCard] calls that feed it via [PostModerationHost.actionsFor]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostModerationDialogs(host: PostModerationHost) {
    // Right after hiding a post: undo, and where to find it later (Settings → Hidden posts).
    host.justHidden?.let { hidden ->
        LaunchedEffect(hidden) {
            delay(8000)
            if (host.justHidden == hidden) host.dismissHidden()
        }
        Popup(alignment = Alignment.BottomCenter, offset = IntOffset(0, -260)) {
            Surface(
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shape = RoundedCornerShape(12.dp),
                shadowElevation = 6.dp,
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Text(stringResource(R.string.post_hidden), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.post_hidden_where), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = host::undoHide) {
                        Text(stringResource(R.string.post_hidden_undo), color = MaterialTheme.colorScheme.inversePrimary)
                    }
                }
            }
        }
    }

    host.blockPostTarget?.let {
        AlertDialog(
            onDismissRequest = host::dismissBlockPost,
            title = { Text(stringResource(R.string.moderation_block_post)) },
            text = { Text(stringResource(R.string.moderation_block_post_confirm)) },
            confirmButton = { TextButton(onClick = host::confirmBlockPost) { Text(stringResource(R.string.moderation_block_post)) } },
            dismissButton = { TextButton(onClick = host::dismissBlockPost) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }

    host.blockAccountTarget?.let { account ->
        AlertDialog(
            onDismissRequest = host::dismissBlockAccount,
            title = { Text(stringResource(R.string.moderation_block_account, account.acct)) },
            text = { Text(stringResource(R.string.moderation_block_account_confirm, account.acct)) },
            confirmButton = { TextButton(onClick = host::confirmBlockAccount) { Text(stringResource(R.string.moderation_block_account_confirm_button)) } },
            dismissButton = { TextButton(onClick = host::dismissBlockAccount) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }

    host.reportTarget?.let { target ->
        ReportSheet(
            accountAcct = target.accountAcct,
            onDismiss = host::dismissReport,
            onSubmit = { category, comment -> host.submitReport(category, comment) },
        )
    }

    host.error?.let { message ->
        AlertDialog(
            onDismissRequest = host::dismissError,
            title = { Text(stringResource(R.string.error_generic)) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = host::dismissError) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
}
