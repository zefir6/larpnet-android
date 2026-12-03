package pl.larpnet.android.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import pl.larpnet.android.data.model.Account
import pl.larpnet.android.data.repository.ProfileRepository

enum class ContactsTab { FOLLOWERS, FOLLOWING }

data class ContactsList(
    val accounts: List<Account> = emptyList(),
    val next: String? = null,
    val isLoading: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
)

data class ProfileContactsUiState(
    val tab: ContactsTab,
    val lists: Map<ContactsTab, ContactsList> = ContactsTab.entries.associateWith { ContactsList() },
) {
    val current: ContactsList get() = lists.getValue(tab)
}

/** A profile's followers and following (web: the profile's "Kontakty" tab). */
class ProfileContactsViewModel(
    private val accountId: String,
    initialTab: ContactsTab,
    private val profileRepository: ProfileRepository,
) : ViewModel() {

    var uiState by mutableStateOf(ProfileContactsUiState(tab = initialTab))
        private set

    init {
        load(initialTab, reset = true)
    }

    fun select(tab: ContactsTab) {
        uiState = uiState.copy(tab = tab)
        if (!uiState.current.loaded) load(tab, reset = true)
    }

    fun refresh() = load(uiState.tab, reset = true)

    fun loadMore() {
        val list = uiState.current
        if (list.isLoading || list.next == null) return
        load(uiState.tab, reset = false)
    }

    private fun load(tab: ContactsTab, reset: Boolean) {
        val list = uiState.lists.getValue(tab)
        val cursor = if (reset) null else list.next
        update(tab) { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            val result = when (tab) {
                ContactsTab.FOLLOWERS -> profileRepository.followersOf(accountId, cursor)
                ContactsTab.FOLLOWING -> profileRepository.following(accountId, cursor)
            }
            result.fold(
                onSuccess = { page ->
                    update(tab) {
                        val accounts = if (reset) page.items else it.accounts + page.items
                        it.copy(
                            accounts = accounts.distinctBy { account -> account.id },
                            next = page.nextMaxId?.takeIf { page.items.isNotEmpty() },
                            isLoading = false,
                            loaded = true,
                        )
                    }
                },
                onFailure = { e -> update(tab) { it.copy(isLoading = false, loaded = true, error = e.message) } },
            )
        }
    }

    private fun update(tab: ContactsTab, change: (ContactsList) -> ContactsList) {
        uiState = uiState.copy(lists = uiState.lists + (tab to change(uiState.lists.getValue(tab))))
    }
}
