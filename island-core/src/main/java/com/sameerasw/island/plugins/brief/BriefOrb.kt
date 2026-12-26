package com.sameerasw.island.plugins.brief

import android.os.SystemClock
import kotlinx.coroutines.Job
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sameerasw.island.R
import com.sameerasw.island.model.IslandShade
import com.sameerasw.island.model.ShadeEntry
import com.sameerasw.island.plugins.brief.search.claimDrag
import com.sameerasw.island.ui.IslandHaptics
import com.sameerasw.island.ui.IslandLayoutSpec
import com.sameerasw.island.ui.IslandOrb
import com.sameerasw.island.ui.IslandTextStyles
import com.sameerasw.island.ui.OrbForm
import com.sameerasw.island.ui.OrbStripReach
import com.sameerasw.island.ui.OrbStripTop
import com.sameerasw.island.ui.edgeAwareDrag
import com.sameerasw.island.ui.components.islandAccent
import com.sameerasw.island.ui.islandTextColor
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.launch

private val Gap = 6.dp
private val DotsRoom = 12.dp
private const val WINDOW_ROWS = 60
private const val WIDTH_STEPS = 18
private const val PAGE_TURN = 0.22f
// The page moves less than the finger, so it takes a deliberate swipe
private const val PAGE_TRAVEL = 1.35f
private val FlickDistance = 32.dp
private const val FLICK_DP_PER_MS = 0.7f

internal const val ORB_NOTICES = -1
internal const val ORB_HOME = 0
internal const val ORB_EVENTS = 1

// Where a swipe over the open ball ends up: a short drag falls back, and there is nothing past the outer pages
internal fun orbPageAfter(from: Int, draggedShare: Float, pages: IntRange, flicked: Boolean = false): Int =
    (if (abs(draggedShare) < PAGE_TURN && !flicked) from else from - sign(draggedShare).toInt()).coerceIn(pages.first, pages.last)

private fun Density.stripPx(spec: IslandLayoutSpec) = if (spec.stripRoom > 0.dp) OrbStripReach.toPx() * spec.carouselScale else 0f

private fun Density.bottomPx(spec: IslandLayoutSpec, dots: Boolean): Float {
    val height = spec.orbHeight.toPx()
    return height - (if (spec.stripRoom > 0.dp) stripPx(spec) else height * 0.06f) - spec.expandedBottomPadding.toPx() - (if (dots) DotsRoom.toPx() else 0f)
}

// Text grows with the ball up to its usual size
@Composable
private fun OrbScaled(spec: IslandLayoutSpec, content: @Composable () -> Unit) {
    val base = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(base.density * (spec.orbWidth / 330.dp).coerceIn(0.72f, 1f), base.fontScale), content = content)
}

