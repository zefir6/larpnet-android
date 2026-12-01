package pl.larpnet.android.ui.register

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import pl.larpnet.android.BuildConfig
import pl.larpnet.android.data.auth.TokenStore
import pl.larpnet.android.data.repository.ApprovalCheck
import pl.larpnet.android.data.repository.ConfirmResult
import pl.larpnet.android.data.repository.ProfileRepository
import pl.larpnet.android.data.repository.RegisterResult
import pl.larpnet.android.data.repository.RegistrationForm
import pl.larpnet.android.data.repository.RegistrationRepository

sealed interface RegisterStep {
    data object Form : RegisterStep
    data class Code(val id: String, val email: String, val approvalRequired: Boolean) : RegisterStep
    data object ApprovalPending : RegisterStep
    /** Active, but log in the normal way (link clicked, or no token for this app). */
    data object LogIn : RegisterStep
    /** Logged in: one more screen for the display name, which the form no longer asks for (the
     * server starts it out as the username). */
    data object DisplayName : RegisterStep
    data object LoggedIn : RegisterStep
}

/** A message to show: the server's own text when it sent one, otherwise a generic one. */
data class RegisterMessage(
    val serverText: String?,
    val useWebsite: Boolean = false,
    val info: Boolean = false,
    /** "Not approved yet" after "Check now". */
    val waiting: Boolean = false,
)

class RegisterViewModel(
    private val repository: RegistrationRepository,
    private val tokenStore: TokenStore,
    private val profileRepository: ProfileRepository,
) : ViewModel() {

    /** Same instance choice as LoginViewModel: the stored one (Settings can change it), else larpnet.pl. */
    val instanceUrl: String
        get() = tokenStore.instanceBaseUrl?.trim()?.takeIf { it.isNotBlank() } ?: BuildConfig.DEFAULT_INSTANCE

    var step by mutableStateOf<RegisterStep>(RegisterStep.Form)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<RegisterMessage?>(null)
        private set

    /** Asked on the [RegisterStep.DisplayName] step, after the account exists. */
    var displayName by mutableStateOf("")
    var username by mutableStateOf("")
    var email by mutableStateOf("")
    var password by mutableStateOf("")
    var passwordRepeat by mutableStateOf("")
    var reason by mutableStateOf("")
    var agreed by mutableStateOf(false)
    var code by mutableStateOf("")

    val passwordsMatch: Boolean get() = passwordRepeat.isEmpty() || password == passwordRepeat

    val canSubmit: Boolean
        get() = !busy && username.isNotBlank() && email.contains('@') &&
            password.length >= 8 && password == passwordRepeat && agreed

    val canConfirm: Boolean get() = !busy && code.count(Char::isDigit) == 6

    fun submit() {
        if (!canSubmit) return
        busy = true
        message = null
        viewModelScope.launch {
            val form = RegistrationForm(username, email, password, reason, agreed)
            when (val result = repository.register(instanceUrl, form)) {
                RegisterResult.LoggedIn -> step = RegisterStep.DisplayName
                RegisterResult.ApprovalPending -> step = RegisterStep.ApprovalPending
                RegisterResult.LogIn -> step = RegisterStep.LogIn
                is RegisterResult.Started -> {
                    password = ""
                    passwordRepeat = ""
                    step = RegisterStep.Code(result.id, result.email, result.approvalRequired)
                }
                is RegisterResult.Failed -> message = RegisterMessage(result.message, result.useWebsite)
            }
            busy = false
        }
    }

    fun confirm() {
        val current = step as? RegisterStep.Code ?: return
        if (!canConfirm) return
        busy = true
        message = null
        viewModelScope.launch {
            when (val result = repository.confirm(instanceUrl, current.id, code)) {
                ConfirmResult.LoggedIn -> step = RegisterStep.DisplayName
                ConfirmResult.ApprovalPending -> step = RegisterStep.ApprovalPending
                ConfirmResult.ConfirmedLogIn -> step = RegisterStep.LogIn
                is ConfirmResult.Failed -> {
                    message = RegisterMessage(result.message)
                    code = ""
                    if (result.expired) step = RegisterStep.Form
                }
            }
            busy = false
        }
    }

    fun resend() {
        val current = step as? RegisterStep.Code ?: return
        busy = true
        message = null
        viewModelScope.launch {
            val error = repository.resend(instanceUrl, current.id)
            message = if (error == null) RegisterMessage(null, info = true) else RegisterMessage(error.ifBlank { null })
            busy = false
        }
    }

    val canSaveDisplayName: Boolean get() = !busy && displayName.isNotBlank()

    /** Saves the display name, then finishes. A failure isn't worth blocking on: the name can be
     * changed in the profile any time. */
    fun saveDisplayName() {
        if (!canSaveDisplayName) return
        busy = true
        viewModelScope.launch {
            profileRepository.updateProfile(displayName = displayName.trim(), note = null)
            busy = false
            step = RegisterStep.LoggedIn
        }
    }

    fun skipDisplayName() {
        step = RegisterStep.LoggedIn
    }

    /** The waiting-for-approval step can log in by itself (the server gave us a claim). */
    val canCheckApproval: Boolean get() = repository.hasPendingApproval

    /** "Check now" on the waiting-for-approval step. */
    fun checkApproval() {
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            when (repository.checkApproval()) {
                ApprovalCheck.LoggedIn -> step = RegisterStep.DisplayName
                ApprovalCheck.Waiting -> message = RegisterMessage(null, waiting = true)
                ApprovalCheck.None -> step = RegisterStep.LogIn
                ApprovalCheck.Failed -> message = RegisterMessage(null)
            }
            busy = false
        }
    }

    /** "I clicked the link in the email": confirmed -- log in the normal way, or wait for approval. */
    fun linkUsed() {
        val current = step as? RegisterStep.Code ?: return
        step = if (current.approvalRequired) RegisterStep.ApprovalPending else RegisterStep.LogIn
    }
}
