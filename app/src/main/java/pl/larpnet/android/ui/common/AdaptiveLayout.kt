package pl.larpnet.android.ui.common

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Window width from which the app uses its tablet layout: a navigation rail instead of the
 * bottom bar. 600dp is Material's "medium" width class: tablets in either orientation, foldables
 * when open, and phones in landscape. */
private const val WIDE_LAYOUT_MIN_WIDTH_DP = 600

/** Widest a column of posts, messages or settings gets; past this lines of text get too long to
 * read comfortably, so on a tablet the column is centred with empty space either side. */
val ReadableMaxWidth: Dp = 720.dp

/** True when the window is wide enough for the tablet layout ([WIDE_LAYOUT_MIN_WIDTH_DP]). Read
 * from the configuration, so it follows rotation, split screen and freeform windows. */
@Composable
fun isWideLayout(): Boolean = LocalConfiguration.current.screenWidthDp >= WIDE_LAYOUT_MIN_WIDTH_DP

/** Fills the width it is given but keeps its content at most [maxWidth] wide, centred. On a
 * phone this changes nothing; on a tablet a feed or chat stays a readable column. Put it after
 * any size/padding modifiers of a list: `Modifier.fillMaxSize().padding(p).readableWidth()`. */
fun Modifier.readableWidth(maxWidth: Dp = ReadableMaxWidth): Modifier =
    this.fillMaxWidth()
        .wrapContentWidth(Alignment.CenterHorizontally)
        .widthIn(max = maxWidth)

/** Narrower cap for the login and sign-up forms, whose fields would otherwise stretch across a
 * tablet. */
val FormMaxWidth: Dp = 480.dp
