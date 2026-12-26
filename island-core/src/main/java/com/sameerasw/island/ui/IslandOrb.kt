package com.sameerasw.island.ui

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sameerasw.island.data.IslandSettings
import org.intellij.lang.annotations.Language
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

// The open card as a glass ball: black round the camera, clear lower down, light gathered in the bowl.
// Everything is shading, nothing behind the island is read.
internal object IslandOrb {
    val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    const val ASPECT = 1.38f
    private const val STEPS = 24
    private const val COVER_STEPS = 64
    private const val COVER_PARTS = 8

    private val shade by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@lazy null
        // Shaders are compiled by the device. One it refuses costs the look, not the island.
        runCatching { OrbShade() }.onFailure { Log.e("IslandOrb", "Shader refused", it) }.getOrNull()
    }

    // The size, roundness and scale settings are made for a wide card, the ball takes about two thirds of that
    fun width(cardWidth: Float, available: Float): Float = (cardWidth * 0.675f).coerceIn(160f, available.coerceAtLeast(160f))

    // 2 is an ellipse, higher is boxier
    fun roundness(cornerSetting: Float): Float = 2.2f + (1f - (cornerSetting / 80f).coerceIn(0f, 1f)) * 3f

    fun fit(width: Int, height: Int, roomWidth: Float, roomHeight: Float): Float =
        if (width <= 0 || height <= 0) 1f else minOf(1f, roomWidth / width, roomHeight / height)

    fun outline(size: Size, form: OrbForm): Outline {
        val path = Path()
        for (step in 0 until STEPS * 4) {
            // Half steps keep each point clear of the axes, so the straight parts of a pill stay straight
            val at = form.point(size, (step + 0.5f) / (STEPS * 4) * 2f * PI.toFloat())
            if (step == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
        }
        path.close()
        return Outline.Generic(path)
    }

    // Rounded rectangles that together cover the ball: a disc as tight as its tightest bend, rolled along the inside
    fun cover(size: Size, form: OrbForm): List<Pair<Size, Float>> {
        val quarter = PI.toFloat() / 2f
        val edge = (1 until COVER_STEPS).map { form.point(size, it / COVER_STEPS.toFloat() * quarter) }
        fun normal(index: Int): Offset {
            val along = edge[index + 1] - edge[index - 1]
            return Offset(along.y, -along.x) / along.getDistance().coerceAtLeast(0.001f)
        }
        val half = size.minDimension / 2f
        val bend = (2 until edge.size - 2).minOf { index ->
            (edge[index + 1] - edge[index - 1]).getDistance() / (normal(index + 1) - normal(index - 1)).getDistance().coerceAtLeast(0.0001f)
        }.coerceIn(1f, half)
        return (0 until COVER_PARTS).map { part ->
            val index = 1 + part * (edge.size - 3) / (COVER_PARTS - 1)
            val centre = edge[index] - normal(index) * bend
            Size((centre.x - size.width / 2f).coerceAtLeast(0f) + bend, (centre.y - size.height / 2f).coerceAtLeast(0f) + bend) to bend
        }
    }

    fun blurFrames(frame: IslandVisualFrame, form: OrbForm): List<IslandVisualFrame> {
        if (frame.bounds.width <= 0f || frame.bounds.height <= 0f) return listOf(frame)
        return cover(frame.bounds.size, form).map { (half, corner) ->
            val centre = frame.bounds.center
            frame.copy(
                bounds = Rect(centre.x - half.width, centre.y - half.height, centre.x + half.width, centre.y + half.height),
                cornerRadius = corner, bottomCornerRadius = corner,
            )
        }
    }

    // Cards are laid out at their usual size and shrunk into the part of the ball below the camera.
    // ponytail: long cards end up small, give them their own orb layout when the look is settled
    fun Modifier.fitInOrb(width: Dp, height: Dp, stripShown: Boolean): Modifier = layout { measurable, _ ->
        val w = width.roundToPx()
        val h = height.roundToPx()
        val child = measurable.measure(Constraints())
        val top = h * 0.19f
        val room = h * (if (stripShown) 0.72f else 0.84f) - top
        val scale = fit(child.width, child.height, w * 0.78f, room)
        layout(w, h) {
            child.placeWithLayer(((w - child.width * scale) / 2f).roundToInt(), (top + (room - child.height * scale) / 2f).roundToInt()) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }

    // Shadow hugging the ball and light falling through it onto the screen below
    fun DrawScope.drawOrbSurroundings(spec: IslandLayoutSpec, flare: Float, glow: Color, shadow: Color, amount: Float) =
        draw(spec, flare, glow, shadow, amount, outside = true)

    fun DrawScope.drawOrb(spec: IslandLayoutSpec, flare: Float, glow: Color) = draw(spec, flare, glow, Color.Black, 1f, outside = false)

    private fun DrawScope.draw(spec: IslandLayoutSpec, flare: Float, glow: Color, shadow: Color, amount: Float, outside: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || amount <= 0f || size.minDimension <= 0f) return
        val shade = shade
        if (shade != null) shade.draw(this, spec, flare, glow, shadow, amount, outside) else if (!outside) drawRect(Color.Black)
    }
}

