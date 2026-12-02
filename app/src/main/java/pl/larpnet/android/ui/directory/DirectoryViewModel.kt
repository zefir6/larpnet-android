package pl.larpnet.android.ui.directory

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import pl.larpnet.android.data.model.Account
import pl.larpnet.android.data.model.Relationship
import pl.larpnet.android.data.repository.ProfileRepository

private const val PAGE_SIZE = 40

/** The Users tab's categories. Same set as the iOS app's People view (`ContactsViewModel.Filter.people`). */
enum class PeopleCategory {
    /** The local directory (everyone on Larpnet but you). */
    EVERYONE,
    FOLLOWING,
    FOLLOWERS,
    /** Followed by the people you follow, and not by you yet. */
    SUGGESTED,
    REQUESTS,
    NOT_FOLLOWING_BACK,
}

data class PeopleList(
    val accounts: List<Account> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    /** Directory: next offset; follow lists: next max_id; null = no more. */
    val next: String? = null,
    val loaded: Boolean = false,
    val error: String? = null,
)

data class DirectoryUiState(
    val category: PeopleCategory = PeopleCategory.EVERYONE,
    val lists: Map<PeopleCategory, PeopleList> = emptyMap(),
    val relationships: Map<String, Relationship> = emptyMap(),
    /** For [PeopleCategory.SUGGESTED]: who among the people you follow follows each one. */
    val suggestedVia: Map<String, List<String>> = emptyMap(),
    /** Pending follow requests; the Requests chip only shows when there are any. */
    val requestCount: Int = 0,
    val ownId: String? = null,
) {
    private val backing get() = if (category == PeopleCategory.NOT_FOLLOWING_BACK) PeopleCategory.FOLLOWERS else category
    val current: PeopleList get() = lists[backing] ?: PeopleList(isLoading = true)

    /** The selected category's people, never including you. */
    val accounts: List<Account>
        get() {
            val list = current.accounts.filter { it.id != ownId }
            return if (category == PeopleCategory.NOT_FOLLOWING_BACK) {
                list.filter { relationships[it.id]?.following != true }
            } else {
                list
            }
        }
}

/**
 * The Users tab: everyone on Larpnet, the people you follow and who follow you, friends of
 * friends, follow requests and who you don't follow back -- each category with its own list
 * and paging, loaded the first time it's opened.
 */
class DirectoryViewModel(private val profileRepository: ProfileRepository) : ViewModel() {

    var uiState by mutableStateOf(DirectoryUiState())
        private set

    init {
        viewModelScope.launch {
            val me = profileRepository.me().getOrNull()
            uiState = uiState.copy(ownId = me?.id)
            load(PeopleCategory.EVERYONE, refresh = true)
            profileRepository.followRequests().onSuccess { page ->
                uiState = uiState.copy(
                    requestCount = page.items.size,
                    lists = uiState.lists + (PeopleCategory.REQUESTS to PeopleList(page.items, next = page.nextMaxId, loaded = true)),
                )
            }
        }
    }

    fun select(category: PeopleCategory) {
        uiState = uiState.copy(category = category)
        val backing = if (category == PeopleCategory.NOT_FOLLOWING_BACK) PeopleCategory.FOLLOWERS else category
        if (uiState.lists[backing]?.loaded != true) viewModelScope.launch { load(backing, refresh = true) }
    }

    fun refresh() {
        val category = uiState.category
        val backing = if (category == PeopleCategory.NOT_FOLLOWING_BACK) PeopleCategory.FOLLOWERS else category
        viewModelScope.launch { load(backing, refresh = true) }
    }

    fun loadMore() {
        val category = if (uiState.category == PeopleCategory.NOT_FOLLOWING_BACK) PeopleCategory.FOLLOWERS else uiState.category
        val list = uiState.lists[category] ?: return
        if (list.isLoadingMore || list.isLoading || list.next == null) return
        viewModelScope.launch { load(category, refresh = false) }
    }

    private fun update(category: PeopleCategory, change: (PeopleList) -> PeopleList) {
        uiState = uiState.copy(lists = uiState.lists + (category to change(uiState.lists[category] ?: PeopleList())))
    }

