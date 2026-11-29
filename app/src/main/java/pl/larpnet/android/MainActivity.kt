package pl.larpnet.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.MutableStateFlow
import pl.larpnet.android.push.PushNotifications
import pl.larpnet.android.ui.nav.LarpnetNavGraph
import pl.larpnet.android.ui.theme.LarpnetTheme

class MainActivity : ComponentActivity() {
    /** Room id from a tapped chat notification, consumed (reset to null) by the nav graph once
     * it has navigated there. singleTop: a tap while the app is open arrives via [onNewIntent]. */
    private val pendingChatRoomId = MutableStateFlow<String?>(null)

    /** Post/comment from a tapped like/comment/mention notification, consumed the same way. */
    private val pendingStatusId = MutableStateFlow<String?>(null)

    /** A link the app was opened with: an https://larpnet.pl App Link, or a `web+mastodon://` /
     * `web+ap://` one (see the intent filters in AndroidManifest.xml). */
    private val pendingLink = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val appContainer = (application as App).appContainer
        val startDestination = if (appContainer.tokenStore.isLoggedIn) "home" else "login"
        if (savedInstanceState == null) {
            handleIntent(intent)
        }

        setContent {
            LarpnetTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    // Acting as a group or page (or back as the person) starts every screen over.
                    val actingAs by appContainer.linkedAccountsRepository.actingAs.collectAsState()
                    key(actingAs?.uid) {
                        LarpnetNavGraph(
                            // Decided again on every switch: the app may have started logged out.
                            startDestination = if (appContainer.tokenStore.isLoggedIn) "home" else startDestination,
                            pendingChatRoomId = pendingChatRoomId,
                            pendingStatusId = pendingStatusId,
                            pendingLink = pendingLink,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(PushNotifications.EXTRA_CHAT_ROOM_ID)?.let { pendingChatRoomId.value = it }
        intent?.getStringExtra(PushNotifications.EXTRA_STATUS_ID)?.takeIf { it.isNotEmpty() }?.let { pendingStatusId.value = it }
        if (intent?.action == Intent.ACTION_VIEW) intent.dataString?.let { pendingLink.value = it }
    }
}
