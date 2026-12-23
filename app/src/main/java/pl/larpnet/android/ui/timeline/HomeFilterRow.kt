package pl.larpnet.android.ui.timeline

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pl.larpnet.android.R
import pl.larpnet.android.data.model.Circle
import pl.larpnet.android.data.model.HomeView

/**
 * Filters of the home tab, as on the web's /network page: the tabs (latest activity, latest
 * posts, latest creation, personal, bookmarked) and, when the user has circles, the Circles
 * widget ("All contacts" or one circle).
 */
@Composable
fun HomeFilterRow(
    view: String,
    circle: String?,
    circles: List<Circle>,
    onSelectView: (String) -> Unit,
    onSelectCircle: (String?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        ChipRow {
            HomeView.ALL.forEach { v ->
                FilterChip(
                    selected = view == v,
                    onClick = { onSelectView(v) },
                    label = { Text(stringResource(homeViewLabel(v))) },
                )
            }
        }
        if (circles.isNotEmpty()) {
            ChipRow {
                FilterChip(
                    selected = circle == null,
                    onClick = { onSelectCircle(null) },
                    label = { Text(stringResource(R.string.home_circle_all)) },
                )
                circles.forEach { c ->
                    val id = c.gid.toString()
                    FilterChip(
                        selected = circle == id,
                        onClick = { onSelectCircle(id) },
                        label = { Text(c.name) },
                    )
                }
            }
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
