package pl.larpnet.android.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/**
 * Full-screen photo viewers (post gallery, chat image): swipe the photo up (or down) to close.
 * The photo follows the finger and the black backdrop fades; letting go past the threshold, or
 * with a flick, closes the viewer, otherwise it springs back. Same as the iOS app's
 * `swipeToDismiss` (1.66).
 *
 * Only a single-finger drag that turns out vertical counts, and only if the content didn't use
 * it first: the pager consumes horizontal drags and [ZoomableImage] consumes pinches and pans
 * of a zoomed-in photo (children see pointer events before this parent), so paging and zoom keep
 * working. Draws the black backdrop itself.
 */
@Composable
internal fun SwipeToDismissBox(onDismiss: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val offsetY = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val screenHeight = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val distance = with(density) { 120.dp.toPx() }
    val flickVelocity = with(density) { 1200.dp.toPx() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 1f - min(abs(offsetY.value) / screenHeight * 2f, 0.8f)))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var vertical: Boolean? = null
                    var total = Offset.Zero
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if (vertical == null && (event.changes.size > 1 || change.isConsumed)) vertical = false
                        val delta = change.positionChange()
                        total += delta
                        if (vertical == null && total.getDistance() > viewConfiguration.touchSlop) {
                            vertical = abs(total.y) > abs(total.x)
                        }
                        if (vertical == true) {
                            tracker.addPosition(change.uptimeMillis, change.position)
                            change.consume()
                            scope.launch { offsetY.snapTo(offsetY.value + delta.y) }
                        }
                    }
                    if (vertical == true) {
                        val velocity = tracker.calculateVelocity().y
                        val current = offsetY.value
                        scope.launch {
                            if (abs(current) > distance || abs(velocity) > flickVelocity) {
                                val direction = if (current != 0f) sign(current) else sign(velocity)
                                offsetY.animateTo(direction * screenHeight, tween(200))
                                onDismiss()
                            } else {
                                offsetY.animateTo(0f, spring())
                            }
                        }
                    }
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = offsetY.value
                    val shrink = 1f - min(abs(offsetY.value) / screenHeight, 1f) * 0.15f
                    scaleX = shrink
                    scaleY = shrink
                },
            content = content,
        )
    }
}
