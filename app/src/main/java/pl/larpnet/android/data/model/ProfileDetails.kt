package pl.larpnet.android.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The rest of a profile (`GET /api/v1/larpnet/accounts/{id}/profile`): the web profile's
 * "Profil" tab for the logged-in user. [fields]' values are HTML. [contactsVisible] is false when
 * the person hides their contacts -- the followers/following lists are then empty.
 */
@Serializable
data class ProfileDetails(
    @SerialName("contacts_visible") val contactsVisible: Boolean = true,
    val fields: List<ProfileDetailField> = emptyList(),
)

@Serializable
data class ProfileDetailField(
    val name: String,
    val value: String,
)
