package pl.larpnet.android.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import pl.larpnet.android.R
import pl.larpnet.android.data.repository.ApprovalCheck
import pl.larpnet.android.di.rememberAppContainer
import pl.larpnet.android.ui.common.readableWidth
import pl.larpnet.android.ui.common.FormMaxWidth

@Composable
fun LoginScreen(onLoggedIn: () -> Unit, onRegister: () -> Unit) {
    val appContainer = rememberAppContainer()
    val context = LocalContext.current
    val viewModel: LoginViewModel = viewModel(
        factory = viewModelFactory {
            initializer { LoginViewModel(appContainer.authRepository, appContainer.tokenStore, appContainer::authApi) }
        },
    )

    LaunchedEffect(Unit) {
        appContainer.oauthCallbackEvents.collect { uri -> viewModel.handleCallback(uri) }
    }

    // No automatic jump into the browser any more: this screen now also offers in-app
    // registration, which an immediate Custom Tab would hide from people without an account.

    LaunchedEffect(viewModel.uiState) {
        if (viewModel.uiState is LoginUiState.LoggedIn) onLoggedIn()
    }

    // An in-app registration that waits for approval: the app logs in by itself once an admin
    // approved it (no browser), checked on every return to this screen and by "Check now".
    val registration = appContainer.registrationRepository
    val scope = rememberCoroutineScope()
    var waitsForApproval by remember { mutableStateOf(registration.hasPendingApproval) }
    var checkingApproval by remember { mutableStateOf(false) }
    var notApprovedYet by remember { mutableStateOf(false) }
    fun checkApproval(manual: Boolean) {
        waitsForApproval = registration.hasPendingApproval
        if (!waitsForApproval || checkingApproval) return
        checkingApproval = true
        scope.launch {
            val result = registration.checkApproval()
            checkingApproval = false
            waitsForApproval = registration.hasPendingApproval
            notApprovedYet = manual && result == ApprovalCheck.Waiting
            if (result == ApprovalCheck.LoggedIn) onLoggedIn()
        }
    }

    // See LoginViewModel.onScreenResumed doc: recovers from the user backing out of the
    // Custom Tab, which otherwise leaves the screen stuck on "Opening browser...".
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onScreenResumed()
                checkApproval(manual = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .readableWidth(FormMaxWidth)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.login_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(bottom = 24.dp),
        )

        if (waitsForApproval) {
            Text(
                text = stringResource(R.string.login_waits_for_approval),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (notApprovedYet) {
                Text(
                    text = stringResource(R.string.register_not_approved_yet),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Button(
                onClick = { checkApproval(manual = true) },
                enabled = !checkingApproval,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 24.dp),
            ) {
                if (checkingApproval) CircularProgressIndicator() else Text(stringResource(R.string.register_check_approval))
            }
        }

        val state = viewModel.uiState
        if (state is LoginUiState.Error) {
            Text(
                text = state.message,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Button(
            onClick = { viewModel.startLogin(context) },
            enabled = state !is LoginUiState.AwaitingBrowser && state !is LoginUiState.ExchangingToken,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
        ) {
            Text(stringResource(R.string.login_button))
        }
        val ssoHint = when {
            "google" in viewModel.ssoProviders && "apple" in viewModel.ssoProviders -> R.string.login_sso_hint
            "google" in viewModel.ssoProviders -> R.string.login_sso_hint_google
            "apple" in viewModel.ssoProviders -> R.string.login_sso_hint_apple
            else -> null
        }
        if (ssoHint != null) {
            Text(
                text = stringResource(ssoHint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
        }

        Text(
            text = stringResource(R.string.login_or),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 32.dp),
        )
        OutlinedButton(
            onClick = onRegister,
            enabled = state !is LoginUiState.AwaitingBrowser && state !is LoginUiState.ExchangingToken,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        ) {
            Text(stringResource(R.string.register_open))
        }

        if (state is LoginUiState.AwaitingBrowser || state is LoginUiState.ExchangingToken) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp),
            ) {
                CircularProgressIndicator()
                Text(
                    text = stringResource(R.string.login_opening_browser),
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}
