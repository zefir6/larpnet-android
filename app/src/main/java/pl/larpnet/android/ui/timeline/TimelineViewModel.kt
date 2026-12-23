package pl.larpnet.android.ui.timeline

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pl.larpnet.android.data.model.NetworkFilter
import pl.larpnet.android.data.model.NetworkFilterSection
import pl.larpnet.android.data.model.HomeView
import pl.larpnet.android.data.model.LarpnetChannel
import pl.larpnet.android.data.model.LarpnetSubview
import pl.larpnet.android.data.model.Status
import pl.larpnet.android.data.repository.StatusRepository
import pl.larpnet.android.data.repository.TimelineRepository
import pl.larpnet.android.network.NetworkError
import pl.larpnet.android.ui.moderation.LocalPostFilterStore

sealed interface TimelineKind {
    data object Home : TimelineKind
    /** `/api/v1/timelines/public?local=true` -- posts originating on this instance only, no federated content. */
    data object Local : TimelineKind
    data class Tag(val hashtag: String) : TimelineKind
}

data class TimelineUiState(
    val items: List<Status> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val pendingNewCount: Int = 0,
    val canLoadMore: Boolean = true,
    val excludedIds: Set<String> = emptySet(),
    /** Larpnet tab only: the chosen subview ([LarpnetSubview]) and the user's own channels. */
    val subview: String = LarpnetSubview.LARPNET,
    val channels: List<LarpnetChannel> = emptyList(),
    val manageChannelsUrl: String? = null,
    /** Home tab only: the web /network tabs ([HomeView]) and sidebar -- one sidebar [filter] at a time.
     * [homeFiltersAvailable] goes false on a server without `api/v1/larpnet/network`, which then
     * gets the plain home timeline and no filter row. */
    val homeView: String = HomeView.ACTIVITY,
    val filter: NetworkFilter? = null,
    val filterSections: List<NetworkFilterSection> = emptyList(),
    val homeFiltersAvailable: Boolean = true,
) {
    /** [items] minus anything locally hidden/blocked on this device -- see LocalPostFilterStore.
     * Doesn't need a server-side blocked-accounts filter here: blocking an account server-side
     * already excludes their posts from every timeline the API returns going forward (see
     * TimelineViewModel.removeStatuses for the one-off local prune needed for already-fetched
     * posts at the moment of blocking). */
    val visibleItems: List<Status>
        get() = items.filterNot { it.id in excludedIds || it.reblog?.id in excludedIds }
}

/**
 * Backs a single timeline (home/public/tag). Since the server has no working streaming
 * endpoints (all /api/v1/streaming routes are Module\Api\Mastodon\Unimplemented), freshness comes
 * from polling: [startPolling] fetches periodically but buffers newly-seen posts behind a
 * "N new posts" banner (see NewPostsBanner.kt) rather than reflowing the list under the
 * reader. Pull-to-refresh ([refresh]) is a direct user action, so it merges immediately.
 */