// How the pill grows into the ball: the same outline is used to clip, to shade and to place the icons
internal class OrbForm(val compactHeight: Float, val orbHeight: Float, val roundness: Float) {
    // 0 for the pill, 1 for the full ball
    private fun growth(height: Float): Float =
        ((height - compactHeight) / (orbHeight - compactHeight).coerceAtLeast(1f)).coerceIn(0f, 1f)

    fun corner(size: Size): Size {
        val pill = size.minDimension / 2f
        val grown = growth(size.height)
        return Size(pill + (size.width / 2f - pill) * grown, pill + (size.height / 2f - pill) * grown)
    }

    fun power(size: Size): Float = 2f + (roundness - 2f) * growth(size.height)

    // How far the edge is from the middle at a height
    fun halfWidth(size: Size, y: Float): Float {
        val corner = corner(size)
        val power = power(size)
        val into = ((abs(y - size.height / 2f) - (size.height / 2f - corner.height)) / corner.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
        return size.width / 2f - corner.width + corner.width * (1f - into.pow(power)).pow(1f / power)
    }

    // Clockwise from the right, the quarter turn is the bottom
    fun point(size: Size, angle: Float): Offset {
        val corner = corner(size)
        val power = 2f / power(size)
        val c = cos(angle)
        val s = sin(angle)
        return Offset(
            (if (c > 0f) size.width - corner.width else corner.width) + corner.width * abs(c).pow(power) * sign(c),
            (if (s > 0f) size.height - corner.height else corner.height) + corner.height * abs(s).pow(power) * sign(s),
        )
    }
}

// The lower edge of the ball moved inward by a fixed gap, measured along its length from the bottom centre
internal class OrbCurve(private val size: Size, form: OrbForm, inset: Float) {
    private val points = ArrayList<Offset>()
    private val lengths = ArrayList<Float>()

    init {
        add(Offset(size.width / 2f, size.height - inset))
        for (step in 0 until STEPS) {
            val angle = (1f - (step + 0.5f) / STEPS) * PI.toFloat() / 2f
            val ahead = form.point(size, angle - 0.01f)
            val behind = form.point(size, angle + 0.01f)
            val length = (ahead - behind).getDistance()
            if (length <= 0f) continue
            val along = (ahead - behind) / length
            val at = form.point(size, angle) + Offset(along.y, -along.x) * inset
            // The inner line would fold back on itself where the edge bends tighter than the gap
            if (at.x > points.last().x && at.y <= points.last().y + 1f) add(at)
        }
    }

    private fun add(point: Offset) {
        lengths.add(if (points.isEmpty()) 0f else lengths.last() + (point - points.last()).getDistance())
        points.add(point)
    }

    // How far icons may climb the side before they leave the lower part of the ball
    val reach: Float = lengths[points.indexOfLast { it.y >= size.height * 0.7f }.coerceAtLeast(0)]

    fun at(distance: Float): Offset {
        val far = abs(distance)
        val next = lengths.indexOfFirst { it >= far }
        val right = when {
            next == 0 -> points[0]
            next < 0 -> points.last()
            else -> {
                val t = (far - lengths[next - 1]) / (lengths[next] - lengths[next - 1]).coerceAtLeast(0.001f)
                points[next - 1] + (points[next] - points[next - 1]) * t
            }
        }
        return if (distance >= 0f) right else Offset(size.width - right.x, right.y)
    }

