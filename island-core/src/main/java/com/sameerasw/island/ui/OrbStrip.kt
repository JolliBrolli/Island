package com.sameerasw.island.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import com.sameerasw.island.R
import com.sameerasw.island.data.IslandSettings
import com.sameerasw.island.model.StackIcon
import com.sameerasw.island.plugins.brief.BriefCarouselItem
import com.sameerasw.island.plugins.brief.BriefMore
import com.sameerasw.island.plugins.brief.CarouselPill
import com.sameerasw.island.ui.components.IslandIcon
import com.sameerasw.island.ui.components.LocalIslandBitmapFlat
import com.sameerasw.island.ui.components.LocalIslandIconColor
import com.sameerasw.island.ui.components.islandAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MAX_ICONS = 5
private val IconSize = 28.dp
private val PillWidth = 66.dp
private val Gap = 5.dp
private val EdgeGap = 7.dp
// From the edge of the ball to the inner side of the icons
internal val OrbStripReach = IconSize + EdgeGap
// How high the outer icons reach right now, as a share of the ball's height
internal val OrbStripTop = mutableFloatStateOf(0.63f)

// The icon strip inside the ball, centred at the bottom. Every icon sits on the ball's own outline, see OrbCurve.
@Composable
internal fun OrbStrip(
    spec: IslandLayoutSpec,
    surface: () -> IntRect,
    reveal: () -> Float,
    icons: List<StackIcon>,
    more: List<BriefCarouselItem>,
    interactive: Boolean,
    accent: Color?,
    onClearAll: (() -> Unit)?,
    onSnoozeAll: ((Int) -> Unit)?,
    onExpandAll: (() -> Unit)?,
    onInteraction: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val ring by animateColorAsState(accent ?: islandAccent(), label = "orbRing")
    val interaction by rememberUpdatedState(onInteraction)
    var clearing by remember { mutableStateOf(ClearMode.Off) }
    LaunchedEffect(icons.map { it.key }, interactive) { clearing = ClearMode.Off }
    LaunchedEffect(clearing) {
        // Closes itself when left alone, like the usual strip
        if (clearing != ClearMode.Off) {
            repeat(16) { interaction(); delay(500) }
            clearing = ClearMode.Off
        }
    }

    val showMore = more.isNotEmpty() && (BriefMore.open || icons.isEmpty())
    val toggleMore = { open: Boolean ->
        IslandHaptics.button(context)
        interaction()
        BriefMore.open = open
        IslandSettings(context).putBoolean(IslandSettings.KEY_ISLAND_BRIEF_CAROUSEL_LAST_HIDDEN, open)
    }
    val iconSize = IconSize * spec.carouselScale
    val slideWidth = if (showMore) PillWidth * spec.carouselScale else iconSize
    val leading = if (showMore && icons.isNotEmpty()) 1 else 0
    val sliding = if (showMore) more.size else icons.size
    val trailing = if (showMore) 0 else (if (onExpandAll != null) 1 else 0) + (if (more.isNotEmpty()) 1 else 0)

    val gapPx = with(density) { Gap.toPx() }
    val pinnedPitch = with(density) { iconSize.toPx() } + gapPx
    val slidePitch = with(density) { slideWidth.toPx() } + gapPx
    val inset = with(density) { (iconSize / 2 + EdgeGap).toPx() }
    val rest = remember(spec, density, inset) {
        with(density) { OrbCurve(Size(spec.orbWidth.toPx(), spec.orbHeight.toPx()), spec.orbForm(density), inset) }
    }
    val room = rest.reach * 2f
    val shown = minOf(sliding, MAX_ICONS, ((room - pinnedPitch * (leading + trailing)) / slidePitch).toInt().coerceAtLeast(1))
    val maxSlide = (sliding - shown) * slidePitch
    SideEffect {
        val outer = (pinnedPitch * (leading + trailing) + slidePitch * shown) / 2f - pinnedPitch / 2f
        OrbStripTop.floatValue = with(density) { (rest.at(outer).y - (iconSize / 2 + Gap).toPx()) / spec.orbHeight.toPx() }
    }
    val slide = remember(showMore) { Animatable(0f) }
    val selected = if (showMore) -1 else icons.indexOfFirst { it.current }
    LaunchedEffect(selected, sliding, maxSlide) {
        val to = if (selected < 0) slide.value else (selected - shown / 2) * slidePitch
        slide.animateTo(to.coerceIn(0f, maxSlide), IslandMotion.float())
    }
    val sliderModifier = if (maxSlide > 0f && interactive) {
        Modifier.pointerInput(maxSlide, slidePitch) {
            detectHorizontalDragGestures(
                onDragEnd = { scope.launch { slide.animateTo(((slide.value / slidePitch).roundToInt() * slidePitch).coerceIn(0f, maxSlide), IslandMotion.float()) } },
            ) { change, by ->
                change.consume()
                interaction()
                scope.launch { slide.snapTo((slide.value - by).coerceIn(0f, maxSlide)) }
            }
        }
    } else {
        Modifier
    }

    if (clearing != ClearMode.Off) {
        Layout(
            content = {
                ClearActions(
                    snoozing = clearing == ClearMode.Snooze,
                    height = 48.dp,
                    itemHeight = 38.dp,
                    ring = ring,
                    container = Color.Black,
                    outlineColor = null,
                    outlineThickness = 0.dp,
                    canSnooze = onSnoozeAll != null,
                    onClear = { clearing = ClearMode.Off; onClearAll?.invoke() },
                    onCancel = { clearing = ClearMode.Off },
                    onOpenSnooze = { interaction(); clearing = ClearMode.Snooze },
                    onSnooze = { minutes -> clearing = ClearMode.Off; onSnoozeAll?.invoke(minutes) },
                )
            },
            modifier = Modifier.fillMaxSize(),
        ) { measurables, constraints ->
            val child = measurables.first().measure(Constraints())
            layout(constraints.maxWidth, constraints.maxHeight) {
                val ball = surface()
                val s = minOf(1f, ball.width * 0.66f / child.width.coerceAtLeast(1))
                child.placeWithLayer((ball.left + (ball.width - child.width) / 2f).roundToInt(), (ball.top + ball.height * 0.82f - child.height / 2f).roundToInt()) {
                    scaleX = s
                    scaleY = s
                    alpha = reveal()
                }
            }
        }
        return
    }

    Layout(
        content = {
            if (leading > 0) OrbButton(R.drawable.rounded_notifications_unread_24, ring, interactive) { toggleMore(false) }
            if (showMore) {
                more.forEach { entry -> key(entry.key) { CarouselPill(entry, Modifier.then(sliderModifier)) } }
            } else {
                icons.forEach { icon ->
                    key(icon.key) {
                        OrbIcon(icon, ring, iconSize, sliderModifier, interactive, interaction) {
                            if (onClearAll != null) {
                                IslandHaptics.button(context)
                                clearing = ClearMode.Actions
                            }
                        }
                    }
                }
                if (onExpandAll != null) OrbButton(R.drawable.rounded_keyboard_arrow_down_24, ring, interactive) { IslandHaptics.button(context); onExpandAll() }
                if (more.isNotEmpty()) OrbButton(R.drawable.rounded_add_24, ring, interactive) { toggleMore(true) }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val size = iconSize.roundToPx()
        val children = measurables.mapIndexed { index, measurable ->
            measurable.measure(Constraints.fixed(if (index in leading until leading + sliding) slideWidth.roundToPx() else size, size))
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            val ball = surface()
            if (ball.width <= 0 || ball.height <= 0) return@layout
            val curve = OrbCurve(Size(ball.width.toFloat(), ball.height.toFloat()), spec.orbForm(this), inset)
            val start = -(pinnedPitch * (leading + trailing) + slidePitch * shown) / 2f
            val from = start + pinnedPitch * leading
            val to = from + slidePitch * shown
            children.forEachIndexed { index, child ->
                val slot = index - leading
                val along = when {
                    slot < 0 -> start + pinnedPitch * (index + 0.5f)
                    slot < sliding -> from + slidePitch * (slot + 0.5f) - slide.value
                    else -> to + pinnedPitch * (slot - sliding + 0.5f)
                }
                // Icons sliding out at either end fade before they reach their neighbours
                val outside = if (slot in 0 until sliding) maxOf(from + slidePitch / 2f - along, along - (to - slidePitch / 2f), 0f) / slidePitch else 0f
                val visible = (1f - outside * 1.6f).coerceIn(0f, 1f)
                if (visible > 0f) {
                    val at = curve.at(along)
                    child.placeWithLayer((ball.left + at.x - child.width / 2f).roundToInt(), (ball.top + at.y - child.height / 2f).roundToInt()) {
                        alpha = visible * reveal()
                        scaleX = 0.7f + 0.3f * visible
                        scaleY = scaleX
                    }
                }
            }
        }
    }
}

@Composable
private fun OrbIcon(icon: StackIcon, ring: Color, size: androidx.compose.ui.unit.Dp, slider: Modifier, interactive: Boolean, onInteraction: () -> Unit, onHold: () -> Unit) {
    val context = LocalContext.current
    val selected by animateFloatAsState(if (icon.current) 1f else 0f, IslandMotion.float(), label = "orbSelected")
    val select by rememberUpdatedState(icon.onSelect)
    val hold by rememberUpdatedState(onHold)
    Box(
        Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.10f))
            .border(1.5.dp, ring.copy(alpha = ring.alpha * selected), CircleShape)
            .then(slider)
            .then(
                if (!interactive) Modifier else Modifier.pointerInput(icon.key) {
                    detectTapGestures(
                        onLongPress = { hold() },
                        onTap = { select?.let { IslandHaptics.button(context); onInteraction(); it() } },
                    )
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalIslandBitmapFlat provides true,
            LocalIslandIconColor provides ring,
        ) { icon.content(size) }
    }
}

@Composable
private fun OrbButton(iconRes: Int, tint: Color, interactive: Boolean, onClick: () -> Unit) {
    val click by rememberUpdatedState(onClick)
    Box(
        Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.16f))
            .then(if (interactive) Modifier.pointerInput(Unit) { detectTapGestures { click() } } else Modifier),
        contentAlignment = Alignment.Center,
    ) { IslandIcon(iconRes, tint = tint, size = 18.dp) }
}
