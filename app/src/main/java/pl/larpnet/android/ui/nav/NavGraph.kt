package pl.larpnet.android.ui.nav

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import pl.larpnet.android.BuildConfig
import pl.larpnet.android.R
import pl.larpnet.android.network.InstanceUrl
import pl.larpnet.android.data.model.Status
import pl.larpnet.android.data.repository.ResolvedLink
import pl.larpnet.android.domain.links.LinkRouter
import pl.larpnet.android.domain.links.LinkTarget
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.push.PushControl
import pl.larpnet.android.ui.albums.AlbumDetailScreen
import pl.larpnet.android.ui.albums.AlbumsScreen
import pl.larpnet.android.ui.chat.ChatRoomInfoScreen
import pl.larpnet.android.ui.chat.ChatScreen
import pl.larpnet.android.ui.chat.NewGroupChatScreen
import pl.larpnet.android.ui.chat.ChatThreadScreen
import pl.larpnet.android.ui.chat.ChatThreadTarget
import pl.larpnet.android.ui.common.UpdateBanner
import pl.larpnet.android.ui.common.isWideLayout
import pl.larpnet.android.ui.groups.ActingAsBanner
import pl.larpnet.android.ui.groups.CreateLinkedAccountScreen
import pl.larpnet.android.ui.groups.LinkedAccountsScreen
import pl.larpnet.android.ui.compose.ComposeScreen
import pl.larpnet.android.ui.compose.ReplySheet
import pl.larpnet.android.ui.directory.DirectoryScreen
import pl.larpnet.android.ui.following.FollowedThreadsScreen
import pl.larpnet.android.ui.profile.ContactsTab
import pl.larpnet.android.ui.profile.ProfileContactsScreen
import pl.larpnet.android.ui.login.LoginScreen
import pl.larpnet.android.ui.register.RegisterScreen
import pl.larpnet.android.ui.media.MediaGridScreen
import pl.larpnet.android.ui.messages.ConversationThreadScreen
import pl.larpnet.android.ui.messages.ConversationsScreen
import pl.larpnet.android.ui.moderation.BlockedAccountsScreen
import pl.larpnet.android.ui.moderation.LocalPostListKind
import pl.larpnet.android.ui.moderation.LocalPostListScreen
import pl.larpnet.android.ui.notifications.NotificationsScreen
import pl.larpnet.android.ui.profile.EditProfileScreen
import pl.larpnet.android.ui.profile.ProfileScreen
import pl.larpnet.android.ui.search.SearchScreen
import pl.larpnet.android.ui.settings.SettingsScreen
import pl.larpnet.android.ui.thread.ThreadScreen
import pl.larpnet.android.ui.timeline.TimelineKind
import pl.larpnet.android.ui.timeline.TimelineScreen

internal object Routes {
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val HOME = "home"
    const val LOCAL = "local"
    const val DIRECTORY = "directory"
    const val NOTIFICATIONS = "notifications"
    const val PROFILE = "profile"
    const val THREAD = "thread/{statusId}"
    const val OTHER_PROFILE = "profile/{accountId}"
    const val PROFILE_CONTACTS = "profile/{accountId}/contacts?tab={tab}"
    const val EDIT_PROFILE = "edit_profile"
    const val SETTINGS = "settings"
    const val LINKED_ACCOUNTS = "linked_accounts"
    const val CREATE_LINKED_ACCOUNT = "linked_accounts/new/{kind}"
    const val COMPOSE = "compose?replyToId={replyToId}&text={text}"
    const val SEARCH = "search"
    const val MESSAGES = "messages"
    const val NEW_MESSAGE = "messages/new"
    const val MESSAGE_THREAD = "messages/thread/{accountId}?conversationId={conversationId}"
    // Native Matrix chat -- a second, separate messaging system from classic Friendica DMs
    // above (see `MatrixRepository`'s doc comment), so it gets its own routes rather than
    // folding into MESSAGES.
    const val CHAT = "chat"
    const val NEW_CHAT = "chat/new"
    const val NEW_GROUP_CHAT = "chat/new_group"
    const val CHAT_THREAD = "chat/thread?roomId={roomId}&roomName={roomName}&nickname={nickname}"
    const val CHAT_ROOM_INFO = "chat/thread/{roomId}/info"
    const val ADD_CHAT_MEMBER = "chat/thread/{roomId}/add_member"
    const val TAG = "tag/{hashtag}"
    const val BLOCKED_ACCOUNTS = "blocked_accounts"
    const val HIDDEN_POSTS = "hidden_posts"
    const val BLOCKED_POSTS = "blocked_posts"
    const val FOLLOWED_THREADS = "followed_threads"
    const val ALBUMS = "albums"
    const val ALBUM_DETAIL = "albums/{album}"
    const val MEDIA = "media"
    const val MORE = "more"
}

