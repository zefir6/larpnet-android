package pl.larpnet.android.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** POST /api/v1/larpnet/registration/challenge -- single use, valid 10 minutes. */
@Serializable
data class RegistrationChallenge(
    val challenge: String,
    @SerialName("expires_in") val expiresIn: Int = 600,
)

/**
 * POST /api/v1/accounts. Current servers create the account at once: [status] is `confirmed`
 * (with [accessToken] for this app) or `approval_pending`. Older servers answered with only
 * [id] and sent a code by email, to be entered through /confirm.
 */
@Serializable
data class RegistrationStarted(
    val status: String = "",
    val id: String = "",
    val email: String = "",
    @SerialName("approval_required") val approvalRequired: Boolean = false,
    @SerialName("access_token") val accessToken: String? = null,
    /** `approval_pending`: trade it at /registration/claim for the token once approved. */
    val claim: String? = null,
)

/**
 * POST /api/v1/larpnet/registration/confirm (and /resend, which only fills [status] = "sent").
 * `confirmed` carries an access token for this app when no admin approval is needed.
 */
@Serializable
data class RegistrationConfirmation(
    val status: String,
    @SerialName("access_token") val accessToken: String? = null,
)

/** The server's error body for every registration call. */
@Serializable
data class RegistrationError(
    val error: String = "",
    @SerialName("error_description") val description: String = "",
    val remaining: Int? = null,
)