// The open ball: clock and whatever is running in the middle, notifications to the left, calendar to the right
@Composable
internal fun BriefOrb(
    spec: IslandLayoutSpec,
    page: Animatable<Float, AnimationVector1D>,
    busy: Boolean,
    clock: @Composable (Float?) -> Unit,
    status: @Composable () -> Unit,
    running: @Composable () -> Unit,
    notices: (@Composable () -> Unit)?,
    events: (@Composable () -> Unit)?,
    onInteraction: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pages = (if (notices != null) ORB_NOTICES else ORB_HOME)..(if (events != null) ORB_EVENTS else ORB_HOME)
    val dots = pages.first != pages.last
    val turning = Modifier.pointerInput(pages) {
        awaitEachGesture {
            var from = 0
            var base = page.value
            var began = 0L
            var moved = 0f
            val released = claimDrag(
                accept = { dots && abs(it.x) > abs(it.y) * 1.3f },
                onClaim = {
                    // Read now, not when the last swipe ended: the page had not been given its new target yet back then
                    from = page.targetValue.roundToInt()
                    // Picks the page up where it is, also while it is still settling
                    base = page.value
                    began = SystemClock.uptimeMillis()
                    onInteraction()
                },
            ) { total ->
                moved = sign(total.x) * (abs(total.x) - viewConfiguration.touchSlop).coerceAtLeast(0f)
                val wanted = base - moved / (size.width * PAGE_TRAVEL)
                val inside = wanted.coerceIn(maxOf(pages.first, from - 1).toFloat(), minOf(pages.last, from + 1).toFloat())
                scope.launch { page.snapTo(inside + (wanted - inside) * 0.15f) }
            } ?: return@awaitEachGesture
            val speed = abs(moved).toDp().value / (SystemClock.uptimeMillis() - began).coerceAtLeast(1L)
            val flicked = abs(moved) > FlickDistance.toPx() && speed > FLICK_DP_PER_MS
            val to = if (released) orbPageAfter(from, moved / (size.width * PAGE_TRAVEL), pages, flicked) else from
            if (to != from) IslandHaptics.button(context)
            scope.launch { page.animateTo(to.toFloat(), spring(1f, 320f)) }
        }
    }
    Box(Modifier.size(spec.orbWidth, spec.orbHeight).then(turning)) {
        OrbPage(ORB_HOME, page) {
            AnimatedContent(busy, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "orbHome") { shown ->
                if (shown) OrbBusy(spec, dots, clock, status, running) else OrbIdle(spec, dots, clock, status)
            }
        }
        if (notices != null) OrbPage(ORB_NOTICES, page) { OrbList(spec, dots, content = notices) }
        if (events != null) OrbPage(ORB_EVENTS, page) { OrbList(spec, dots, content = events) }
        if (dots) {
            val top = with(LocalDensity.current) { (bottomPx(spec, true) + spec.expandedBottomPadding.toPx() * 0.5f).toDp() }
            Row(
                Modifier.align(Alignment.TopCenter).offset(y = top + 4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                pages.forEach { index ->
                    Box(
                        Modifier
                            .size(5.dp)
                            .graphicsLayer { alpha = 1f - 0.7f * abs(page.value - index).coerceIn(0f, 1f) }
                            .background(Color.White, CircleShape),
                    )
                }
            }
        }
    }
}

@Composable
private fun OrbPage(index: Int, page: Animatable<Float, AnimationVector1D>, content: @Composable () -> Unit) {
    val near by remember { derivedStateOf { abs(page.value - index) < 0.99f } }
    if (!near) return
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val away = index - page.value
            translationX = away * size.width * 0.8f
            alpha = (1f - abs(away) * 1.4f).coerceIn(0f, 1f)
            scaleX = 1f - 0.15f * abs(away)
            scaleY = scaleX
        },
    ) { content() }
}

// Nothing running: a big clock with the small things under it
@Composable
private fun OrbIdle(spec: IslandLayoutSpec, dots: Boolean, clock: @Composable (Float?) -> Unit, status: @Composable () -> Unit) {
    val density = LocalDensity.current
    val bottom = with(density) { spec.orbHeight - bottomPx(spec, dots).toDp() }
    Box(
        Modifier.fillMaxSize().padding(top = spec.compactHeight * 0.7f + spec.expandedTopPadding, bottom = bottom.coerceAtLeast(0.dp)),
        contentAlignment = Alignment.Center,
    ) {
        OrbScaled(spec) {
            Column(
                Modifier.width(with(density) { (spec.orbWidth * 0.74f - spec.expandedPadding).toPx() }.let { with(LocalDensity.current) { it.toDp() } }),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                clock((spec.orbHeight.value * 0.3f).coerceIn(56f, 92f))
                Spacer(Modifier.height(8.dp))
                status()
            }
        }
    }
}

