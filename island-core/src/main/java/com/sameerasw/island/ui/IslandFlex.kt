package com.sameerasw.island.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tanh

private const val STRIPS_PER_SIDE = 10
private const val OVERDRAW = 10_000f
private const val MIN_ROOM = 10f
private const val MAX_BEND = 0.14f

internal class IslandStretch(val x: Float, val y: Float, val originX: Float = 0.5f) {
    operator fun times(other: IslandStretch) =
        IslandStretch(x * other.x, y * other.y, if (originX != 0.5f) originX else other.originX)
}

// How far a ruler clamped at the camera has bent at this distance: 0 up to the clamp, 1 at the free end
internal fun flexAt(distance: Float, hold: Float, reach: Float): Float {
    val room = reach - hold
    if (room <= MIN_ROOM) return 0f
    val u = ((distance - hold) / room).coerceIn(0f, 1f)
    // A stub too short to bend stays straight, so closing into the camera has no kink
    return u * u * (3f - u) / 2f * ((room - MIN_ROOM) / hold.coerceAtLeast(1f)).coerceAtMost(1f)
}

private fun softLimit(value: Float, limit: Float): Float = if (limit <= 0f) 0f else limit * tanh(value / limit)

// A pill bends its ends around the still camera, a tall card has room around the camera and scales as a whole
internal fun Modifier.islandFlex(
    compactHeight: Float,
    hold: Float,
    gap: Float,
    cameraX: () -> Float,
    grip: (right: Boolean) -> Float,
    stretch: () -> IslandStretch,
): Modifier {
    fun tall(height: Float) = ((height - compactHeight) / compactHeight).coerceIn(0f, 1f)
    return graphicsLayer {
        val s = stretch()
        val tall = tall(size.height)
        scaleX = 1f + (s.x - 1f) * tall
        scaleY = 1f + (s.y - 1f) * tall
        transformOrigin = TransformOrigin(s.originX, 0f)
    }.drawWithCache {
        val layer = obtainGraphicsLayer()
        onDrawWithContent {
            val s = stretch()
            val pill = 1f - tall(size.height)
            val rise = softLimit((s.y - 1f) * size.height, size.height * MAX_BEND) * pill
            val grow = softLimit((s.x - 1f) * size.width, gap) * pill
            if (abs(rise) < 0.25f && abs(grow) < 0.25f) {
                drawContent()
                return@onDrawWithContent
            }
            layer.record { this@onDrawWithContent.drawContent() }
            val camera = cameraX().coerceIn(0f, size.width)
            // An end held by a neck can't swing, the neck is shaped for a straight pill
            val leftFree = 1f - grip(false)
            val rightFree = 1f - grip(true)
            fun flex(x: Float) =
                if (x < camera) flexAt(camera - x, hold, camera) * leftFree else flexAt(x - camera, hold, size.width - camera) * rightFree
            fun movedX(x: Float) = (x + flex(x) * grow * if (x < camera) -s.originX else 1f - s.originX).roundToInt().toFloat()
            val left = (camera - hold).takeIf { it > MIN_ROOM } ?: 0f
            val right = (camera + hold).takeIf { size.width - it > MIN_ROOM } ?: size.width
            val inside = (0..STRIPS_PER_SIDE).map { left * it / STRIPS_PER_SIDE } +
                (0..STRIPS_PER_SIDE).map { right + (size.width - right) * it / STRIPS_PER_SIDE }
            // Flat again across the gap, so a neck still meets the bubble, which doesn't bend
            val points = listOf(-OVERDRAW, -gap).map { Triple(it, it, 0f) } +
                inside.map { Triple(it, movedX(it), flex(it) * rise) } +
                listOf(size.width + gap, size.width + OVERDRAW).map { Triple(it, it, 0f) }
            points.zipWithNext { (from, start, startY), (to, end, endY) ->
                if (to - from < 0.01f || end <= start) return@zipWithNext
                val matrix = Matrix().apply {
                    this[0, 0] = (end - start) / (to - from)
                    this[0, 1] = (endY - startY) / (to - from)
                    this[3, 0] = start - from * this[0, 0]
                    this[3, 1] = startY - from * this[0, 1]
                }
                withTransform({
                    clipRect(left = start, top = -OVERDRAW, right = end, bottom = OVERDRAW)
                    transform(matrix)
                }) { drawLayer(layer) }
            }
        }
    }
}
