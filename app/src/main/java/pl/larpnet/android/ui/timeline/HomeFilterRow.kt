package pl.larpnet.android.ui.timeline

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import pl.larpnet.android.R
import pl.larpnet.android.data.model.HomeView
import pl.larpnet.android.data.model.NetworkFilter
import pl.larpnet.android.data.model.NetworkFilterSection

/**
 * Filters of the home tab, as on the web's /network page: the tabs (latest activity, latest
 * posts, latest creation, personal, bookmarked) and a "Filters" chip opening the web's sidebar
 * (circles, groups, pages, archives, protocols, account types, channels, saved searches,
 * folders -- whichever the user has enabled on the web). One sidebar entry at a time; the chosen
 * one shows as a chip with a cross. A channel has its own order, so the tabs hide for it.
 */
@Composable
fun HomeFilterRow(
    view: String,
    filter: NetworkFilter?,
    sections: List<NetworkFilterSection>,
    onSelectView: (String) -> Unit,
    onSelectFilter: (NetworkFilter?) -> Unit,
) {
    var showSheet by remember { mutableStateOf(false) }
    Column {
        if (filter?.isChannel != true) {
            ChipRow {
                HomeView.ALL.forEach { v ->
                    FilterChip(
                        selected = view == v,
                        onClick = { onSelectView(v) },
                        label = { Text(stringResource(homeViewLabel(v))) },
                    )
                }
            }
        }
        if (sections.isNotEmpty() || filter != null) {
            ChipRow {
                FilterChip(
                    selected = false,
                    onClick = { showSheet = true },
                    label = { Text(stringResource(R.string.home_filters)) },
                    leadingIcon = { Icon(Icons.Filled.FilterList, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
                if (filter != null) {
                    InputChip(
                        selected = true,
                        onClick = { onSelectFilter(null) },
                        label = { Text(filter.title) },
                        trailingIcon = {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.home_filter_clear),
                                modifier = Modifier.size(18.dp),
                            )
                        },
                    )
                }
            }
        }
    }
    if (showSheet) {
        FilterSheet(
            sections = sections,
            selected = filter,
            onDismiss = { showSheet = false },
            onSelect = {
                showSheet = false
                onSelectFilter(it)
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSheet(
    sections: List<NetworkFilterSection>,
    selected: NetworkFilter?,
    onDismiss: () -> Unit,
    onSelect: (NetworkFilter?) -> Unit,
) {
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        LazyColumn(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            item {
                FilterLine(
                    title = stringResource(R.string.home_filter_none),
                    avatar = null,
                    selected = selected == null,
                    onClick = { onSelect(null) },
                )
            }
            sections.forEach { section ->
                item(key = "section-${section.key}") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            section.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        section.manageUrl?.let { url ->
                            TextButton(onClick = { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url)) }) {
                                Text(stringResource(R.string.home_filter_manage))
                            }
                        }
                    }
                }
                items(section.items, key = { "${section.key}-${it.filter}" }) { item ->
                    FilterLine(
                        title = item.title,
                        avatar = item.avatar,
                        selected = selected?.filter == item.filter,
                        onClick = { onSelect(item) },
                    )
                }
            }
            item { Spacer(Modifier.padding(8.dp)) }
        }
    }
}

@Composable
private fun FilterLine(title: String, avatar: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (avatar != null) {
            AsyncImage(
                model = avatar,
                contentDescription = null,
                modifier = Modifier.size(28.dp).clip(CircleShape),
            )
        }
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

private fun homeViewLabel(view: String): Int = when (view) {
    HomeView.RECEIVED -> R.string.home_view_received
    HomeView.CREATED -> R.string.home_view_created
    HomeView.PERSONAL -> R.string.home_view_personal
    HomeView.BOOKMARKED -> R.string.home_view_bookmarked
    else -> R.string.home_view_activity
}