// Something running: clock and status in the middle of the space either side of the camera, cards below
@Composable
private fun OrbBusy(
    spec: IslandLayoutSpec,
    dots: Boolean,
    clock: @Composable (Float?) -> Unit,
    status: @Composable () -> Unit,
    running: @Composable () -> Unit,
) {
    val base = LocalDensity.current
    val form = remember(spec, base) { spec.orbForm(base) }
    var headerEnd by remember { mutableFloatStateOf(0f) }
    Layout(
        contents = listOf<@Composable () -> Unit>(
            { OrbScaled(spec) { Box { clock(null) } } },
            { OrbScaled(spec) { Box { status() } } },
            { OrbList(spec, dots, top = { headerEnd }, content = running) },
        ),
    ) { (left, right, list), _ ->
        val ball = Size(spec.orbWidth.toPx(), spec.orbHeight.toPx())
        val gap = Gap.toPx()
        val centred = spec.growDirection == 0
        val start = spec.expandedTopPadding.toPx() + if (centred) maxOf(ball.height * 0.11f, spec.compactHeight.toPx() * 0.5f) else spec.compactHeight.toPx()
        // Both sides get the same space, measured where the ball is narrowest beside them, and sit in its middle
        val camera = if (centred) spec.cameraSlotWidth.toPx() / 2f else gap
        val wall = orbHalfRoom(form, ball, start + gap * 1.5f, spec.expandedPadding.toPx() + gap, 0f, ball.height)
        val space = Constraints(maxWidth = (wall - camera).roundToInt().coerceAtLeast(1))
        val clockBox = left.first().measure(space)
        val statusBox = right.first().measure(space)
        val height = maxOf(clockBox.height, statusBox.height)
        headerEnd = start + height + gap
        val width = ball.width.roundToInt()
        val cards = list.first().measure(Constraints.fixed(width, ball.height.roundToInt()))
        layout(width, ball.height.roundToInt()) {
            val off = (camera + wall) / 2f
            cards.place(0, 0)
            clockBox.place((ball.width / 2f - off - clockBox.width / 2f).roundToInt(), (start + (height - clockBox.height) / 2f).roundToInt())
            statusBox.place((ball.width / 2f + off - statusBox.width / 2f).roundToInt(), (start + (height - statusBox.height) / 2f).roundToInt())
        }
    }
}

// App search: the field stays put under the camera, the apps scroll below it
@Composable
internal fun BriefOrbSearch(spec: IslandLayoutSpec, field: @Composable () -> Unit, results: @Composable () -> Unit) {
    val base = LocalDensity.current
    val form = remember(spec, base) { spec.orbForm(base) }
    var fieldEnd by remember { mutableFloatStateOf(0f) }
    Layout(
        contents = listOf<@Composable () -> Unit>(
            { OrbScaled(spec) { Box(propagateMinConstraints = true) { field() } } },
            { OrbList(spec, dots = false, top = { fieldEnd }, centred = false, content = results) },
        ),
    ) { (bar, list), _ ->
        val ball = Size(spec.orbWidth.toPx(), spec.orbHeight.toPx())
        val gap = Gap.toPx()
        val start = spec.compactHeight.toPx() + spec.expandedTopPadding.toPx()
        // Its round ends reach a little into the narrower part above
        val half = orbHalfRoom(form, ball, start + gap, spec.expandedPadding.toPx(), 0f, ball.height)
        val barBox = bar.first().measure(Constraints.fixedWidth((half * 2f).roundToInt().coerceAtLeast(1)))
        fieldEnd = start + barBox.height + gap
        val width = ball.width.roundToInt()
        val height = ball.height.roundToInt()
        val apps = list.first().measure(Constraints.fixed(width, height))
        layout(width, height) {
            apps.place(0, 0)
            barBox.place((width - barBox.width) / 2, start.roundToInt())
        }
    }
}

// The widest cards that still leave the needed height: half their width, and from where to where the ball has room for them
internal fun orbWindow(from: Float, to: Float, round: Float, needed: Float, halfRoom: (Float) -> Float): Triple<Float, Float, Float> {
    val rows = (0..WINDOW_ROWS).map { from + (to - from) * it / WINDOW_ROWS }
    // Cards have round corners, so what counts is a little inside their edges
    val upper = rows.map { halfRoom(minOf(it + round, to)) }
    val lower = rows.map { halfRoom(maxOf(it - round, from)) }
    val widest = maxOf(upper.max(), lower.max())
    var best = Triple(widest, from, from)
    for (step in 0..WIDTH_STEPS) {
        val half = widest * (1f - 0.45f * step / WIDTH_STEPS)
        val top = upper.indexOfFirst { it >= half }
        val bottom = lower.indexOfLast { it >= half }
        if (top < 0 || bottom <= top) continue
        if (rows[bottom] - rows[top] > best.third - best.second) best = Triple(half, rows[top], rows[bottom])
        if (rows[bottom] - rows[top] >= minOf(needed, (to - from) * 0.75f)) break
    }
    return best
}

