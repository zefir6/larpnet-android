package pl.larpnet.android.ui.timeline

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pl.larpnet.android.R
import pl.larpnet.android.data.model.LarpnetChannel
import pl.larpnet.android.data.model.LarpnetSubview

/**
 * Subviews of the Larpnet tab, as on the web: "Larpnet" (posts started here), "Wszystko" (also
 * replies to posts from outside Larpnet) and the user's own channels. "+" opens the web's channel
 * settings, where a channel (tags, words, people, media) is made; pull to refresh to see it here.
 */
@Composable
fun SubviewRow(
    selected: String,
    channels: List<LarpnetChannel>,
    manageUrl: String?,
    onSelect: (String) -> Unit,
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selected == LarpnetSubview.LARPNET,
            onClick = { onSelect(LarpnetSubview.LARPNET) },
            label = { Text(stringResource(R.string.subview_larpnet)) },
        )
        FilterChip(
            selected = selected == LarpnetSubview.ALL,
            onClick = { onSelect(LarpnetSubview.ALL) },
            label = { Text(stringResource(R.string.subview_all)) },
        )
        channels.forEach { channel ->
            FilterChip(
                selected = selected == channel.id,
                onClick = { onSelect(channel.id) },
                label = { Text(channel.title) },
            )
        }
        if (manageUrl != null) {
            AssistChip(
                onClick = { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(manageUrl)) },
                label = { Text(stringResource(R.string.subview_add)) },
                leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
            )
        }
    }
}