    private suspend fun load(category: PeopleCategory, refresh: Boolean) {
        update(category) { if (refresh) it.copy(isLoading = true, error = null) else it.copy(isLoadingMore = true) }
        val cursor = if (refresh) null else uiState.lists[category]?.next
        val ownId = uiState.ownId
        val result: Result<Pair<List<Account>, String?>> = when (category) {
            PeopleCategory.EVERYONE -> {
                val offset = cursor?.toIntOrNull() ?: 0
                profileRepository.directory(offset).map { it to (if (it.size < PAGE_SIZE) null else (offset + it.size).toString()) }
            }
            PeopleCategory.FOLLOWING -> if (ownId == null) Result.success(emptyList<Account>() to null)
                else profileRepository.following(ownId, cursor).map { it.items to it.nextMaxId }
            PeopleCategory.FOLLOWERS, PeopleCategory.NOT_FOLLOWING_BACK -> if (ownId == null) Result.success(emptyList<Account>() to null)
                else profileRepository.followersOf(ownId, cursor).map { it.items to it.nextMaxId }
            PeopleCategory.REQUESTS -> profileRepository.followRequests(cursor).map { it.items to it.nextMaxId }
            PeopleCategory.SUGGESTED -> runCatching { friendsOfFriends(ownId) to null }
        }
        result.fold(
            onSuccess = { (accounts, next) ->
                update(category) {
                    it.copy(
                        accounts = if (refresh) accounts else it.accounts + accounts,
                        next = next, isLoading = false, isLoadingMore = false, loaded = true, error = null,
                    )
                }
                if (category == PeopleCategory.REQUESTS) uiState = uiState.copy(requestCount = uiState.lists[category]?.accounts?.size ?: 0)
                loadRelationships(accounts.map { it.id })
            },
            onFailure = { e -> update(category) { it.copy(isLoading = false, isLoadingMore = false, error = e.message) } },
        )
    }

    /** Who the people you follow follow, that you don't follow yet, most-followed first.
     * Looks at up to 25 of your (local) follows, one request each, run together. */
    private suspend fun friendsOfFriends(ownId: String?): List<Account> {
        if (ownId == null) return emptyList()
        val following = mutableListOf<Account>()
        var cursor: String? = null
        do {
            val page = profileRepository.following(ownId, cursor).getOrThrow()
            following += page.items
            cursor = page.nextMaxId
        } while (cursor != null && following.size < 200)
        val followingIds = following.map { it.id }.toSet()
        val sample = following.filter { !it.acct.contains('@') }.take(25)
        val theirs = viewModelScope.let { scope ->
            sample.map { friend ->
                scope.async { friend to (profileRepository.following(friend.id).getOrNull()?.items ?: emptyList()) }
            }.awaitAll()
        }
        val candidates = linkedMapOf<String, Account>()
        val via = mutableMapOf<String, MutableList<String>>()
        for ((friend, accounts) in theirs) {
            for (account in accounts) {
                if (account.id == ownId || account.id in followingIds) continue
                candidates[account.id] = account
                via.getOrPut(account.id) { mutableListOf() } += friend.displayName.ifBlank { friend.username }
            }
        }
        uiState = uiState.copy(suggestedVia = via)
        return candidates.values.sortedWith(
            compareByDescending<Account> { via[it.id]?.size ?: 0 }.thenBy { it.displayName.lowercase() },
        )
    }

    private fun loadRelationships(ids: List<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            profileRepository.relationships(ids).onSuccess { relationships ->
                uiState = uiState.copy(relationships = uiState.relationships + relationships.associateBy { it.id })
            }
        }
    }

    fun toggleFollow(account: Account) {
        val relationship = uiState.relationships[account.id]
        // A pending request (locked account, not yet approved) must unfollow to cancel it,
        // not follow again -- following==false is true in both the "not following" and
        // "requested" states, so requested has to be checked too.
        val newValue = relationship?.following != true && relationship?.requested != true
        // Optimistic update so the button changes immediately instead of only after the
        // round-trip. Locked accounts land in "requested", not "following", until approved.
        uiState = uiState.copy(
            relationships = uiState.relationships + (account.id to (relationship ?: Relationship(id = account.id)).copy(
                following = newValue && !account.locked,
                requested = newValue && account.locked,
            )),
        )
        viewModelScope.launch {
            profileRepository.setFollowing(account.id, newValue).onSuccess { updated ->
                uiState = uiState.copy(relationships = uiState.relationships + (updated.id to updated))
            }
        }
    }

    /** Follow requests: [followBack] also follows them. */
    fun answerRequest(account: Account, accept: Boolean, followBack: Boolean = false) {
        update(PeopleCategory.REQUESTS) { it.copy(accounts = it.accounts.filterNot { a -> a.id == account.id }) }
        uiState = uiState.copy(requestCount = (uiState.requestCount - 1).coerceAtLeast(0))
        viewModelScope.launch {
            profileRepository.respondToFollowRequest(account.id, if (accept) "authorize" else "reject")
            if (accept && followBack) profileRepository.setFollowing(account.id, true)
        }
    }
}