// All cards share one width and stay in the part of the ball that has room for it. The rest is reached by scrolling.
@Composable
private fun OrbList(spec: IslandLayoutSpec, dots: Boolean, top: (() -> Float)? = null, centred: Boolean = true, content: @Composable () -> Unit) {
    val base = LocalDensity.current
    val form = remember(spec, base) { spec.orbForm(base) }
    var scroll by remember { mutableFloatStateOf(0f) }
    var maxScroll by remember { mutableFloatStateOf(0f) }
    val motion = rememberCoroutineScope()
    val decay = rememberSplineBasedDecay<Float>()
    var fling by remember { mutableStateOf<Job?>(null) }
    // Height of the last pass, which decides how wide the cards can be
    var tall by remember { mutableFloatStateOf(0f) }
    var window by remember { mutableStateOf(0f to 1f) }
    fun Density.from() = top?.invoke() ?: (spec.compactHeight.toPx() + spec.expandedTopPadding.toPx())
    fun Density.to() = bottomPx(spec, dots).coerceAtLeast(from() + 1f)
    Layout(
        content = { OrbScaled(spec, content) },
        modifier = Modifier
            .fillMaxSize()
            .edgeAwareDrag(
                canGoBack = { scroll > 0f },
                canGoOn = { scroll < maxScroll },
                onPress = { (fling?.isActive == true).also { fling?.cancel() } },
                onFling = { velocity ->
                    fling = motion.launch {
                        var last = 0f
                        AnimationState(0f, -velocity).animateDecay(decay) {
                            val next = scroll + value - last
                            last = value
                            scroll = next.coerceIn(0f, maxScroll)
                            if (scroll != next) cancelAnimation()
                        }
                    }
                },
            ) { scroll = (scroll - it).coerceIn(0f, maxScroll) }
            .graphicsLayer { compositingStrategy = if (maxScroll > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
            .drawWithContent {
                drawContent()
                if (maxScroll <= 0f) return@drawWithContent
                // Long and eased, so cards sink into the dark around the camera instead of being cut off
                val fog = minOf(40.dp.toPx(), (window.second - window.first) * 0.4f)
                val low = minOf(24.dp.toPx(), (window.second - window.first) * 0.3f)
                val above = (scroll / (fog * 0.35f)).coerceIn(0f, 1f)
                val below = ((maxScroll - scroll) / (low * 0.5f)).coerceIn(0f, 1f)
                // Both edges bend with the ball: the upper one like its top, the lower one like the row of icons
                val bend = size.width * 1.5f
                fun mist(centre: Float, depth: Float, amount: Float) {
                    val stops = (0..6).map { step ->
                        val far = step / 6f
                        (1f - depth / bend * (1f - far)) to Color.Black.copy(alpha = 1f - amount * far * far * (3f - 2f * far))
                    }
                    drawRect(Brush.radialGradient(*stops.toTypedArray(), center = Offset(size.width / 2f, centre), radius = bend), blendMode = BlendMode.DstIn)
                }
                mist(window.first + bend, fog, above)
                mist(window.second - bend, low, below)
            },
    ) { measurables, constraints ->
        val ball = Size(spec.orbWidth.toPx(), spec.orbHeight.toPx())
        val padding = spec.expandedPadding.toPx()
        val strip = stripPx(spec)
        val stripTop = if (strip > 0f) OrbStripTop.floatValue * ball.height else ball.height
        val gap = Gap.toPx()
        val (half, from, to) = orbWindow(from(), to(), 14.dp.toPx(), tall) { orbHalfRoom(form, ball, it, padding, strip, stripTop) }
        window = from to to
        val width = Constraints.fixedWidth((half * 2f).roundToInt().coerceAtLeast(1))
        val cards = measurables.map { it.measure(width) }
        val total = cards.sumOf { it.height } + gap * (cards.size - 1).coerceAtLeast(0)
        tall = total
        maxScroll = (total - (to - from)).coerceAtLeast(0f)
        if (scroll > maxScroll) scroll = maxScroll
        // A few cards sit in the middle of the space instead of hanging from the top
        val lift = if (centred) ((to - from - total) / 2f).coerceAtLeast(0f) else 0f
        layout(constraints.maxWidth, constraints.maxHeight) {
            var at = from - scroll + lift
            cards.forEach { card ->
                // Out of sight cards are left out, so they cannot be tapped through the clock or the icons
                if (at + card.height > from && at < to) card.place((constraints.maxWidth - card.width) / 2, at.roundToInt())
                at += card.height + gap
            }
        }
    }
}

@Composable
internal fun OrbHint(text: String) {
    Text(text, style = IslandTextStyles.body, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

// The notifications of the tray, one card each
@Composable
internal fun OrbNotices(onOpen: (String) -> Unit) {
    DisposableEffect(Unit) {
        IslandShade.watch(true)
        onDispose { IslandShade.watch(false) }
    }
    val entries = IslandShade.groups.flatMap { it.entries }
    if (entries.isEmpty()) OrbHint(stringResource(R.string.island_orb_no_notifications))
    entries.forEach { entry -> key(entry.key) { OrbNotice(entry) { onOpen(entry.key) } } }
}

// Swiping towards the middle page turns the page, swiping the other way clears the notification
@Composable
private fun OrbNotice(entry: ShadeEntry, onOpen: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    val dismissible by rememberUpdatedState(entry.dismissible)
    Row(
        Modifier
            .fillMaxWidth()
            .pointerInput(entry.key) {
                awaitEachGesture {
                    var pulled = 0f
                    val released = claimDrag(accept = { dismissible && it.x > abs(it.y) }, onClaim = {}) { total ->
                        pulled = total.x.coerceAtLeast(0f)
                        scope.launch { shift.snapTo(pulled) }
                    } ?: return@awaitEachGesture
                    scope.launch {
                        if (released && pulled > size.width * 0.4f) {
                            IslandHaptics.swipeDetach(context)
                            shift.animateTo(size.width.toFloat(), spring(1f, 900f))
                            IslandShade.host?.dismiss(entry.key)
                        }
                        shift.animateTo(0f, spring(0.7f, 420f))
                    }
                }
            }
            .graphicsLayer {
                translationX = shift.value
                alpha = 1f - (shift.value / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
            }
            .clip(RoundedCornerShape(28.dp))
            .background(briefCardColor(entry.accent ?: islandAccent()))
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        entry.icon(36.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp)) {
            Text(entry.title, style = IslandTextStyles.body.copy(color = islandTextColor(), fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.message.ifBlank { entry.appName }.replace('\n', ' '), style = IslandTextStyles.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// Room to either side of the middle at a height in the ball. From the height the outer icons reach up to, they take their share.
internal fun orbHalfRoom(form: OrbForm, size: Size, y: Float, padding: Float, strip: Float, stripTop: Float): Float {
    val taken = ((y - stripTop) / (strip * 0.4f).coerceAtLeast(1f)).coerceIn(0f, 1f) * strip
    val inner = Size(size.width - taken * 2f, size.height - taken * 2f)
    val half = form.halfWidth(inner, y - taken) * (if (inner.minDimension > 0f) 1f else 0f)
    return (half - padding).coerceAtLeast(0f)
}

// Pages without a layout of their own for the ball are shrunk into it
@Composable
internal fun BriefOrbPage(spec: IslandLayoutSpec, content: @Composable () -> Unit) {
    if (!spec.orb) return content()
    Box(
        with(IslandOrb) { Modifier.fitInOrb(spec.orbWidth, spec.orbHeight, spec.stripRoom > 0.dp) }.width(spec.expandedWidth).heightIn(max = 380.dp),
        propagateMinConstraints = true,
    ) { content() }
}
