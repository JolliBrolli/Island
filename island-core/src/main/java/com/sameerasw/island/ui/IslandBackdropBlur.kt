package com.sameerasw.island.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.flow.MutableStateFlow
import org.lsposed.hiddenapibypass.HiddenApiBypass
import kotlin.math.roundToInt

private val BLUR_CLASSES = arrayOf(
    "Landroid/view/View;->getViewRootImpl",
    "Landroid/view/ViewRootImpl;",
    "Lcom/android/internal/graphics/drawable/BackgroundBlurDrawable;",
)

internal object IslandBackdropBlurSupport {
    enum class Status { Available, UnsupportedOs, WindowBlurDisabled, ApiUnavailable }

    val available: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val layerState = MutableStateFlow<Boolean?>(null)
    var layerWorked: Boolean? by layerState::value

    val apiPresent: Boolean by lazy {
        try {
            HiddenApiBypass.addHiddenApiExemptions(*BLUR_CLASSES)
            Class.forName("android.view.ViewRootImpl").getMethod("createBackgroundBlurDrawable")
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun windowBlurEnabled(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            runCatching { context.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled }.getOrDefault(true)

    fun status(context: Context, windowBlurEnabled: Boolean = windowBlurEnabled(context)): Status = when {
        !available -> Status.UnsupportedOs
        !apiPresent -> Status.ApiUnavailable
        !windowBlurEnabled -> Status.WindowBlurDisabled
        else -> Status.Available
    }
}

private class BackdropBlurView(context: Context) : View(context) {
    private val blurs = ArrayList<Drawable>()
    private var failed = false
    private val setRadius by lazy { blurs[0].javaClass.getMethod("setBlurRadius", Int::class.javaPrimitiveType) }
    private val setCorner by lazy { blurs[0].javaClass.getMethod("setCornerRadius", Float::class.javaPrimitiveType) }
    private val setCorners by lazy {
        val f = Float::class.javaPrimitiveType
        runCatching { blurs[0].javaClass.getMethod("setCornerRadius", f, f, f, f) }.getOrNull()
    }

    init {
        setWillNotDraw(false)
    }

    private fun ensureBlurs(count: Int): Boolean {
        if (blurs.size >= count) return true
        if (failed) return false
        if (!IslandBackdropBlurSupport.apiPresent) {
            failed = true
            IslandBackdropBlurSupport.layerWorked = false
            return false
        }
        try {
            val root = View::class.java.getMethod("getViewRootImpl").invoke(this) ?: return false
            val create = root.javaClass.getMethod("createBackgroundBlurDrawable")
            while (blurs.size < count) blurs.add(create.invoke(root) as Drawable)
        } catch (_: Throwable) {
            failed = true
        }
        IslandBackdropBlurSupport.layerWorked = !failed
        return !failed
    }

    // The system only blurs rounded rectangles, any other shape comes as several overlapping ones
    fun update(frames: List<IslandVisualFrame>, maxRadius: Float) {
        if (!ensureBlurs(frames.size)) return
        try {
            blurs.forEachIndexed { index, blur ->
                val frame = frames.getOrNull(index)
                val b = frame?.bounds
                val visible = frame != null && b != null && frame.alpha > 0f && b.width > 0f && b.height > 0f
                setRadius.invoke(blur, if (visible) maxRadius.roundToInt() else 0)
                blur.alpha = if (visible) 255 else 0
                if (frame == null || b == null) return@forEachIndexed
                val corners = setCorners
                if (corners != null && frame.bottomCornerRadius != frame.cornerRadius) {
                    corners.invoke(blur, frame.cornerRadius, frame.cornerRadius, frame.bottomCornerRadius, frame.bottomCornerRadius)
                } else {
                    setCorner.invoke(blur, frame.cornerRadius)
                }
                blur.setBounds(b.left.roundToInt(), b.top.roundToInt(), b.right.roundToInt(), b.bottom.roundToInt())
            }
        } catch (_: Throwable) {
            IslandBackdropBlurSupport.layerWorked = false
            blurs.clear()
            failed = true
            return
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        blurs.forEach {
            try {
                setRadius.invoke(it, 0)
            } catch (_: Throwable) {
            }
        }
        blurs.clear()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        blurs.forEach { it.draw(canvas) }
    }
}

@Composable
internal fun IslandBackdropBlur(
    frame: () -> IslandVisualFrame,
    radiusPx: Float,
    modifier: Modifier = Modifier,
    radiusScale: () -> Float = { 1f },
    split: (IslandVisualFrame) -> List<IslandVisualFrame> = { listOf(it) },
) {
    if (!IslandBackdropBlurSupport.available) return
    val holder = remember { arrayOfNulls<BackdropBlurView>(1) }
    Box(modifier.drawBehind { holder[0]?.update(split(frame()), radiusPx * radiusScale()) }) {
        AndroidView(
            factory = { BackdropBlurView(it).also { v -> holder[0] = v } },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
