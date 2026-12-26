package com.sameerasw.island.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import com.sameerasw.island.model.IslandItem
import com.sameerasw.island.model.IslandStage
import com.sameerasw.island.plugins.timebattery.TimeBatteryPlugin
import com.sameerasw.island.state.IslandUiState

// The clock or battery, split off beside the island while it peeks
@Stable
internal class PeekSide(val right: Boolean, initialWidthPx: Int) {
    // Kept after the peek ends, so the bubble has content while it merges back
    var item: IslandItem? = null
    var shown = false
    var widthPx by mutableIntStateOf(initialWidthPx)
    val progress = Animatable(0f)
    val present by derivedStateOf { progress.value > 0.001f }
}

@Stable
internal class PeekSides(bubbleSizePx: Int) {
    val clock = PeekSide(right = false, bubbleSizePx)
    val battery = PeekSide(right = true, bubbleSizePx)
    val sides = listOf(clock, battery)
    val shown get() = sides.any { it.shown }

    // Both held after the peek ends, so the outgoing line doesn't widen again while it fades
    var reservePx = 0
        private set
    var queueOutside = false
        private set

    fun reserveRoom(outside: Boolean, queueWidthPx: Int, gapPx: Int) {
        fun roomFor(side: PeekSide) = if (side.shown) side.widthPx + gapPx else 0
        // The queue goes past the battery, whose bubble is the narrower one
        queueOutside = shown && outside
        val queueRoom = if (queueOutside && queueWidthPx > 0) queueWidthPx + gapPx else 0
        reservePx = maxOf(roomFor(clock), roomFor(battery) + queueRoom)
    }

    fun batteryRoom(gapPx: Int): Int = if (battery.item != null) battery.widthPx + gapPx else 0
}

// Apart from IslandRootContent, which is so large that a few more locals make the compiler overwrite live ones
@Composable
internal fun rememberPeekSides(state: IslandUiState, spec: IslandLayoutSpec, bubbleSizePx: Int, inspection: Boolean): PeekSides {
    val peek = remember { PeekSides(bubbleSizePx) }
    peek.sides.forEach { side ->
        val key = if (side.right) TimeBatteryPlugin.BATTERY_KEY else TimeBatteryPlugin.TIME_KEY
        val item = state.items[key].takeIf { spec.peekTimeBattery && spec.growDirection == 0 && state.stage == IslandStage.Line && state.focusedKey != key }
        if (item != null) side.item = item
        side.shown = item != null
        LaunchedEffect(side, side.shown) {
            val to = if (side.shown) 1f else 0f
            if (inspection) side.progress.snapTo(to) else side.progress.animateTo(to, if (side.shown) IslandMotion.splitBubble() else IslandMotion.sizeFloat())
        }
    }
    return peek
}

// The peek stays centred on the camera, so both sides give up the room of the wider bubble
internal fun peekWidthBeside(peekWidth: Dp, span: Dp, reserve: Dp, floor: Dp): Dp =
    minOf(peekWidth, maxOf(span - reserve * 2, floor))
