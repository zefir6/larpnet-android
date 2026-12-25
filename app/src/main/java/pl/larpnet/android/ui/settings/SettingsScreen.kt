package pl.larpnet.android.ui.settings

import android.Manifest
import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.media.Ringtone
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import pl.larpnet.android.BuildConfig
import pl.larpnet.android.R
import pl.larpnet.android.data.auth.ChatNameDisplay
import pl.larpnet.android.data.auth.TokenStore
import pl.larpnet.android.data.matrix.MatrixRepository
import pl.larpnet.android.data.repository.AuthRepository
import pl.larpnet.android.data.repository.ProfileRepository
import pl.larpnet.android.data.repository.PushRepository
import pl.larpnet.android.data.repository.UpdateChecker
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.push.ChatPreview
import pl.larpnet.android.push.ChatSound
import pl.larpnet.android.push.ChatSounds
import pl.larpnet.android.push.PushControl
import pl.larpnet.android.push.PushNotifications
import pl.larpnet.android.ui.chat.RecoveryKeyDialog
import pl.larpnet.android.ui.chat.RecoveryKeyMode
import pl.larpnet.android.ui.chat.RecoveryPhraseDialog
import pl.larpnet.android.ui.common.AvatarImage
import pl.larpnet.android.ui.nav.AppDestination
import pl.larpnet.android.ui.nav.NavigationLayoutStore
import pl.larpnet.android.ui.nav.NotificationsBellAction
import pl.larpnet.android.ui.nav.TopBarMenuButton
import pl.larpnet.android.ui.theme.larpnetTopAppBarColors
import pl.larpnet.android.ui.common.readableWidth