/** Every route that should keep the persistent bottom bar visible and behave like a top-level
 * tab -- every [AppDestination] (wherever the user has it assigned: bottom bar, top-bar
 * dropdown, or More) plus the fixed More tab itself. */
private val topLevelRoutes = AppDestination.entries.map { it.route }.toSet() + Routes.MORE

/** Tab-style navigation (save/restore state, single top) used for every top-level destination
 * except [AppDestination.PROFILE] -- see [NavigationLayoutStore]'s doc comment on why Profile is
 * excluded. */
private fun NavHostController.navigateToTopLevel(route: String) {
    // Home is the root of the back stack once logged in, so going there is a plain pop. It
    // mustn't go through navigate(restoreState = true): a non-inclusive popUpTo(Home) with
    // saveState files the popped entries under Home's own id too, so "restoring" Home brought
    // back whatever was on top of it -- tapping Home on Profile (pushed without popUpTo, see
    // navigateToDestination) just re-opened Profile.
    if (route == Routes.HOME) {
        if (currentDestination?.route == Routes.HOME) return
        if (popBackStack(Routes.HOME, inclusive = false, saveState = true)) return
    }
    navigate(route) {
        popUpTo(topLevelRoot()) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Home rather than graph.findStartDestination(): after a fresh login the graph's start is
 * Login, which was popped, so popUpTo(start) matched nothing and every tab tap stacked another
 * entry. */
private fun NavHostController.topLevelRoot(): Int =
    runCatching { getBackStackEntry(Routes.HOME).destination.id }.getOrNull()
        ?: graph.findStartDestination().id

private fun NavHostController.navigateToDestination(destination: AppDestination) {
    if (destination == AppDestination.PROFILE) {
        // Still no restoreState (Profile reloads on every visit), but it pops back to Home like
        // a tab: pushed on top of another tab, Profile was saved into *that* tab's state, so
        // going back to e.g. Larpnet later re-opened Profile instead.
        navigate(destination.route) {
            popUpTo(topLevelRoot()) { saveState = true }
            launchSingleTop = true
        }
    } else {
        navigateToTopLevel(destination.route)
    }
}

private fun threadRoute(statusId: String) = "thread/$statusId"
private fun profileRoute(accountId: String) = "profile/$accountId"
private fun composeRoute(replyToId: String? = null) = if (replyToId != null) "compose?replyToId=$replyToId" else "compose"
private fun composeWithTextRoute(text: String) = "compose?text=${Uri.encode(text)}"
private fun composeReplyWithTextRoute(replyToId: String, text: String) =
    if (text.isBlank()) composeRoute(replyToId) else "compose?replyToId=$replyToId&text=${Uri.encode(text)}"
private fun messageThreadRoute(accountId: String, conversationId: String? = null) =
    if (conversationId != null) "messages/thread/$accountId?conversationId=$conversationId" else "messages/thread/$accountId"
private fun chatThreadRoomRoute(id: String, name: String) =
    "chat/thread?roomId=${URLEncoder.encode(id, "UTF-8")}&roomName=${URLEncoder.encode(name, "UTF-8")}"
private fun chatThreadNicknameRoute(nickname: String) =
    "chat/thread?nickname=${URLEncoder.encode(nickname, "UTF-8")}"
private fun chatRoomInfoRoute(roomId: String) = "chat/thread/${URLEncoder.encode(roomId, "UTF-8")}/info"
private fun addChatMemberRoute(roomId: String) = "chat/thread/${URLEncoder.encode(roomId, "UTF-8")}/add_member"
private fun tagRoute(hashtag: String) = "tag/${URLEncoder.encode(hashtag, "UTF-8")}"
private fun albumDetailRoute(album: String) = "albums/${URLEncoder.encode(album, "UTF-8")}"

/** [startDestination] is [Routes.LOGIN] or [Routes.HOME] depending on whether MainActivity found a
 * stored token. [pendingChatRoomId] is a room to open from a tapped chat notification,
 * [pendingStatusId] a post/comment from a tapped like/comment/mention one, [pendingLink] a
 * link the app was opened with (App Link, `web+mastodon://`, `web+ap://`). */
@Composable
fun LarpnetNavGraph(
    startDestination: String,
    pendingChatRoomId: MutableStateFlow<String?> = MutableStateFlow(null),
    pendingStatusId: MutableStateFlow<String?> = MutableStateFlow(null),
    pendingLink: MutableStateFlow<String?> = MutableStateFlow(null),
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // A revoked/invalid token surfaces as 401/403 from any call; AuthInterceptor can't
    // navigate itself (it runs on an OkHttp thread), so it emits an event this collects to
    // clear the stored token and bounce back to login instead of leaving screens stuck
    // showing stale data or silent failures.
    val appContainer = rememberAppContainer()
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Result doesn't change what we do -- push starts either way, see PushControl. */ }

    fun startPushIfEnabled() {
        if (!appContainer.tokenStore.isLoggedIn || !appContainer.tokenStore.pushEnabled) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Battery-exemption nagging is specific to NtfyListenerService's persistent socket --
        // FCM (Play Store build, BuildConfig.FCM_PUSH_ENABLED) is OS-scheduled delivery, no
        // always-on connection to protect from the battery manager.
        if (!BuildConfig.FCM_PUSH_ENABLED) {
            // Re-check on every cold start, not just when the user flips the Settings switch:
            // this covers installs where push was already enabled before battery-exemption
            // requesting existed, and OEMs (MIUI in particular) that silently revoke the
            // exemption behind the user's back. No-ops instantly if already exempted, so it's
            // not naggy for anyone it already worked for. See SettingsScreen.setPushEnabled.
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
    }

    // Resumes the push listener across process restarts while already logged in -- the actual
    // fresh-login case is handled by the LOGIN composable's onLoggedIn below, since this effect
    // only runs once for this NavGraph instance's lifetime and won't re-fire after that navigate.
    LaunchedEffect(Unit) { startPushIfEnabled() }

    // Start chat in the background as soon as we're logged in -- not only when the Chat screen
    // first opens -- so the Chat badge (MatrixRepository.unreadCount, recounted on every sync)
    // is right from launch. ensureEncryption() too: in standard mode it silently sets up key
    // backup, so room keys this device receives before the user ever opens Chat are backed up
    // for their other devices (web, a new phone). Any prompt it returns is ignored here; the
    // Chat screen asks again and shows it. Called at launch and from LOGIN's onLoggedIn, same
    // split as startPushIfEnabled().
    val chatScope = rememberCoroutineScope()
    fun startChatInBackground() {
        if (!appContainer.tokenStore.isLoggedIn) return
        chatScope.launch {
            runCatching {
                appContainer.matrixRepository.ensureClient()
                appContainer.matrixRepository.ensureEncryption()
            }
        }
    }
    LaunchedEffect(Unit) { startChatInBackground() }

    // A tapped chat notification: open that room (its name fills in once the thread loads).
    val chatRoomToOpen by pendingChatRoomId.collectAsState()
    LaunchedEffect(chatRoomToOpen) {
        val roomId = chatRoomToOpen ?: return@LaunchedEffect
        if (appContainer.tokenStore.isLoggedIn) {
            navController.navigate(chatThreadRoomRoute(roomId, "")) { launchSingleTop = true }
        }
        pendingChatRoomId.value = null
    }

    // A tapped like/comment/mention notification: its thread, focused on that post/comment
    // (same as opening it from the Notifications screen).
    val statusToOpen by pendingStatusId.collectAsState()
    LaunchedEffect(statusToOpen) {
        val statusId = statusToOpen ?: return@LaunchedEffect
        if (appContainer.tokenStore.isLoggedIn) {
            navController.navigate(threadRoute(statusId)) { launchSingleTop = true }
        }
        pendingStatusId.value = null
    }

    // Both distribution flavors notice their own updates -- GitHub Releases polling or the Play
    // Core In-App Update API, see di/UpdateCheckerFactory.kt for which. Throttled internally to
    // at most once/24h; the banner below reflects whatever it finds, and Settings' manual
    // "Check for updates" shares the same state.
    if (BuildConfig.UPDATE_CHECK_ENABLED) {
        LaunchedEffect(Unit) { appContainer.updateChecker.checkIfDue() }
    }
    val availableUpdate by appContainer.updateChecker.updateAvailable.collectAsState()
    val actingAs by appContainer.linkedAccountsRepository.actingAs.collectAsState()

    // A group's or page's token stopped working: AuthInterceptor already went back to the person.
    LaunchedEffect(Unit) {
        appContainer.authInterceptor.actingEndedEvents.collect {
            appContainer.linkedAccountsRepository.refreshActing()
            Toast.makeText(context, R.string.linked_ended, Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(Unit) {
        appContainer.authInterceptor.forceLogoutEvents.collect {
            PushControl.stop(context, appContainer)
            appContainer.tokenStore.clear()
            if (currentRoute != Routes.LOGIN) {
                navController.navigate(Routes.LOGIN) {
                    popUpTo(0) { inclusive = true }
                }
            }
        }
    }

    val onOpenThread: (Status) -> Unit = { navController.navigate(threadRoute(it.id)) }
    val onOpenThreadById: (String) -> Unit = { navController.navigate(threadRoute(it)) }
    val onOpenProfile: (String) -> Unit = { navController.navigate(profileRoute(it)) }
    // Chat only knows a person's Friendica nickname (Matrix localpart), not their API account
    // id -- resolve it first, then open the regular profile screen.
    val onOpenProfileByNickname: (String) -> Unit = { nickname ->
        chatScope.launch {
            val host = appContainer.tokenStore.instanceBaseUrl
                ?.let { runCatching { java.net.URI(InstanceUrl.normalize(it)).host }.getOrNull() }
            appContainer.profileRepository.lookup(nickname, host)
                .onSuccess { navController.navigate(profileRoute(it.id)) }
                .onFailure { Toast.makeText(context, R.string.profile_open_failed, Toast.LENGTH_SHORT).show() }
        }
    }
    // Reply opens the small ReplySheet; its "full editor" button moves the draft into the
    // full ComposeScreen. The draft survives closing the sheet, for the same post.
    var replyTarget by remember { mutableStateOf<Status?>(null) }
    var replyDraftFor by remember { mutableStateOf<String?>(null) }
    var replyDraft by remember { mutableStateOf("") }
    val onReply: (Status) -> Unit = { status ->
        if (replyDraftFor != status.id) {
            replyDraftFor = status.id
            replyDraft = ""
        }
        replyTarget = status
    }
    replyTarget?.let { target ->
        ReplySheet(
            replyTo = target,
            initialText = replyDraft,
            statusRepository = appContainer.statusRepository,
            onDraftChange = { replyDraft = it },
            onDismiss = { replyTarget = null },
            onExpand = { text ->
                replyTarget = null
                replyDraft = ""
                replyDraftFor = null
                navController.navigate(composeReplyWithTextRoute(target.id, text))
            },
            onPosted = {
                replyTarget = null
                replyDraft = ""
                replyDraftFor = null
                Toast.makeText(context, R.string.reply_sheet_sent, Toast.LENGTH_SHORT).show()
            },
        )
    }

    // Links: tapped in a post (LocalUriHandler below) or the app was opened with one. Fediverse
    // posts and profiles open natively, resolved through our server; the rest go to the browser.
    fun openInBrowser(link: String) {
        val instanceHost = appContainer.tokenStore.instanceBaseUrl
            ?.let { runCatching { java.net.URI(InstanceUrl.normalize(it)).host }.getOrNull() }
        val url = LinkRouter.markOpenedByApp(link, instanceHost)
        try {
            CustomTabsIntent.Builder().build().launchUrl(context, url.toUri())
        } catch (_: ActivityNotFoundException) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
        }
    }
    fun openLink(url: String, fromOutside: Boolean) {
        val instanceHost = appContainer.tokenStore.instanceBaseUrl
            ?.let { runCatching { java.net.URI(InstanceUrl.normalize(it)).host }.getOrNull() }
        when (val target = LinkRouter.classify(url, instanceHost)) {
            is LinkTarget.Hashtag -> navController.navigate(tagRoute(target.tag))
            is LinkTarget.Share -> navController.navigate(composeWithTextRoute(target.text))
            is LinkTarget.LocalProfile -> chatScope.launch {
                appContainer.profileRepository.lookup(target.nickname, instanceHost)
                    .onSuccess { navController.navigate(profileRoute(it.id)) }
                    .onFailure {
                        // From outside, the browser would hand the App Link straight back.
                        if (fromOutside) {
                            Toast.makeText(context, R.string.profile_open_failed, Toast.LENGTH_SHORT).show()
                        } else {
                            openInBrowser(url)
                        }
                    }
            }
            is LinkTarget.Resolve -> chatScope.launch {
                Toast.makeText(context, R.string.link_opening, Toast.LENGTH_SHORT).show()
                val resolved = appContainer.linkRepository.resolve(target.query).getOrNull()
                when (resolved) {
                    is ResolvedLink.Post -> navController.navigate(threadRoute(resolved.statusId))
                    is ResolvedLink.Profile -> navController.navigate(profileRoute(resolved.accountId))
                    else -> if (target.query.startsWith("http")) {
                        openInBrowser(target.query)
                    } else {
                        Toast.makeText(context, R.string.link_open_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            // Opened from outside with a page of ours the app has no screen for: the app is
            // open now, which is the most it can do -- sending it back to the browser would
            // bounce straight back here through the App Link.
            is LinkTarget.InstancePage -> if (!fromOutside) openInBrowser(target.url)
            is LinkTarget.External -> openInBrowser(target.url)
        }
    }
    val linkHandler = remember {
        object : UriHandler {
            override fun openUri(uri: String) = openLink(uri, fromOutside = false)
        }
    }
    val linkToOpen by pendingLink.collectAsState()
    LaunchedEffect(linkToOpen) {
        val link = linkToOpen ?: return@LaunchedEffect
        if (appContainer.tokenStore.isLoggedIn) openLink(link, fromOutside = true)
        pendingLink.value = null
    }
    val onSearch: () -> Unit = { navController.navigate(Routes.SEARCH) }
    val onOpenHashtag: (String) -> Unit = { navController.navigate(tagRoute(it)) }

    val chatUnreadCount by appContainer.matrixRepository.unreadCount.collectAsState()
    val bottomBarOrder by appContainer.navigationLayoutStore.bottomBar.collectAsState()
    val topBar by appContainer.navigationLayoutStore.topBar.collectAsState()
    val moreDestinations by appContainer.navigationLayoutStore.more.collectAsState()
    val onOpenDestination: (AppDestination) -> Unit = { navController.navigateToDestination(it) }
    val onOpenNotifications: () -> Unit = { navController.navigateToDestination(AppDestination.NOTIFICATIONS) }

    // Tablet layout: a navigation rail on the left instead of the bottom bar, on every screen
    // once logged in, with the write button at its top.
    val wideLayout = isWideLayout()
    val showRail = wideLayout && currentRoute != null && currentRoute != Routes.LOGIN && currentRoute != Routes.REGISTER
    val showComposeButton = currentRoute == Routes.HOME || currentRoute == Routes.LOCAL
    val onCompose: () -> Unit = { navController.navigate(composeRoute()) }

    // No insets of its own: every screen's Scaffold/TopAppBar handles the status bar itself.
    // With the default insets this Scaffold padded the status bar AND each screen's TopAppBar
    // added it again, so the purple bar was ~40dp too tall with a blank band above it.
    // consumeWindowInsets() below still stops screens from re-adding the bottom bar's insets.
    CompositionLocalProvider(LocalUriHandler provides linkHandler) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (!wideLayout && currentRoute in topLevelRoutes) {
                NavigationBar {
                    bottomBarOrder.forEach { destination ->
                        NavigationBarItem(
                            selected = currentRoute == destination.route,
                            onClick = { onOpenDestination(destination) },
                            icon = { DestinationIcon(destination, chatUnreadCount) },
                            label = { NavBarLabel(stringResource(destination.labelRes)) },
                        )
                    }
                    // Fixed last item, not itself reassignable to another zone -- always the
                    // catch-all for whatever destinations aren't in the bottom bar or top bar.
                    NavigationBarItem(
                        selected = currentRoute == Routes.MORE,
                        onClick = { navController.navigateToTopLevel(Routes.MORE) },
                        icon = { Icon(Icons.Filled.MoreHoriz, contentDescription = null) },
                        label = { NavBarLabel(stringResource(R.string.nav_more)) },
                    )
                }
            }
        },
        floatingActionButton = {
            // On a tablet the write button sits at the top of the rail instead.
            if (showComposeButton && !showRail) {
                FloatingActionButton(onClick = onCompose) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.compose_title_new))
                }
            }
        },
    ) { padding ->
        Row(modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
        if (showRail) {
            NavigationRail(
                // Same tint as the phone's bottom bar.
                containerColor = NavigationBarDefaults.containerColor,
                header = {
                    if (showComposeButton) {
                        FloatingActionButton(onClick = onCompose) {
                            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.compose_title_new))
                        }
                    }
                },
            ) {
                // Same destinations, in the same order, as the phone's bottom bar, kept on every
                // screen (not only the top-level ones) so the content never jumps sideways.
                bottomBarOrder.forEach { destination ->
                    NavigationRailItem(
                        selected = currentRoute == destination.route,
                        onClick = { onOpenDestination(destination) },
                        icon = { DestinationIcon(destination, chatUnreadCount) },
                        label = { NavBarLabel(stringResource(destination.labelRes)) },
                    )
                }
                NavigationRailItem(
                    selected = currentRoute == Routes.MORE,
                    onClick = { navController.navigateToTopLevel(Routes.MORE) },
                    icon = { Icon(Icons.Filled.MoreHoriz, contentDescription = null) },
                    label = { NavBarLabel(stringResource(R.string.nav_more)) },
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                // The rail already keeps clear of a display cutout or navigation bar on its side.
                .then(if (showRail) Modifier.consumeWindowInsets(WindowInsets.systemBars.only(WindowInsetsSides.Start)) else Modifier),
        ) {
            actingAs?.let { acting ->
                ActingAsBanner(
                    account = acting,
                    onBack = { appContainer.linkedAccountsRepository.actAsMe() },
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.primary)
                        .statusBarsPadding(),
                )
            }
            availableUpdate?.let { update ->
                UpdateBanner(
                    modifier = if (actingAs == null) Modifier.statusBarsPadding() else Modifier,
                    update = update,
                    onDownload = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.downloadUrl)))
                        } catch (e: ActivityNotFoundException) {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}"),
                                ),
                            )
                        }
                    },
                    onDismiss = { appContainer.updateChecker.dismiss() },
                )
            }
            NavHost(
                navController = navController,
                startDestination = startDestination,
                // The banner already sits below the status bar, so the screen's top bar mustn't add it again.
                modifier = if (availableUpdate != null || actingAs != null) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier,
            ) {
            composable(Routes.LOGIN) {
                LoginScreen(
                    onLoggedIn = {
                        startPushIfEnabled()
                        startChatInBackground()
                        navController.navigate(Routes.HOME) {
                            popUpTo(Routes.LOGIN) { inclusive = true }
                        }
                    },
                    onRegister = { navController.navigate(Routes.REGISTER) },
                )
            }

            composable(Routes.REGISTER) {
                RegisterScreen(
                    onBack = { navController.popBackStack() },
                    onLoggedIn = {
                        startPushIfEnabled()
                        startChatInBackground()
                        navController.navigate(Routes.HOME) {
                            popUpTo(Routes.LOGIN) { inclusive = true }
                        }
                    },
                    onLogIn = { navController.popBackStack(Routes.LOGIN, inclusive = false) },
                )
            }

            composable(Routes.HOME) {
                TimelineScreen(
                    TimelineKind.Home, onOpenThread, onOpenProfile, onReply, onSearch, onOpenHashtag,
                    topBar = topBar, onOpenTopBarDestination = onOpenDestination, onOpenNotifications = onOpenNotifications,
                )
            }

            composable(Routes.LOCAL) {
                TimelineScreen(
                    TimelineKind.Local, onOpenThread, onOpenProfile, onReply, onSearch, onOpenHashtag,
                    topBar = topBar, onOpenTopBarDestination = onOpenDestination, onOpenNotifications = onOpenNotifications,
                )
            }

            composable(
                Routes.TAG,
                arguments = listOf(navArgument("hashtag") { type = NavType.StringType }),
            ) { entry ->
                val hashtag = URLDecoder.decode(entry.arguments?.getString("hashtag").orEmpty(), "UTF-8")
                TimelineScreen(TimelineKind.Tag(hashtag), onOpenThread, onOpenProfile, onReply, onSearch, onOpenHashtag)
            }

            composable(Routes.DIRECTORY) {
                DirectoryScreen(
                    onOpenProfile = onOpenProfile,
                    topBar = topBar, onOpenTopBarDestination = onOpenDestination, onOpenNotifications = onOpenNotifications,
                )
            }

            composable(Routes.NOTIFICATIONS) {
                NotificationsScreen(
                    onOpenStatus = { navController.navigate(threadRoute(it)) },
                    onOpenProfile = onOpenProfile,
                    onSearch = onSearch,
                    onOpenMessages = { navController.navigate(Routes.MESSAGES) },
                    onOpenChat = { navController.navigateToDestination(AppDestination.CHAT) },
                    topBar = topBar, onOpenTopBarDestination = onOpenDestination,
                )
            }

            composable(Routes.PROFILE) {
                ProfileScreen(
                    accountId = null,
                    onBack = { navController.popBackStack() },
                    onOpenThread = onOpenThread,
                    onOpenProfile = onOpenProfile,
                    onReply = onReply,
                    onEditProfile = { navController.navigate(Routes.EDIT_PROFILE) },
                    onSearch = onSearch,
                    onOpenHashtag = onOpenHashtag,
                    onOpenAlbums = { navController.navigateToDestination(AppDestination.ALBUMS) },
                    onOpenMedia = { navController.navigateToDestination(AppDestination.MEDIA) },
                    onOpenChat = { nickname -> navController.navigate(chatThreadNicknameRoute(nickname)) },
                    onOpenContacts = { id, tab -> navController.navigate("profile/$id/contacts?tab=${tab.name}") },
                )
            }

            composable(Routes.SEARCH) {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onOpenProfile = onOpenProfile,
                )
            }

            composable(
                Routes.THREAD,
                arguments = listOf(navArgument("statusId") { type = NavType.StringType }),
            ) { entry ->
                val statusId = entry.arguments?.getString("statusId").orEmpty()
                ThreadScreen(
                    statusId = statusId,
                    onBack = { navController.popBackStack() },
                    onOpenThread = onOpenThread,
                    onOpenProfile = onOpenProfile,
                    onReply = onReply,
                    onOpenHashtag = onOpenHashtag,
                )
            }

            composable(
                Routes.OTHER_PROFILE,
                arguments = listOf(navArgument("accountId") { type = NavType.StringType }),
            ) { entry ->
                val accountId = entry.arguments?.getString("accountId")
                ProfileScreen(
                    accountId = accountId,
                    onBack = { navController.popBackStack() },
                    onOpenThread = onOpenThread,
                    onOpenProfile = onOpenProfile,
                    onReply = onReply,
                    onEditProfile = { navController.navigate(Routes.EDIT_PROFILE) },
                    onSearch = onSearch,
                    onOpenHashtag = onOpenHashtag,
                    onOpenChat = { nickname -> navController.navigate(chatThreadNicknameRoute(nickname)) },
                    onOpenContacts = { id, tab -> navController.navigate("profile/$id/contacts?tab=${tab.name}") },
                )
            }

            composable(
                Routes.PROFILE_CONTACTS,
                arguments = listOf(
                    navArgument("accountId") { type = NavType.StringType },
                    navArgument("tab") { type = NavType.StringType; defaultValue = ContactsTab.FOLLOWERS.name },
                ),
            ) { entry ->
                ProfileContactsScreen(
                    accountId = entry.arguments?.getString("accountId").orEmpty(),
                    initialTab = ContactsTab.entries.firstOrNull { it.name == entry.arguments?.getString("tab") } ?: ContactsTab.FOLLOWERS,
                    onBack = { navController.popBackStack() },
                    onOpenProfile = onOpenProfile,
                )
            }

            composable(Routes.EDIT_PROFILE) {
                EditProfileScreen(
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() },
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = null,
                    onOpenProfile = { navController.navigate(Routes.PROFILE) },
                    onLoggedOut = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    onOpenBlockedAccounts = { navController.navigate(Routes.BLOCKED_ACCOUNTS) },
                    onOpenHiddenPosts = { navController.navigate(Routes.HIDDEN_POSTS) },
                    onOpenBlockedPosts = { navController.navigate(Routes.BLOCKED_POSTS) },
                    onOpenFollowedThreads = { navController.navigate(Routes.FOLLOWED_THREADS) },
                    onOpenLinkedAccounts = { navController.navigate(Routes.LINKED_ACCOUNTS) },
                    topBar = topBar, onOpenTopBarDestination = onOpenDestination, onOpenNotifications = onOpenNotifications,
                )
            }

            composable(Routes.LINKED_ACCOUNTS) {
                LinkedAccountsScreen(
                    onBack = { navController.popBackStack() },
                    onCreate = { isGroup -> navController.navigate("linked_accounts/new/${if (isGroup) "group" else "page"}") },
                )
            }

            composable(
                Routes.CREATE_LINKED_ACCOUNT,
                arguments = listOf(navArgument("kind") { type = NavType.StringType }),
            ) { entry ->
                CreateLinkedAccountScreen(
                    isGroup = entry.arguments?.getString("kind") != "page",
                    onBack = { navController.popBackStack() },
                    // Switching starts every screen over (MainActivity keys the graph on it).
                    onDone = {},
                )
            }

            composable(Routes.BLOCKED_ACCOUNTS) {
                BlockedAccountsScreen(onBack = { navController.popBackStack() })
            }

            composable(Routes.HIDDEN_POSTS) {
                LocalPostListScreen(LocalPostListKind.HIDDEN, onBack = { navController.popBackStack() }, onOpenThread = onOpenThreadById)
            }

            composable(Routes.BLOCKED_POSTS) {
                LocalPostListScreen(LocalPostListKind.BLOCKED, onBack = { navController.popBackStack() }, onOpenThread = onOpenThreadById)
            }

            composable(Routes.FOLLOWED_THREADS) {
                FollowedThreadsScreen(onBack = { navController.popBackStack() }, onOpenThread = onOpenThreadById)
            }

            composable(Routes.ALBUMS) {
                AlbumsScreen(
                    onOpenAlbum = { album -> navController.navigate(albumDetailRoute(album)) },
                    topBar = topBar, onOpenTopBarDestination = onOpenDestination, onOpenNotifications = onOpenNotifications,
                )
            }

            composable(
                Routes.ALBUM_DETAIL,
                arguments = listOf(navArgument("album") { type = NavType.StringType }),
            ) { entry ->
                val album = URLDecoder.decode(entry.arguments?.getString("album").orEmpty(), "UTF-8")
                AlbumDetailScreen(album = album, onBack = { navController.popBackStack() })
            }

            composable(Routes.MEDIA) {
                MediaGridScreen(
                    topBar = topBar, onOpenTopBarDestination = onOpenDestination, onOpenNotifications = onOpenNotifications,
                )
            }

            composable(Routes.MESSAGES) {
                ConversationsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenConversation = { conversation ->
                        val accountId = conversation.accounts.firstOrNull()?.id ?: return@ConversationsScreen
                        navController.navigate(messageThreadRoute(accountId, conversation.id))
                    },
                    onNewMessage = { navController.navigate(Routes.NEW_MESSAGE) },
                )
            }

            composable(Routes.NEW_MESSAGE) {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onOpenProfile = onOpenProfile,
                    onSelectAccount = { account ->
                        navController.navigate(messageThreadRoute(account.id)) {
                            popUpTo(Routes.MESSAGES)
                        }
                    },
                )
            }

            composable(
                Routes.MESSAGE_THREAD,
                arguments = listOf(
                    navArgument("accountId") { type = NavType.StringType },
                    navArgument("conversationId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                val accountId = entry.arguments?.getString("accountId").orEmpty()
                val conversationId = entry.arguments?.getString("conversationId")
                ConversationThreadScreen(
                    accountId = accountId,
                    conversationId = conversationId,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(Routes.MORE) {
                MoreScreen(
                    more = moreDestinations,
                    topBar = topBar,
                    onSelect = onOpenDestination,
                    onOpenNotifications = onOpenNotifications,
                )
            }

            composable(Routes.CHAT) {
                ChatScreen(
                    onOpenRoom = { room -> navController.navigate(chatThreadRoomRoute(room.id, room.name)) },
                    onNewChat = { navController.navigate(Routes.NEW_CHAT) },
                    topBar = topBar, onOpenTopBarDestination = onOpenDestination, onOpenNotifications = onOpenNotifications,
                )
            }

            composable(Routes.NEW_CHAT) {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onOpenProfile = onOpenProfile,
                    suggestFrequentContacts = true,
                    onNewGroup = { navController.navigate(Routes.NEW_GROUP_CHAT) },
                    onSelectAccount = { account ->
                        // Matrix identities only exist for local users (see
                        // `larpnet_matrix_localpart()`) -- `username`, not `acct`, is the
                        // Friendica nickname; a remote pick fails visibly via this screen's
                        // own error state rather than silently, same as any other
                        // not-actually-chattable target would.
                        navController.navigate(chatThreadNicknameRoute(account.username)) {
                            popUpTo(Routes.CHAT)
                        }
                    },
                )
            }

            composable(Routes.NEW_GROUP_CHAT) {
                NewGroupChatScreen(
                    onBack = { navController.popBackStack() },
                    onCreated = { roomId, name ->
                        navController.navigate(chatThreadRoomRoute(roomId, name)) { popUpTo(Routes.CHAT) }
                    },
                )
            }

            composable(
                Routes.CHAT_THREAD,
                arguments = listOf(
                    navArgument("roomId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("roomName") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("nickname") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entry ->
                val roomId = entry.arguments?.getString("roomId")?.let { URLDecoder.decode(it, "UTF-8") }
                val roomName = entry.arguments?.getString("roomName")?.let { URLDecoder.decode(it, "UTF-8") }
                val nickname = entry.arguments?.getString("nickname")?.let { URLDecoder.decode(it, "UTF-8") }
                val target = if (roomId != null && roomName != null) {
                    ChatThreadTarget.Room(roomId, roomName)
                } else {
                    ChatThreadTarget.Nickname(nickname.orEmpty())
                }
                ChatThreadScreen(
                    target = target,
                    onBack = { navController.popBackStack() },
                    onOpenInfo = { roomId -> navController.navigate(chatRoomInfoRoute(roomId)) },
                    onOpenProfile = onOpenProfileByNickname,
                )
            }

            composable(
                Routes.CHAT_ROOM_INFO,
                arguments = listOf(navArgument("roomId") { type = NavType.StringType }),
            ) { entry ->
                val roomId = entry.arguments?.getString("roomId").orEmpty()
                ChatRoomInfoScreen(
                    roomId = roomId,
                    onBack = { navController.popBackStack() },
                    onAddMember = { navController.navigate(addChatMemberRoute(roomId)) },
                    onLeft = { navController.popBackStack(Routes.CHAT, inclusive = false) },
                    onOpenProfile = onOpenProfileByNickname,
                )
            }

            composable(
                Routes.ADD_CHAT_MEMBER,
                arguments = listOf(navArgument("roomId") { type = NavType.StringType }),
            ) { entry ->
                val roomId = entry.arguments?.getString("roomId").orEmpty()
                val appContainer = rememberAppContainer()
                val scope = rememberCoroutineScope()
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onOpenProfile = onOpenProfile,
                    onSelectAccount = { account ->
                        scope.launch {
                            runCatching { appContainer.matrixRepository.inviteMember(roomId, account.username) }
                            navController.popBackStack()
                        }
                    },
                )
            }

            composable(
                Routes.COMPOSE,
                arguments = listOf(
                    navArgument("replyToId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("text") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                ComposeScreen(
                    replyToId = entry.arguments?.getString("replyToId"),
                    initialText = entry.arguments?.getString("text"),
                    onBack = { navController.popBackStack() },
                    onPosted = { navController.popBackStack() },
                )
            }
        }
        }
        }
    }
    }
}

/** A destination's icon in the bottom bar or rail; Chat shows how many conversations have unread
 * messages. */
@Composable
private fun DestinationIcon(destination: AppDestination, chatUnreadCount: Int) {
    if (destination == AppDestination.CHAT && chatUnreadCount > 0) {
        BadgedBox(badge = { Badge { Text(if (chatUnreadCount > 99) "99+" else chatUnreadCount.toString()) } }) {
            Icon(destination.icon, contentDescription = null)
        }
    } else {
        Icon(destination.icon, contentDescription = null)
    }
}

/**
 * Bottom-bar label kept to one line: with five items, "Notifications" (or "Powiadomienia")
 * wrapped to a second line at the default label size and pushed the bar out of line.
 */
@Composable
private fun NavBarLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