    private companion object {
        const val STEPS = 48
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class OrbShade {
    private val inner = RuntimeShader(SHAPE_AGSL + INSIDE_AGSL)
    private val outer = RuntimeShader(SHAPE_AGSL + OUTSIDE_AGSL)
    private val paint = Paint()

    // The usual glow, transparency and shadow settings, scaled so a middle setting looks right on the ball
    fun draw(scope: DrawScope, spec: IslandLayoutSpec, flare: Float, glow: Color, shadow: Color, amount: Float, outside: Boolean) = with(scope) {
        val form = spec.orbForm(this)
        val corner = form.corner(size)
        val shader = if (outside) outer else inner
        shader.setFloatUniform("extent", size.width, size.height)
        shader.setFloatUniform("corner", corner.width, corner.height)
        shader.setFloatUniform("roundness", form.power(size))
        shader.setFloatUniform("light", (spec.glowIntensity * 2f).coerceAtMost(2.4f) * flare)
        // A picked colour is used as it is, one that follows the app only tints the light
        val tint = if (spec.glowColor != null) glow else lerp(Color.White, glow, 0.5f)
        shader.setFloatUniform("tint", tint.red, tint.green, tint.blue)
        var margin = 0f
        if (outside) {
            val soft = (0.5f + (spec.shadowBlur + spec.shadowSpread) / 28.dp).coerceIn(0.5f, 2.5f)
            val casts = spec.shadow && spec.shadowWhen != IslandSettings.ISLAND_SHADOW_WHEN_COMPACT
            shader.setFloatUniform("strength", if (casts) spec.shadowOpacity / 0.15f else 0f)
            shader.setFloatUniform("soft", soft)
            shader.setFloatUniform("shadowTint", shadow.red, shadow.green, shadow.blue)
            shader.setFloatUniform("drop", (9.dp + spec.shadowOffsetY).toPx())
            margin = size.height * 0.4f * maxOf(1f, soft)
        } else {
            shader.setFloatUniform("unit", 1.dp.toPx())
            val lens = maxOf(spec.compactHeight / 2, spec.cameraDiameter * 0.75f).toPx()
            val across = when {
                spec.growDirection > 0 -> spec.compactHeight.toPx() / 2f
                spec.growDirection < 0 -> size.width - spec.compactHeight.toPx() / 2f
                else -> size.width / 2f
            }
            shader.setFloatUniform("lens", across, spec.compactHeight.toPx() / 2f)
            shader.setFloatUniform("lensSize", lens)
            shader.setFloatUniform("spreadOut", 0.4f + 0.3f * spec.glowSize)
            shader.setFloatUniform("clearness", ((spec.transparencyIntensity - 0.25f) / 4.75f).coerceIn(0f, 1f))
        }
        paint.shader = shader
        paint.alpha = amount.coerceIn(0f, 1f)
        drawIntoCanvas { it.drawRect(-margin, -margin, size.width + margin, size.height + margin, paint) }
    }
}

@Language("AGSL")
private const val SHAPE_AGSL = """
    uniform float2 extent;
    uniform float2 corner;
    uniform float roundness;
    uniform float light;
    uniform float3 tint;

    // 0 at the centre, 1 on the edge
    float reach(float2 p) {
        float2 q = max(abs(p) - (extent * 0.5 - corner), float2(0.0)) / corner;
        return pow(pow(q.x, roundness) + pow(q.y, roundness), 1.0 / roundness);
    }

    float bell(float v) {
        return exp(-v * v);
    }
"""

// Premultiplied output in both: darkness as alpha, light added on top
@Language("AGSL")
private const val INSIDE_AGSL = """
    uniform float unit;
    uniform float spreadOut;
    uniform float clearness;
    uniform float2 lens;
    uniform float lensSize;

    float crescent(float d, float inward, float outwards) {
        return d < 0.0 ? bell(d / (inward * spreadOut)) : bell(d / outwards);
    }

    half4 main(float2 at) {
        float2 p = at - extent * 0.5;
        float2 n = p / (extent * 0.5);
        float r = min(reach(p), 1.0);

        // Solid only right around the camera, then thinning out like fog. The rest of the top is just a shade darker
        float fog = length((at - lens) / float2(1.6, 1.0)) / lensSize;
        float cap = max(1.0 - smoothstep(0.9, 3.4, fog), 0.38 * (1.0 - smoothstep(-1.0, 0.1, n.y)));
        float veil = 0.12 + 0.70 * (1.0 - clearness) + 0.30 * clearness * smoothstep(0.60, 1.0, r) * (1.0 - smoothstep(-0.2, 0.9, n.y));
        float body = mix(veil, 1.0, cap);

        // Light pooling in the bowl, each colour focused at a slightly different depth
        float2 low = float2(n.x, n.y + 0.16);
        float ring = reach(p + float2(0.0, 0.16 * extent.y * 0.5));
        float ends = bell(atan(n.x, max(low.y, 0.001)) / 0.95) * smoothstep(-0.25, 0.35, n.y);
        float3 glow = float3(crescent(ring - 0.96, 0.22, 0.10), crescent(ring - 0.94, 0.22, 0.11), crescent(ring - 0.89, 0.27, 0.15));
        glow *= float3(0.80, 0.76, 0.96) * tint * ends * light * 0.78;

        // Thin bright rim and a little haze where the glass turns away. None of it near the top, where the camera is
        float depth = (1.0 - r) * extent.y * 0.5 / unit;
        // A hairline melting into a wider sheen, brightest on the two lower shoulders. Even all along it is just a line
        float shoulder = bell((abs(n.x) - 0.62) / 0.34);
        float rim = (0.45 * bell((depth - 0.6) / 0.7) + 0.40 * bell(depth / 4.5)) * smoothstep(-0.35, 0.55, n.y);
        float bent = pow(1.0 - sqrt(max(1.0 - r * r, 0.0)), 3.0);
        glow += float3(1.0, 0.97, 0.95) * (
            rim * (0.22 + 0.55 * shoulder)
            + bent * 0.34 * smoothstep(-0.1, 0.9, n.y));

        glow = clamp(glow, 0.0, 1.0);
        float most = max(glow.r, max(glow.g, glow.b));
        float alpha = max(body + (1.0 - body) * dot(glow, float3(0.3333)), most);
        return half4(half3(glow), half(alpha));
    }
"""

@Language("AGSL")
private const val OUTSIDE_AGSL = """
    uniform float strength;
    uniform float soft;
    uniform float drop;
    uniform float3 shadowTint;

    half4 main(float2 at) {
        float2 p = at - extent * 0.5;
        float r = reach(p);
        if (r < 0.985) return half4(0.0);
        float y = p.y / (extent.y * 0.5);
        // Wide and faint plus tight and dark: one blur alone looks flat. The light is above, so it gathers underneath
        // and nearly vanishes at the top. An even one all the way round looks like an outline
        float under = smoothstep(-1.0, 0.8, y);
        float wide = 0.50 * (0.25 + 0.75 * under) * (1.0 - smoothstep(0.78, 1.0 + 0.50 * soft, reach(p - float2(0.0, 1.6 * drop))));
        float close = 0.28 * (0.15 + 0.85 * under) * (1.0 - smoothstep(0.92, 1.0 + 0.12 * soft, reach(p - float2(0.0, 0.5 * drop))));
        wide = 1.0 - pow(1.0 - wide, strength);
        close = 1.0 - pow(1.0 - close, strength);
        float dark = 1.0 - (1.0 - wide) * (1.0 - close);
        float3 glow = float3(1.0, 0.95, 0.90) * tint * bell(p.x / (extent.x * 0.16)) * bell((r - 1.0) / 0.10) * smoothstep(0.2, 0.9, y) * 0.12 * min(light, 1.6);
        // Only the wide shadow takes a colour, the close one stays black to keep the depth
        glow = min(glow + shadowTint * wide * (1.0 - close), 1.0);
        float alpha = max(dark + (1.0 - dark) * dot(glow, float3(0.3333)), max(glow.r, max(glow.g, glow.b)));
        return half4(half3(glow), half(alpha));
    }
"""