class TimelineViewModel(
    private val kind: TimelineKind,
    private val timelineRepository: TimelineRepository,
    private val statusRepository: StatusRepository,
    private val hiddenPostsStore: LocalPostFilterStore,
    private val blockedPostsStore: LocalPostFilterStore,
) : ViewModel() {

    var uiState by mutableStateOf(TimelineUiState())
        private set

    private var nextMaxId: String? = null
    private var pendingNewItems: List<Status> = emptyList()
    private var pollJob: Job? = null
    private var loadJob: Job? = null

    init {
        loadInitial()
        loadSubviews()
        loadFilters()
        viewModelScope.launch {
            combine(hiddenPostsStore.ids, blockedPostsStore.ids) { hidden, blocked -> (hidden + blocked).toSet() }
                .collect { excluded -> uiState = uiState.copy(excludedIds = excluded) }
        }
    }

    private suspend fun fetchPage(maxId: String?) = when (val k = kind) {
        is TimelineKind.Home -> fetchHome(maxId)
        is TimelineKind.Local -> timelineRepository.public(maxId = maxId, local = true, subview = uiState.subview)
        is TimelineKind.Tag -> timelineRepository.tag(k.hashtag, maxId = maxId)
    }

    /** The filtered home tab; the plain home timeline on a server that doesn't have it yet (404). */
    private suspend fun fetchHome(maxId: String?): Result<pl.larpnet.android.network.Page<Status>> {
        if (!uiState.homeFiltersAvailable) return timelineRepository.home(maxId = maxId)
        val result = timelineRepository.network(view = uiState.homeView, filter = uiState.filter?.filter, maxId = maxId)
        val error = result.exceptionOrNull()
        if (error is NetworkError.Http && error.status == 404 && uiState.filter == null) {
            uiState = uiState.copy(homeFiltersAvailable = false, homeView = HomeView.ACTIVITY)
            return timelineRepository.home(maxId = maxId)
        }
        if (error is NetworkError.Http && error.status == 404) {
            // The filter's circle, group, channel... is gone
            uiState = uiState.copy(filter = null)
            return timelineRepository.network(view = uiState.homeView, filter = null, maxId = maxId)
        }
        return result
    }

    fun loadInitial() {
        uiState = uiState.copy(isLoading = true, error = null)
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            fetchPage(maxId = null).fold(
                onSuccess = { page ->
                    nextMaxId = page.nextMaxId
                    uiState = uiState.copy(
                        items = page.items,
                        isLoading = false,
                        canLoadMore = page.nextMaxId != null,
                    )
                },
                onFailure = { e -> uiState = uiState.copy(isLoading = false, error = e.message) },
            )
        }
    }

    fun loadMore() {
        if (uiState.isLoadingMore || !uiState.canLoadMore) return
        val cursor = nextMaxId ?: return
        uiState = uiState.copy(isLoadingMore = true)
        loadJob = viewModelScope.launch {
            fetchPage(maxId = cursor).fold(
                onSuccess = { page ->
                    nextMaxId = page.nextMaxId
                    uiState = uiState.copy(
                        items = uiState.items + page.items,
                        isLoadingMore = false,
                        canLoadMore = page.nextMaxId != null,
                    )
                },
                onFailure = { e -> uiState = uiState.copy(isLoadingMore = false, error = e.message) },
            )
        }
    }

    fun refresh() {
        uiState = uiState.copy(isRefreshing = true)
        loadSubviews()
        loadFilters()
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            fetchPage(maxId = null).fold(
                onSuccess = { page ->
                    if (kind is TimelineKind.Home && uiState.homeFiltersAvailable) {
                        // Ordered by date, not id: a thread with a new comment moves up, so
                        // start over instead of putting only unseen posts on top.
                        nextMaxId = page.nextMaxId
                        pendingNewItems = emptyList()
                        uiState = uiState.copy(
                            items = page.items,
                            isRefreshing = false,
                            pendingNewCount = 0,
                            canLoadMore = page.nextMaxId != null,
                        )
                        return@fold
                    }
                    val existingIds = uiState.items.mapTo(mutableSetOf()) { it.id }
                    val merged = page.items.filter { it.id !in existingIds } + uiState.items
                    pendingNewItems = emptyList()
                    uiState = uiState.copy(items = merged, isRefreshing = false, pendingNewCount = 0)
                },
                onFailure = { e -> uiState = uiState.copy(isRefreshing = false, error = e.message) },
            )
        }
    }

    fun startPolling(intervalMillis: Long = 60_000) {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                delay(intervalMillis)
                val filter = Triple(uiState.subview, uiState.homeView, uiState.filter)
                fetchPage(maxId = null).onSuccess { page ->
                    if (filter != Triple(uiState.subview, uiState.homeView, uiState.filter)) return@onSuccess
                    val existingIds = (uiState.items.map { it.id } + pendingNewItems.map { it.id }).toSet()
                    val fresh = page.items.filter { it.id !in existingIds }
                    if (fresh.isNotEmpty()) {
                        pendingNewItems = fresh + pendingNewItems
                        uiState = uiState.copy(pendingNewCount = pendingNewItems.size)
                    }
                }
            }
        }
    }

    /** Larpnet tab: the user's channels, refreshed on pull-to-refresh so one just made on the web shows up. */
    private fun loadSubviews() {
        if (kind !is TimelineKind.Local) return
        viewModelScope.launch {
            timelineRepository.larpnetSubviews().onSuccess { subviews ->
                uiState = uiState.copy(channels = subviews.channels, manageChannelsUrl = subviews.manageUrl)
                // The chosen channel was deleted on the web: back to the default
                if (uiState.subview != LarpnetSubview.LARPNET && uiState.subview != LarpnetSubview.ALL &&
                    subviews.channels.none { it.id == uiState.subview }
                ) {
                    selectSubview(LarpnetSubview.LARPNET)
                }
            }
        }
    }

    /** Home tab: the web sidebar, refreshed on pull-to-refresh so a circle or channel just made on the web shows up. */
    private fun loadFilters() {
        if (kind !is TimelineKind.Home) return
        viewModelScope.launch {
            timelineRepository.networkFilters().onSuccess { filters ->
                uiState = uiState.copy(filterSections = filters.sections)
                val chosen = uiState.filter ?: return@onSuccess
                if (filters.sections.none { section -> section.items.any { it.filter == chosen.filter } }) selectFilter(null)
            }
        }
    }

    fun selectHomeView(view: String) {
        if (view == uiState.homeView) return
        resetList { it.copy(homeView = view) }
    }

    /** null: no sidebar filter. Choosing the chosen one again clears it. */
    fun selectFilter(filter: NetworkFilter?) {
        resetList { it.copy(filter = if (filter?.filter == it.filter?.filter) null else filter) }
    }

    fun selectSubview(subview: String) {
        if (subview == uiState.subview) return
        resetList { it.copy(subview = subview) }
    }

    private fun resetList(change: (TimelineUiState) -> TimelineUiState) {
        loadJob?.cancel()
        nextMaxId = null
        pendingNewItems = emptyList()
        uiState = change(uiState).copy(
            items = emptyList(),
            isLoadingMore = false,
            isRefreshing = false,
            pendingNewCount = 0,
            canLoadMore = true,
        )
        loadInitial()
    }

    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    fun showPendingNewItems() {
        if (pendingNewItems.isEmpty()) return
        uiState = uiState.copy(items = pendingNewItems + uiState.items, pendingNewCount = 0)
        pendingNewItems = emptyList()
    }

    fun toggleFavourite(status: Status) {
        val newValue = !status.favourited
        applyLocalUpdate(status.id) {
            it.copy(favourited = newValue, favouritesCount = it.favouritesCount + if (newValue) 1 else -1)
        }
        viewModelScope.launch {
            statusRepository.setFavourited(status.id, newValue).onSuccess(::replaceStatus)
        }
    }

    fun toggleReblog(status: Status) {
        val newValue = !status.reblogged
        applyLocalUpdate(status.id) {
            it.copy(reblogged = newValue, reblogsCount = it.reblogsCount + if (newValue) 1 else -1)
        }
        viewModelScope.launch {
            statusRepository.setReblogged(status.id, newValue).onSuccess(::replaceStatus)
        }
    }

    fun toggleBookmark(status: Status) {
        val newValue = !status.bookmarked
        applyLocalUpdate(status.id) { it.copy(bookmarked = newValue) }
        viewModelScope.launch {
            statusRepository.setBookmarked(status.id, newValue).onSuccess(::replaceStatus)
        }
    }

    /** Local-only (see [pl.larpnet.android.data.model.Poll]). Waits for the server's tally
     * rather than optimistically updating, since vote percentages depend on every option's
     * count, not just the chosen one. */
    fun votePoll(status: Status, choices: List<Int>) {
        val pollId = status.poll?.id ?: return
        viewModelScope.launch {
            statusRepository.votePoll(pollId, choices).onSuccess { poll ->
                applyLocalUpdate(status.id) { it.copy(poll = poll) }
            }
        }
    }

    /**
     * StatusCard's action buttons operate on `status.reblog ?: status` (the displayed post),
     * so for a boosted item [statusId] is the *reblogged* post's own id, not the top-level list
     * item's id (the boost wrapper's). Matching only `it.id` silently no-ops for every boosted
     * post -- confirmed live: favouriting a reblog returned 200 from the server but the button
     * never visually updated, since the list item map found no match and returned the list
     * unchanged (structurally equal to the old one, so Compose skipped recomposition entirely).
     */
    private fun applyLocalUpdate(statusId: String, transform: (Status) -> Status) {
        uiState = uiState.copy(
            items = uiState.items.map { item ->
                when {
                    item.id == statusId -> transform(item)
                    item.reblog?.id == statusId -> item.copy(reblog = transform(item.reblog))
                    else -> item
                }
            },
        )
    }

    private fun replaceStatus(updated: Status) = applyLocalUpdate(updated.id) { updated }

    /** Locally prunes a just-blocked account's posts from the already-fetched list, without
     * waiting for the next poll/refresh (the server excludes them from future fetches on its
     * own once blocked). */
    fun removeStatuses(byAccountId: String) {
        uiState = uiState.copy(
            items = uiState.items.filterNot { it.account.id == byAccountId || it.reblog?.account?.id == byAccountId },
        )
    }

    override fun onCleared() {
        stopPolling()
        super.onCleared()
    }
}
