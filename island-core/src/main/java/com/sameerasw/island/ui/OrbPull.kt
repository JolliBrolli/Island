package com.sameerasw.island.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.tanh

private const val GRIP_FROM = 0.72f
private const val MAX_PULL = 0.16f

// How far the bottom follows a finger, as a share of the ball: freely at first, then harder and harder
internal fun orbPullShare(dragged: Float, height: Float): Float =
    if (height <= 0f) 0f else MAX_PULL * tanh(dragged.coerceAtLeast(0f) / height * 0.6f / MAX_PULL)

// Grab the bottom of the open ball and pull: it stretches from the camera down and wobbles back when let go
@Composable
internal fun Modifier.orbPull(enabled: Boolean, frame: () -> IslandVisualFrame, onInteraction: () -> Unit): Modifier {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tall = remember { Animatable(0f) }
    // The width answers a moment later than the height, which is what makes it ripple instead of just resize
    val slim = remember { Animatable(0f) }
    val current by rememberUpdatedState(frame)
    val interaction by rememberUpdatedState(onInteraction)
    if (!enabled) return this
    return graphicsLayer {
        if (tall.value == 0f && slim.value == 0f) return@graphicsLayer
        val ball = current()
        scaleY = 1f + tall.value
        scaleX = 1f - slim.value * 0.55f
        transformOrigin = TransformOrigin(ball.bounds.center.x / size.width.coerceAtLeast(1f), ball.cameraCenter.y / size.height.coerceAtLeast(1f))
    }.pointerInput(Unit) {
        awaitEachGesture {
            // Ahead of the icons and cards, which otherwise take every touch down there
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val ball = current().bounds
            if (ball.height <= 0f || down.position.y < ball.top + ball.height * GRIP_FROM) return@awaitEachGesture
            var total: Offset
            var held = false
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                total = change.position - down.position
                if (!held) {
                    if (!change.pressed) return@awaitEachGesture
                    if (total.getDistance() <= viewConfiguration.touchSlop) continue
                    if (total.y <= abs(total.x)) return@awaitEachGesture
                    held = true
                    interaction()
                    IslandHaptics.touchDown(context)
                }
                change.consume()
                if (!change.pressed) break
                val share = orbPullShare(total.y - viewConfiguration.touchSlop, ball.height)
                scope.launch { tall.snapTo(share) }
                scope.launch { slim.animateTo(share, spring(0.45f, 500f)) }
            }
            if (!held) return@awaitEachGesture
            IslandHaptics.dragStep(context)
            scope.launch { tall.animateTo(0f, spring(0.28f, 420f)) }
            scope.launch { slim.animateTo(0f, spring(0.22f, 260f)) }
        }
    }
}