/**
 * The Mastodon-compatible API only exposes a handful of Friendica's web profile settings
 * (display name, bio, plus the three switches below, all via `update_credentials`). Avatar
 * and header photo uploads are NOT reachable here despite `update_credentials` accepting
 * `avatar`/`header` params: that endpoint is PATCH-only (static/routes.config.php) and PHP
 * never populates $_FILES for a PATCH body, so Photo::uploadAvatar's `!empty($files)` guard
 * is always false server-side -- confirmed live (contact photo GUID unchanged after upload).
 *
 * Custom profile fields, birthday, and interface language have NO write path anywhere on
 * this server -- not just on the Mastodon layer. Checked every API surface Friendica exposes:
 * `update_credentials`'s `fields_attributes` param is accepted and never read; no `dob` field
 * exists anywhere in the Mastodon Account object or its update path; `GET /api/v1/preferences`
 * is GET-only (routes.config.php) and is the one place language is genuinely readable, but
 * nothing writes it -- `Source.language` in the verify_credentials response is hardcoded to
 * `''` and never wired up. Account language is therefore not shown in this screen at all
 * (only the [App language][settings_app_language_section] picker, which is app-local and has
 * nothing to do with this); its hint text points users to the website instead. The
 * Twitter-compatible
 * legacy endpoints (`account/update_profile`, `profile/show`) don't cover them either. All
 * three, plus everything else on /settings/profile and the rest of /settings (2FA, connected
 * apps, addons, data export, delegation, ...), live behind session-cookie HTML forms with no
 * JSON API -- the only way to reach any of it from here is linking out, see [settings_open_web].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: (() -> Unit)? = null,
    onOpenProfile: () -> Unit,
    onLoggedOut: () -> Unit,
    onOpenBlockedAccounts: () -> Unit = {},
    onOpenHiddenPosts: () -> Unit = {},
    onOpenBlockedPosts: () -> Unit = {},
    onOpenFollowedThreads: () -> Unit = {},
    onOpenLinkedAccounts: () -> Unit = {},
    topBar: List<AppDestination> = emptyList(),
    onOpenTopBarDestination: (AppDestination) -> Unit = {},
    onOpenNotifications: () -> Unit = {},
) {
    val appContainer = rememberAppContainer()
    val viewModel: SettingsViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                SettingsViewModel(
                    appContainer.profileRepository,
                    appContainer.authRepository,
                    appContainer.tokenStore,
                    appContainer.pushRepository,
                    appContainer.updateChecker,
                )
            }
        },
    )
    val state = viewModel.uiState
    val context = LocalContext.current

    var appLocaleTag by remember { mutableStateOf(context.currentAppLocaleTag()) }
    var showChatTimestamps by remember { mutableStateOf(appContainer.tokenStore.showChatTimestamps) }
    var chatNameDisplay by remember { mutableStateOf(appContainer.tokenStore.chatNameDisplay) }
    var showChatNameDialog by remember { mutableStateOf(false) }
    var chatSound by remember { mutableStateOf(ChatSounds.current(context)) }
    var showChatSoundDialog by remember { mutableStateOf(false) }
    var chatPreviewText by remember { mutableStateOf(ChatPreview.showText(context)) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    var serverAddress by remember { mutableStateOf(appContainer.tokenStore.instanceBaseUrl ?: BuildConfig.DEFAULT_INSTANCE) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Permission result doesn't change what we do -- push starts either way, see PushControl. */ }

    fun setPushEnabled(enabled: Boolean) {
        viewModel.setPushEnabled(enabled)
        if (enabled) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            // NtfyListenerService (ntfy-based build only, BuildConfig.FCM_PUSH_ENABLED false)
            // holds a persistent socket with no OS-scheduled wakeups behind it -- on most
            // non-Pixel OEMs (Samsung/Xiaomi/OnePlus/...) the battery manager kills exactly this
            // kind of "quiet" background service after the screen's been off a while, unless the
            // app is exempted from battery optimization. Ask once, right when the user opts into
            // push, same moment as the notification-permission prompt above. FCM (Play Store
            // build) is OS-scheduled delivery, no always-on connection to protect.
            if (!BuildConfig.FCM_PUSH_ENABLED) {
                val powerManager = context.getSystemService(PowerManager::class.java)
                if (powerManager?.isIgnoringBatteryOptimizations(context.packageName) == false) {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}"),
                        ),
                    )
                }
            }
            PushControl.start(context, appContainer)
        } else {
            PushControl.stop(context, appContainer)
        }
    }

    if (showServerDialog) {
        ServerAddressDialog(
            current = serverAddress,
            onDismiss = { showServerDialog = false },
            onSave = { newAddress ->
                appContainer.tokenStore.instanceBaseUrl = newAddress
                serverAddress = newAddress
                showServerDialog = false
            },
        )
    }

    if (showChatNameDialog) {
        ChatNameDisplayDialog(
            current = chatNameDisplay,
            onDismiss = { showChatNameDialog = false },
            onSelect = {
                chatNameDisplay = it
                appContainer.matrixRepository.setChatNameDisplay(it)
                showChatNameDialog = false
            },
        )
    }

    if (showChatSoundDialog) {
        ChatSoundDialog(
            current = chatSound,
            onDismiss = { showChatSoundDialog = false },
            onSave = {
                PushNotifications.setChatSound(context, it)
                chatSound = it
                showChatSoundDialog = false
            },
        )
    }

    if (showLanguageDialog) {
        AppLanguageDialog(
            current = appLocaleTag,
            onDismiss = { showLanguageDialog = false },
            onSelect = { tag ->
                if (Build.VERSION.SDK_INT >= 33) {
                    // Writing through AppCompatDelegate here was unreliable (silently failed
                    // to persist on a non-AppCompatActivity host); the platform LocaleManager
                    // takes the write directly and reliably, and the OS auto-recreates all of
                    // the app's activities on its own -- no manual recreate() needed or wanted.
                    context.getSystemService(LocaleManager::class.java)?.applicationLocales =
                        if (tag.isEmpty()) android.os.LocaleList.getEmptyLocaleList() else android.os.LocaleList.forLanguageTags(tag)
                } else {
                    AppCompatDelegate.setApplicationLocales(
                        if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag),
                    )
                    // AppCompat's automatic recreate-on-locale-change hooks into
                    // AppCompatActivity; MainActivity is a plain ComponentActivity, so on
                    // pre-33 (no platform LocaleManager) nothing else will trigger a redraw.
                    context.findActivity()?.recreate()
                }
                appLocaleTag = tag
                showLanguageDialog = false
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = larpnetTopAppBarColors(),
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                        }
                    } else {
                        TopBarMenuButton(topBar, onOpenTopBarDestination)
                    }
                },
                actions = { NotificationsBellAction(onOpenNotifications) },
            )
        },
    ) { padding ->
        if (state.isLoading) {
            CircularProgressIndicator(modifier = Modifier.padding(padding).padding(16.dp))
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .readableWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenProfile)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AvatarImage(url = state.avatar, contentDescription = state.displayName, size = 56.dp)
                    Column(modifier = Modifier.padding(start = 16.dp).weight(1f)) {
                        Text(state.displayName.ifBlank { state.acct }, style = MaterialTheme.typography.titleMedium)
                        Text("@${state.acct}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SettingsLinkRow(
                    icon = Icons.Filled.Groups,
                    label = stringResource(R.string.linked_title),
                    hint = null,
                    onClick = onOpenLinkedAccounts,
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SectionLabel(stringResource(R.string.settings_privacy_section))
                SettingsSwitchRow(
                    label = stringResource(R.string.edit_profile_locked),
                    checked = state.locked,
                    onCheckedChange = viewModel::onLockedChange,
                )
                SettingsSwitchRow(
                    label = stringResource(R.string.edit_profile_discoverable),
                    checked = state.discoverable,
                    onCheckedChange = viewModel::onDiscoverableChange,
                )
                SettingsSwitchRow(
                    label = stringResource(R.string.edit_profile_bot),
                    checked = state.bot,
                    onCheckedChange = viewModel::onBotChange,
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SectionLabel(stringResource(R.string.settings_app_language_section))
                SettingsLinkRow(
                    icon = Icons.Filled.Language,
                    label = appLanguageLabel(appLocaleTag),
                    hint = stringResource(R.string.settings_app_language_hint),
                    onClick = { showLanguageDialog = true },
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                val bottomBarOrder by appContainer.navigationLayoutStore.bottomBar.collectAsState()
                val topBarOrder by appContainer.navigationLayoutStore.topBar.collectAsState()
                val moreOrder by appContainer.navigationLayoutStore.more.collectAsState()

                SectionLabel(stringResource(R.string.settings_bottom_nav_order_section))
                bottomBarOrder.forEachIndexed { index, destination ->
                    NavZoneRow(
                        destination = destination,
                        zone = NavigationLayoutStore.Zone.BOTTOM_BAR,
                        bottomBarCount = bottomBarOrder.size,
                        canMoveUp = index > 0,
                        canMoveDown = index < bottomBarOrder.lastIndex,
                        onMoveUp = {
                            appContainer.navigationLayoutStore.setBottomBar(
                                bottomBarOrder.toMutableList().apply { add(index - 1, removeAt(index)) },
                            )
                        },
                        onMoveDown = {
                            appContainer.navigationLayoutStore.setBottomBar(
                                bottomBarOrder.toMutableList().apply { add(index + 1, removeAt(index)) },
                            )
                        },
                        onMoveToZone = { zone -> appContainer.navigationLayoutStore.move(destination, zone) },
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SectionLabel(stringResource(R.string.settings_top_bar_section))
                topBarOrder.forEachIndexed { index, destination ->
                    NavZoneRow(
                        destination = destination,
                        zone = NavigationLayoutStore.Zone.TOP_BAR,
                        bottomBarCount = bottomBarOrder.size,
                        canMoveUp = index > 0,
                        canMoveDown = index < topBarOrder.lastIndex,
                        onMoveUp = {
                            appContainer.navigationLayoutStore.setTopBar(
                                topBarOrder.toMutableList().apply { add(index - 1, removeAt(index)) },
                            )
                        },
                        onMoveDown = {
                            appContainer.navigationLayoutStore.setTopBar(
                                topBarOrder.toMutableList().apply { add(index + 1, removeAt(index)) },
                            )
                        },
                        onMoveToZone = { zone -> appContainer.navigationLayoutStore.move(destination, zone) },
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SectionLabel(stringResource(R.string.settings_more_section))
                moreOrder.forEachIndexed { index, destination ->
                    NavZoneRow(
                        destination = destination,
                        zone = NavigationLayoutStore.Zone.MORE,
                        bottomBarCount = bottomBarOrder.size,
                        canMoveUp = index > 0,
                        canMoveDown = index < moreOrder.lastIndex,
                        onMoveUp = {
                            appContainer.navigationLayoutStore.setMore(
                                moreOrder.toMutableList().apply { add(index - 1, removeAt(index)) },
                            )
                        },
                        onMoveDown = {
                            appContainer.navigationLayoutStore.setMore(
                                moreOrder.toMutableList().apply { add(index + 1, removeAt(index)) },
                            )
                        },
                        onMoveToZone = { zone -> appContainer.navigationLayoutStore.move(destination, zone) },
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SectionLabel(stringResource(R.string.settings_push_section))
                if (state.pushAvailable) {
                    SettingsSwitchRow(
                        label = stringResource(R.string.settings_push_enable),
                        checked = state.pushEnabled,
                        onCheckedChange = ::setPushEnabled,
                    )
                    Text(
                        stringResource(R.string.settings_push_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                } else {
                    Text(
                        stringResource(R.string.settings_push_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SettingsLinkRow(
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    label = stringResource(R.string.settings_open_web),
                    hint = stringResource(R.string.settings_open_web_hint),
                    onClick = {
                        val url = viewModel.webProfileSettingsUrl()
                        if (url != null) {
                            CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
                        }
                    },
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SectionLabel(stringResource(R.string.settings_advanced_section))
                SettingsLinkRow(
                    icon = Icons.Filled.Dns,
                    label = serverAddress,
                    hint = stringResource(R.string.settings_server_address_hint),
                    onClick = { showServerDialog = true },
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SectionLabel(stringResource(R.string.settings_chat_section))
                ChatEncryptionSection(appContainer.matrixRepository)
                SettingsSwitchRow(
                    label = stringResource(R.string.settings_show_chat_timestamps),
                    checked = showChatTimestamps,
                    onCheckedChange = {
                        showChatTimestamps = it
                        appContainer.tokenStore.showChatTimestamps = it
                    },
                )
                SettingsLinkRow(
                    icon = Icons.Filled.Person,
                    label = stringResource(chatNameDisplayLabel(chatNameDisplay)),
                    hint = stringResource(R.string.settings_chat_name_display),
                    onClick = { showChatNameDialog = true },
                )
                SettingsLinkRow(
                    icon = Icons.Filled.MusicNote,
                    label = stringResource(chatSound.labelRes),
                    hint = stringResource(R.string.settings_chat_sound),
                    onClick = { showChatSoundDialog = true },
                )
                SettingsSwitchRow(
                    label = stringResource(R.string.settings_chat_preview),
                    checked = chatPreviewText,
                    onCheckedChange = {
                        chatPreviewText = it
                        PushNotifications.setChatPreview(context, it)
                    },
                )
                Text(
                    stringResource(R.string.settings_chat_preview_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SectionLabel(stringResource(R.string.settings_moderation_section))
                SettingsLinkRow(
                    icon = Icons.Filled.Block,
                    label = stringResource(R.string.blocked_accounts_title),
                    hint = null,
                    onClick = onOpenBlockedAccounts,
                )
                SettingsLinkRow(
                    icon = Icons.Filled.VisibilityOff,
                    label = stringResource(R.string.hidden_posts_title),
                    hint = null,
                    onClick = onOpenHiddenPosts,
                )
                SettingsLinkRow(
                    icon = Icons.Filled.Block,
                    label = stringResource(R.string.blocked_posts_title),
                    hint = null,
                    onClick = onOpenBlockedPosts,
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SectionLabel(stringResource(R.string.settings_following_section))
                SettingsLinkRow(
                    icon = Icons.Filled.Bookmarks,
                    label = stringResource(R.string.followed_threads_title),
                    hint = null,
                    onClick = onOpenFollowedThreads,
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SectionLabel(stringResource(R.string.settings_safety_section))
                SettingsLinkRow(
                    icon = Icons.Filled.Report,
                    label = stringResource(R.string.settings_report_abuse),
                    hint = stringResource(R.string.settings_report_abuse_hint),
                    onClick = {
                        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:admin@larpnet.pl")).apply {
                            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.settings_report_abuse_subject))
                        }
                        context.startActivity(intent)
                    },
                )
                SettingsLinkRow(
                    icon = Icons.Filled.Shield,
                    label = stringResource(R.string.settings_child_safety_standards),
                    hint = stringResource(R.string.settings_child_safety_standards_hint),
                    onClick = {
                        CustomTabsIntent.Builder().build()
                            .launchUrl(context, Uri.parse("https://larpnet.pl/child-safety-standards.html"))
                    },
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                // Both distribution flavors check for updates (GitHub Releases or Play Core --
                // see di/UpdateCheckerFactory.kt), so this section shows for both.
                if (BuildConfig.UPDATE_CHECK_ENABLED) {
                    SectionLabel(stringResource(R.string.settings_update_section))
                    SettingsLinkRow(
                        icon = Icons.Filled.SystemUpdate,
                        label = stringResource(R.string.settings_check_for_updates),
                        hint = when {
                            state.isCheckingForUpdate -> stringResource(R.string.settings_checking_for_updates)
                            state.upToDateMessageVisible -> stringResource(R.string.settings_up_to_date)
                            else -> stringResource(R.string.settings_current_version, BuildConfig.VERSION_NAME)
                        },
                        onClick = viewModel::checkForUpdates,
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                }

                SettingsLinkRow(
                    icon = Icons.AutoMirrored.Filled.Logout,
                    label = stringResource(R.string.profile_logout),
                    hint = null,
                    onClick = { PushControl.stop(context, appContainer); viewModel.logout(); onLoggedOut() },
                )

                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                }
            }
        }
    }
}

/**
 * AppCompatDelegate.getApplicationLocales() only reflects reality for AppCompatActivity
 * hosts -- MainActivity is a plain ComponentActivity, so its internal cache never syncs
 * even though setApplicationLocales() correctly persists to the OS (confirmed live via
 * `adb shell cmd locale get-app-locales`, and the rest of the UI genuinely re-localizes).
 * Read straight from the platform LocaleManager instead, which is authoritative on 33+;
 * AppCompatDelegate's own SharedPreferences-backed store is the real source pre-33, where
 * this divergence doesn't exist.
 */
private fun Context.currentAppLocaleTag(): String {
    if (Build.VERSION.SDK_INT >= 33) {
        return getSystemService(LocaleManager::class.java)?.applicationLocales?.toLanguageTags().orEmpty()
    }
    return AppCompatDelegate.getApplicationLocales().toLanguageTags()
}

private fun Context.findActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

@Composable
private fun appLanguageLabel(tag: String): String = when (tag) {
    "" -> stringResource(R.string.settings_app_language_system)
    "pl" -> "Polski"
    "en" -> "English"
    else -> tag
}

private val appLanguageOptions = listOf("" to null, "pl" to "Polski", "en" to "English")

private fun chatNameDisplayLabel(mode: ChatNameDisplay): Int = when (mode) {
    ChatNameDisplay.FULL -> R.string.settings_chat_name_full
    ChatNameDisplay.HANDLE -> R.string.settings_chat_name_handle
    ChatNameDisplay.BOTH -> R.string.settings_chat_name_both
}

@Composable
private fun ChatNameDisplayDialog(current: ChatNameDisplay, onDismiss: () -> Unit, onSelect: (ChatNameDisplay) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_chat_name_display)) },
        text = {
            Column(Modifier.selectableGroup()) {
                ChatNameDisplay.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = mode == current, onClick = { onSelect(mode) }, role = Role.RadioButton)
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = mode == current, onClick = null)
                        Text(stringResource(chatNameDisplayLabel(mode)), modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        },
    )
}

/**
 * Tapping a sound plays it and marks it; Save applies it (switching sounds replaces the chat
 * notification channel, see ChatSounds, so that happens once, not on every preview tap).
 */
@Composable
private fun ChatSoundDialog(current: ChatSound, onDismiss: () -> Unit, onSave: (ChatSound) -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(current) }
    var playing by remember { mutableStateOf<Ringtone?>(null) }
    DisposableEffect(Unit) { onDispose { playing?.stop() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_chat_sound)) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.settings_chat_sound_preview_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                ChatSound.entries.forEach { sound ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = sound == selected,
                                onClick = {
                                    selected = sound
                                    playing?.stop()
                                    playing = ChatSounds.preview(context, sound)
                                },
                                role = Role.RadioButton,
                            )
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = sound == selected, onClick = null)
                        Text(stringResource(sound.labelRes), modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(selected) }) { Text(stringResource(R.string.edit_profile_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        },
    )
}

@Composable
private fun AppLanguageDialog(current: String, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_app_language_section)) },
        text = {
            Column(Modifier.selectableGroup()) {
                appLanguageOptions.forEach { (tag, name) ->
                    val label = name ?: stringResource(R.string.settings_app_language_system)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = tag == current, onClick = { onSelect(tag) }, role = Role.RadioButton)
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = tag == current, onClick = null)
                        Text(label, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        },
    )
}

/**
 * LARPnet is a single-instance app -- Login no longer shows a server-address field, it logs
 * straight into [BuildConfig.DEFAULT_INSTANCE] (or whatever this dialog last saved, since
 * [pl.larpnet.android.data.auth.TokenStore.instanceBaseUrl] survives logout). This is the one
 * escape hatch for anyone who needs a different instance (e.g. a staging server) -- the change
 * only takes effect on the next login, not the current session.
 */
@Composable
private fun ServerAddressDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var value by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_advanced_section)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.settings_server_address_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(stringResource(R.string.login_instance_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { value.trim().ifBlank { null }?.let(onSave) },
                enabled = value.isNotBlank(),
            ) { Text(stringResource(R.string.edit_profile_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        },
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SettingsSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}


/**
 * One reorderable row in one of the three nav zone lists -- up/down arrows reorder within the
 * zone, and the overflow menu offers moving to whichever of the *other two* zones is currently a
 * valid target (mirrors iOS's per-row swipe actions, adapted to Android's list-row conventions).
 * "Move to bottom bar" is hidden once it's at [NavigationLayoutStore.MAXIMUM_BOTTOM_BAR_COUNT],
 * and the whole overflow menu is hidden for a bottom-bar row once the bar is down to
 * [NavigationLayoutStore.MINIMUM_BOTTOM_BAR_COUNT] -- both mirror [NavigationLayoutStore.move]'s
 * own no-ops.
 */
@Composable
private fun NavZoneRow(
    destination: AppDestination,
    zone: NavigationLayoutStore.Zone,
    bottomBarCount: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveToZone: (NavigationLayoutStore.Zone) -> Unit,
) {
    val atBottomBarFloor = zone == NavigationLayoutStore.Zone.BOTTOM_BAR &&
        bottomBarCount <= NavigationLayoutStore.MINIMUM_BOTTOM_BAR_COUNT
    val validTargets = if (atBottomBarFloor) {
        emptyList()
    } else {
        NavigationLayoutStore.Zone.entries.filter { target ->
            target != zone && (target != NavigationLayoutStore.Zone.BOTTOM_BAR || bottomBarCount < NavigationLayoutStore.MAXIMUM_BOTTOM_BAR_COUNT)
        }
    }
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(destination.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(destination.labelRes), modifier = Modifier.padding(start = 16.dp).weight(1f))
        IconButton(onClick = onMoveUp, enabled = canMoveUp) {
            Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.settings_bottom_nav_move_up))
        }
        IconButton(onClick = onMoveDown, enabled = canMoveDown) {
            Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.settings_bottom_nav_move_down))
        }
        if (validTargets.isNotEmpty()) {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.settings_nav_move_menu))
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    validTargets.forEach { target ->
                        DropdownMenuItem(
                            text = { Text(stringResource(zoneMoveLabel(target))) },
                            onClick = {
                                menuExpanded = false
                                onMoveToZone(target)
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun zoneMoveLabel(zone: NavigationLayoutStore.Zone): Int = when (zone) {
    NavigationLayoutStore.Zone.BOTTOM_BAR -> R.string.settings_nav_move_to_bottom_bar
    NavigationLayoutStore.Zone.TOP_BAR -> R.string.settings_nav_move_to_top_bar
    NavigationLayoutStore.Zone.MORE -> R.string.settings_nav_move_to_more
}

@Composable
private fun SettingsLinkRow(
    icon: ImageVector,
    label: String,
    hint: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(modifier = Modifier.padding(start = 16.dp)) {
            Text(label)
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Chat encryption rows -- see friendica-larpnet's `addon/larpnet_matrix/CLAUDE.md` "Encryption
 * modes". Standard mode (server holds the recovery passphrase, history unlocks itself): "show my
 * phrase" + switch to private. Private mode (or a server without escrow): the old manual
 * "Unlock chat history"/"Reset recovery key" entry points, plus switch back to standard.
 *
 * "Unlock chat history" exists because the restore flow is auto-prompted only once per
 * [ChatViewModel] (see MatrixRepository.ensureEncryption()), and tapping "Later" there used to
 * leave no way back in -- confirmed live: a device stuck in that state shows every conversation
 * as empty, not just undecryptable placeholders. Safe to run even when already unlocked.
 */
@Composable
private fun ChatEncryptionSection(repository: MatrixRepository) {
    var encryption by remember { mutableStateOf(repository.encryptionInfo) }
    var dialogInstance by remember { mutableStateOf(0) }
    var openDialog by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val lockedMessage = stringResource(R.string.encryption_device_locked)
    val failedMessage = stringResource(R.string.encryption_switch_failed)

    LaunchedEffect(Unit) {
        repository.fetchEncryptionInfo()?.let { encryption = it }
    }

    fun open(name: String) {
        dialogInstance++
        error = null
        openDialog = name
    }

    fun closeAndRefresh() {
        openDialog = null
        encryption = repository.encryptionInfo
    }

    val enc = encryption
    if (enc != null && (enc.isStandard || enc.isPrivate)) {
        Text(
            text = stringResource(if (enc.isStandard) R.string.encryption_mode_standard else R.string.encryption_mode_private),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
    if (enc?.isStandard == true) {
        SettingsLinkRow(
            icon = Icons.Filled.Key,
            label = stringResource(R.string.encryption_show_phrase),
            hint = null,
            onClick = { open("phrase") },
        )
        SettingsLinkRow(
            icon = Icons.Filled.Lock,
            label = stringResource(R.string.encryption_switch_to_private),
            hint = stringResource(R.string.encryption_switch_to_private_hint),
            onClick = { open("private") },
        )
    } else {
        SettingsLinkRow(
            icon = Icons.Filled.LockOpen,
            label = stringResource(R.string.recovery_title_restore),
            hint = null,
            onClick = { open("restore") },
        )
        if (enc?.isPrivate == true) {
            SettingsLinkRow(
                icon = Icons.Filled.Key,
                label = stringResource(R.string.encryption_switch_to_standard),
                hint = null,
                onClick = { open("standard") },
            )
        }
        SettingsLinkRow(
            icon = Icons.Filled.Lock,
            label = stringResource(R.string.settings_reset_recovery_key),
            hint = null,
            onClick = { open("reset_confirm") },
        )
    }
    error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
    }

    when (openDialog) {
        "phrase" -> enc?.passphrase?.let { RecoveryPhraseDialog(it, onDismiss = { openDialog = null }) }
        "private" -> RecoveryKeyDialog(
            mode = RecoveryKeyMode.PRIVATE,
            repository = repository,
            instanceKey = dialogInstance,
            onDone = ::closeAndRefresh,
            onSkip = { openDialog = null },
        )
        "restore" -> RecoveryKeyDialog(
            mode = RecoveryKeyMode.RESTORE,
            repository = repository,
            instanceKey = dialogInstance,
            onDone = { openDialog = null },
            onSkip = { openDialog = null },
        )
        "reset" -> RecoveryKeyDialog(
            mode = RecoveryKeyMode.RESET,
            repository = repository,
            instanceKey = dialogInstance,
            onDone = { openDialog = null },
        )
        "reset_confirm" -> AlertDialog(
            onDismissRequest = { openDialog = null },
            title = { Text(stringResource(R.string.settings_reset_recovery_key)) },
            text = { Text(stringResource(R.string.settings_reset_recovery_key_confirm)) },
            confirmButton = {
                TextButton(onClick = { open("reset") }) { Text(stringResource(R.string.settings_reset_recovery_key_confirm_action)) }
            },
            dismissButton = {
                TextButton(onClick = { openDialog = null }) { Text(stringResource(R.string.dialog_cancel)) }
            },
        )
        "standard" -> AlertDialog(
            onDismissRequest = { if (!busy) openDialog = null },
            title = { Text(stringResource(R.string.encryption_switch_to_standard)) },
            text = { Text(stringResource(R.string.encryption_standard_confirm)) },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                repository.switchToStandard()
                                closeAndRefresh()
                            } catch (e: MatrixRepository.DeviceLockedException) {
                                openDialog = null
                                error = lockedMessage
                            } catch (e: Exception) {
                                openDialog = null
                                error = failedMessage
                            }
                            busy = false
                        }
                    },
                ) { Text(stringResource(R.string.encryption_switch_confirm_action)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { openDialog = null }) { Text(stringResource(R.string.dialog_cancel)) }
            },
        )
    }
}

private data class SettingsUiState(
    val isLoading: Boolean = true,
    val displayName: String = "",
    val acct: String = "",
    val avatar: String = "",
    val locked: Boolean = false,
    val discoverable: Boolean = true,
    val bot: Boolean = false,
    val pushAvailable: Boolean = false,
    val pushEnabled: Boolean = false,
    val isCheckingForUpdate: Boolean = false,
    val upToDateMessageVisible: Boolean = false,
    val error: String? = null,
)

private class SettingsViewModel(
    private val profileRepository: ProfileRepository,
    private val authRepository: AuthRepository,
    private val tokenStore: TokenStore,
    private val pushRepository: PushRepository,
    private val updateChecker: UpdateChecker,
) : ViewModel() {

    var uiState by mutableStateOf(SettingsUiState(pushEnabled = tokenStore.pushEnabled))
        private set

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            profileRepository.me().fold(
                onSuccess = { account ->
                    uiState = uiState.copy(
                        isLoading = false,
                        displayName = account.displayName,
                        acct = account.acct,
                        avatar = account.avatar,
                        locked = account.locked,
                        discoverable = account.discoverable,
                        bot = account.bot,
                    )
                },
                onFailure = { e -> uiState = uiState.copy(isLoading = false, error = e.message) },
            )
            pushRepository.config().onSuccess { config ->
                uiState = uiState.copy(pushAvailable = config.enabled)
            }
        }
    }

    fun setPushEnabled(value: Boolean) {
        tokenStore.pushEnabled = value
        uiState = uiState.copy(pushEnabled = value)
    }

    /** Manual check, unlike the cold-start one in NavGraph -- always hits the network and always
     * reports the truth (see UpdateChecker.checkNow), even for a previously-dismissed version. */
    fun checkForUpdates() {
        uiState = uiState.copy(isCheckingForUpdate = true, upToDateMessageVisible = false)
        viewModelScope.launch {
            updateChecker.checkNow()
            uiState = uiState.copy(
                isCheckingForUpdate = false,
                upToDateMessageVisible = updateChecker.updateAvailable.value == null,
            )
        }
    }

    fun webProfileSettingsUrl(): String? = tokenStore.instanceBaseUrl?.trimEnd('/')?.plus("/settings/profile")
        ?.let { url -> pl.larpnet.android.domain.links.LinkRouter.markOpenedByApp(url, runCatching { java.net.URI(url).host }.getOrNull()) }

    fun onLockedChange(value: Boolean) = persist(uiState.copy(locked = value))

    fun onDiscoverableChange(value: Boolean) = persist(uiState.copy(discoverable = value))

    fun onBotChange(value: Boolean) = persist(uiState.copy(bot = value))

    private fun persist(newState: SettingsUiState) {
        uiState = newState
        viewModelScope.launch {
            profileRepository.updateProfile(
                displayName = null,
                note = null,
                locked = newState.locked,
                discoverable = newState.discoverable,
                bot = newState.bot,
            ).onFailure { e -> uiState = uiState.copy(error = e.message) }
        }
    }

    fun logout() {
        authRepository.logout()
    }
}
