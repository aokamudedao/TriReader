package com.triread.app.ui.shelf

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as GraphicsCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.SuccessResult
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.ShelfBook
import com.triread.app.domain.model.SourceId
import com.triread.app.ui.components.GlassCard
import com.triread.app.ui.components.LocalPerfConfig
import com.triread.app.ui.components.visual
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * Milestone 4 · 3D bookshelf ported from mikufoxxx/Wenku8_Flutter's ArchiveFileCarousel
 * (archive_wave.dart / archive_shelf_geometry.dart / archive_scroll_simulation.dart).
 *
 * Everything is drawn into a single Canvas from one scroll/focus float: no nested LazyRow,
 * no per-item graphicsLayer, no per-frame recomposition. Scroll position is the single clock.
 */
internal object ShelfGeometry {
    const val DEPTH_X = 0.66f
    const val DEPTH_Y = -0.30f
    const val ROW_STEP = 2.5f
    const val RADIUS = 1.48f
    const val MAX_VIEWPORT_WIDTH = 520f

    fun spineFor(widthDp: Float): Float = (widthDp * 0.043f).coerceIn(14f, 18f)
    fun pitchFor(widthDp: Float): Float = spineFor(widthDp) + 11f
    fun coverFor(widthDp: Float): Float = (widthDp * 0.32f).coerceIn(100f, 128f)
    fun bodyHeight(cover: Float): Float = (cover - 20f) * 166f / 118f + 54f
    fun footprint(spine: Float, cover: Float): Float = spine + cover * DEPTH_X
    fun pullDistance(cover: Float): Float = cover * 0.84f
    fun baseY(cover: Float, height: Float): Float = (height * 0.48f + 4f).coerceAtLeast(92f)
    fun rowHeight(cover: Float, height: Float): Float = baseY(cover, height) + height + 26f

    fun railY(distance: Float): Float {
        val d = distance.coerceIn(-7f, 7f)
        return d * ROW_STEP + d * d * 0.45f
    }

    fun origin(cover: Float, height: Float, weight: Float): Offset {
        val pull = pullDistance(cover) * weight * (1.24f - 0.24f * weight)
        val lift = weight * weight * (3f - 2f * weight)
        return Offset(
            -pull * DEPTH_X,
            baseY(cover, height) - pull * DEPTH_Y - height * 0.60f * lift,
        )
    }

    fun weight(distance: Float): Float {
        val d = abs(distance)
        if (d >= RADIUS) return 0f
        val value = cos(d / RADIUS * (Math.PI / 2.0)).toFloat()
        return value * value
    }
}

/**
 * Port of ArchiveScrollSimulation: momentum first, a book detent last. Both phases share
 * position and velocity so release never restarts from zero.
 */
internal class ShelfFling(
    private val position: Float,
    velocity: Float,
    private val minimumVelocity: Float = 0.6f,
) {
    private val dragRate = 4.4f
    private val omega = 12f
    val target: Float
    private val release: Float
    private val coastDuration: Float
    private val handoffPosition: Float
    private val handoffVelocity: Float
    private val landingDuration: Float

    init {
        val speed = abs(velocity)
        val directional = speed >= minimumVelocity
        release = if (directional) velocity else 0f
        var dest = (position + release / dragRate).roundToInt().toFloat()
        if (directional && (dest - position) * sign(release) < speed / omega) {
            val runway = position + release / omega
            dest = if (release > 0f) ceil(runway) else floor(runway)
        }
        target = dest
        val handoffSpeed = 4f
        coastDuration = if (speed > handoffSpeed && directional) ln(speed / handoffSpeed) / dragRate else 0f
        handoffPosition = if (coastDuration > 0f) {
            position + release * (1f - exp(-dragRate * coastDuration)) / dragRate
        } else {
            position
        }
        handoffVelocity = if (coastDuration > 0f) release * exp(-dragRate * coastDuration) else release
        val delta = target - handoffPosition
        landingDuration = if (directional && abs(handoffVelocity) > 0.0001f && delta != 0f) {
            3f * delta / handoffVelocity
        } else {
            0f
        }
    }

    fun valueAt(seconds: Float): Float {
        if (landingDuration <= 0f) {
            // Critically damped spring from rest (stiffness omega^2, damping 2*omega).
            val a = position - target
            return target + (a + omega * a * seconds) * exp(-omega * seconds)
        }
        if (seconds < coastDuration) {
            return position + release * (1f - exp(-dragRate * seconds)) / dragRate
        }
        val remaining = (1f - (seconds - coastDuration) / landingDuration).coerceIn(0f, 1f)
        return target - (target - handoffPosition) * remaining * remaining * remaining
    }

    fun isDone(seconds: Float): Boolean {
        if (landingDuration <= 0f) {
            if (abs(target - position) < 0.001f) return true
            val remaining = abs(position - target) * (1f + omega * seconds) * exp(-omega * seconds)
            return remaining < 0.002f || seconds > 1.2f
        }
        return seconds >= coastDuration + landingDuration
    }
}

/** Single source of truth for focus; all drawing derives from [logicalFocus]. */
internal class ShelfPose(initialCount: Int, initialFocus: Float = 0f) {
    var count: Int = initialCount
    var repeatFill: Boolean = true
    var edgeSlots: Int = 15
    var widthDp: Float = 360f
    var logicalFocus by mutableFloatStateOf(initialFocus)

    val focus: Float
        get() = when {
            count < 2 -> 0f
            repeatFill -> edgeSlots.toFloat() + floorMod(logicalFocus, count)
            else -> logicalFocus
        }

    fun configure(count: Int, widthDp: Float, edgeSlots: Int) {
        if (this.count != count) {
            this.count = count
            logicalFocus = 0f
        }
        this.widthDp = widthDp
        this.edgeSlots = edgeSlots
    }

    fun move(next: Float, allowWrap: Boolean = repeatFill) {
        if (count < 2) {
            if (logicalFocus != 0f) logicalFocus = 0f
            return
        }
        val value = if (allowWrap) next else next.coerceIn(0f, (count - 1).toFloat())
        if (abs(value - logicalFocus) > 0.00001f) logicalFocus = value
    }

    fun bookIndex(slot: Int): Int = when {
        count < 2 -> 0
        repeatFill -> floorModInt(slot - edgeSlots, count)
        else -> slot.coerceIn(0, count - 1)
    }

    fun logicalLane(slot: Int): Int = when {
        count < 2 -> 0
        repeatFill -> floor(logicalFocus / count).toInt() * count + slot - edgeSlots
        else -> slot.coerceIn(0, count - 1)
    }

    private fun floorMod(value: Float, modulus: Int): Float {
        val m = modulus.toFloat()
        return ((value % m) + m) % m
    }

    private fun floorModInt(value: Int, modulus: Int): Int {
        val m = value % modulus
        return if (m < 0) m + modulus else m
    }
}

internal fun archiveSpineRuns(title: String): List<String> {
    val runs = mutableListOf<String>()
    val latin = StringBuilder()
    fun flush() {
        val text = latin.toString().trim()
        if (text.isNotEmpty()) runs += text
        latin.clear()
    }
    title.forEach { ch ->
        if (ch.code in 0x20..0x7e) {
            latin.append(ch)
        } else {
            flush()
            runs += ch.toString()
        }
    }
    flush()
    return runs
}

private fun isAsciiRun(text: String): Boolean = text.isNotEmpty() && text.all { it.code in 0x20..0x7e }

private fun String.fileCode(): String {
    val tail = takeLast(4).padStart(4, '0')
    return "WK-$tail"
}

private class ShelfMotion {
    var job: Job? = null
    fun cancel() {
        job?.cancel()
        job = null
    }
}

private class ShelfMetrics(
    val widthDp: Float,
    val spine: Float,
    val pitch: Float,
    val cover: Float,
    val bodyHeight: Float,
    val rowHeight: Float,
    val footprint: Float,
    val pull: Float,
    val baseY: Float,
    val edgeSlots: Int,
    val reach: Int,
)

private fun metricsFor(widthDp: Float): ShelfMetrics {
    val spine = ShelfGeometry.spineFor(widthDp)
    val pitch = ShelfGeometry.pitchFor(widthDp)
    val cover = ShelfGeometry.coverFor(widthDp)
    val height = ShelfGeometry.bodyHeight(cover)
    val footprint = ShelfGeometry.footprint(spine, cover)
    val pull = ShelfGeometry.pullDistance(cover)
    val edge = (
        (widthDp / 2f + footprint + pull * ShelfGeometry.DEPTH_X) / pitch
        ).toInt() + 3
    return ShelfMetrics(
        widthDp = widthDp,
        spine = spine,
        pitch = pitch,
        cover = cover,
        bodyHeight = height,
        rowHeight = ShelfGeometry.rowHeight(cover, height),
        footprint = footprint,
        pull = pull,
        baseY = ShelfGeometry.baseY(cover, height),
        edgeSlots = edge,
        reach = ceil(widthDp / 2f / pitch + footprint / pitch + pull * ShelfGeometry.DEPTH_X / pitch).toInt() + 2,
    )
}

private data class ShelfColors(
    val dark: Boolean,
    val milk: Color,
    val spineBase: Color,
    val capTop: Color,
    val capBottom: Color,
    val capStroke: Color,
    val floorInk: Color,
    val ink: Color,
    val muted: Color,
    val code: Color,
    val darkSurface: Color,
    val darkRaised: Color,
)

@Composable
private fun rememberShelfColors(): ShelfColors {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.45f
    val scheme = MaterialTheme.colorScheme
    return remember(dark, scheme.onSurface, scheme.onSurfaceVariant) {
        if (dark) {
            ShelfColors(
                dark = true,
                milk = Color(0xFF242424),
                spineBase = Color(0xFF2D2D2D),
                capTop = Color(0xFF3A3A3A),
                capBottom = Color(0xFF2D2D2D),
                capStroke = Color(0xFFF6F6F6).copy(alpha = 0.24f),
                floorInk = Color(0xFFF6F6F6),
                ink = Color(0xFFF2F2F2),
                muted = Color(0xFFB7B7B7),
                code = Color(0xFFB7B7B7),
                darkSurface = Color(0xFF242424),
                darkRaised = Color(0xFF2D2D2D),
            )
        } else {
            ShelfColors(
                dark = false,
                milk = Color(0xFFFEFDF8),
                spineBase = Color(0xFFF2F0E9),
                capTop = Color(0xFFE3DFD3),
                capBottom = Color(0xFFFEFDF8),
                capStroke = Color(0xFF9A927F).copy(alpha = 0.24f),
                floorInk = Color(0xFF8A806B),
                ink = Color(0xFF23262E),
                muted = Color(0xFF7A7A72),
                code = scheme.onSurfaceVariant,
                darkSurface = Color(0xFF242424),
                darkRaised = Color(0xFF2D2D2D),
            )
        }
    }
}

/**
 * Offscreen face cache + native drawing resources, mirroring the reference's
 * RepaintBoundary-per-volume: spine/cover faces are rasterised once per book and then
 * blitted with a reused android.graphics.Paint/Matrix through the native canvas.
 */
/**
 * 进程级共享、按字节预算淘汰的 3D 纹理缓存池。
 * 切走标签或离开书架组合后纹理依然保留，返回时直接 blit 已生成纹理，不再重画书脊文字；
 * 清理时只移除引用不立即 recycle，避免正在绘制中的帧访问已回收 Bitmap 而崩溃。
 */
/** 纯 Kotlin、按字节预算淘汰的线程安全 LRU（单张超过预算不缓存）。 */
internal class ByteBudgetLru<K, V>(
    private val sizeOf: (V) -> Long,
) {
    private var maxBytes: Long = 48L * 1024L * 1024L
    private val map = LinkedHashMap<K, V>(64, 0.75f, true)
    private var currentBytes: Long = 0L

    @get:Synchronized
    val cachedCount: Int get() = map.size

    @get:Synchronized
    val usedBytes: Long get() = currentBytes

    @Synchronized
    fun updateBudgetBytes(bytes: Long) {
        maxBytes = bytes.coerceAtLeast(1L)
        trimLocked()
    }

    @Synchronized
    fun get(key: K): V? = map[key]

    @Synchronized
    fun put(key: K, value: V) {
        val bytes = sizeOf(value).coerceAtLeast(0L)
        if (bytes > maxBytes) return
        val old = map.put(key, value)
        if (old != null) currentBytes -= sizeOf(old).coerceAtLeast(0L)
        currentBytes += bytes
        trimLocked()
    }

    private fun trimLocked() {
        val it = map.entries.iterator()
        while (currentBytes > maxBytes && it.hasNext()) {
            val entry = it.next()
            currentBytes -= sizeOf(entry.value).coerceAtLeast(0L)
            it.remove()
        }
    }

    @Synchronized
    fun clear() {
        map.clear()
        currentBytes = 0L
    }
}

internal object ShelfTexturePool {
    private val lru = ByteBudgetLru<String, Bitmap> { it.byteCount.toLong() }

    val cachedCount: Int get() = lru.cachedCount
    val usedBytes: Long get() = lru.usedBytes

    fun updateBudgetMb(mb: Int) {
        lru.updateBudgetBytes(mb.coerceIn(8, 256) * 1024L * 1024L)
    }

    fun get(key: String): Bitmap? = lru.get(key)

    fun put(key: String, bitmap: Bitmap) = lru.put(key, bitmap)

    fun clear() = lru.clear()
}

private val shelfBakeDispatcher = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "trireader-shelf-bake").apply { isDaemon = true }
}.asCoroutineDispatcher()

private class ShelfRenderer(
    private val px: Float,
    private val metrics: ShelfMetrics,
    private val colors: ShelfColors,
) {
    // CanvasDrawScope 内部 drawContext 不可跨线程共享：后台预烘焙会把 canvas 重置为 EmptyCanvas，
    // 若主线程 draw 帧同时复用同一实例就会抛 EmptyCanvas.save() 闪退。按线程隔离实例。
    private val scopeByThread = object : ThreadLocal<CanvasDrawScope>() {
        override fun initialValue(): CanvasDrawScope = CanvasDrawScope()
    }
    private val codeStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 9.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.35.sp,
        fontWeight = FontWeight.Medium,
        color = colors.code,
    )
    private val titleStyle = TextStyle(
        fontSize = 9.sp,
        lineHeight = 9.8.sp,
        fontWeight = FontWeight.SemiBold,
        color = colors.ink,
    )

    val bitmapPaint: Paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { isAntiAlias = false }
    private val strokeFlags = Paint.ANTI_ALIAS_FLAG

    private val spineW = metrics.spine * px
    private val coverW = metrics.cover * px
    private val heightPx = metrics.bodyHeight * px
    private val depthX = coverW * ShelfGeometry.DEPTH_X
    private val depthY = coverW * ShelfGeometry.DEPTH_Y

    // Vector shapes and shaders are built once per geometry/theme, not per frame.
    private val capPath: android.graphics.Path = android.graphics.Path().apply {
        moveTo(0f, 0f)
        lineTo(spineW, spineW * 0.10f)
        lineTo(spineW + depthX, spineW * 0.10f + depthY)
        lineTo(depthX, depthY)
        close()
    }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = android.graphics.LinearGradient(
            0f,
            0f,
            spineW + depthX,
            depthY,
            colors.capTop.toArgb(),
            colors.capBottom.toArgb(),
            android.graphics.Shader.TileMode.CLAMP,
        )
    }
    private val capStrokePaint = Paint(strokeFlags).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.4f * px
        color = colors.capStroke.toArgb()
    }
    private val floorPath: android.graphics.Path = android.graphics.Path().apply {
        val front = spineW
        val frontY = 1.4f * px
        val tail = 10f * px
        moveTo(0f, 0f)
        lineTo(front, frontY)
        lineTo(front + depthX, frontY + depthY)
        lineTo(depthX, depthY)
        lineTo(depthX - tail, depthY + tail)
        lineTo(-tail, tail)
        close()
    }
    private val floorRect = android.graphics.RectF()
    private val floorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        floorPath.computeBounds(floorRect, true)
        shader = android.graphics.LinearGradient(
            floorRect.right,
            floorRect.top,
            floorRect.left,
            floorRect.bottom,
            intArrayOf(
                colors.floorInk.copy(alpha = 0.10f).toArgb(),
                colors.floorInk.copy(alpha = 0f).toArgb(),
            ),
            null,
            android.graphics.Shader.TileMode.CLAMP,
        )
    }

    private val spineMatrix = android.graphics.Matrix()
    private val coverMatrix = android.graphics.Matrix()
    private val matrixValues = FloatArray(9)

    // native Paint（含共享 Shader）与矩阵在主线程 draw 帧和后台纹理合成间共用，用一把细粒度锁保护单次绘制指令。
    private val nativeDrawLock = Any()

    fun drawFloor(native: android.graphics.Canvas, x: Float, y: Float) {
        synchronized(nativeDrawLock) {
            val save = native.save()
            native.translate(x, y)
            native.drawPath(floorPath, floorPaint)
            native.restoreToCount(save)
        }
    }

    fun drawCap(native: android.graphics.Canvas, x: Float, y: Float) {
        synchronized(nativeDrawLock) {
            val save = native.save()
            native.translate(x, y)
            native.drawPath(capPath, capPaint)
            native.drawPath(capPath, capStrokePaint)
            native.restoreToCount(save)
        }
    }

    fun drawSpine(native: android.graphics.Canvas, bitmap: Bitmap, x: Float, y: Float) {
        synchronized(nativeDrawLock) {
            // x' = x + ox, y' = 0.10x + y + oy
            matrixValues[0] = 1f; matrixValues[1] = 0f; matrixValues[2] = x
            matrixValues[3] = 0.10f; matrixValues[4] = 1f; matrixValues[5] = y
            matrixValues[6] = 0f; matrixValues[7] = 0f; matrixValues[8] = 1f
            spineMatrix.setValues(matrixValues)
            native.drawBitmap(bitmap, spineMatrix, bitmapPaint)
        }
    }

    fun drawCover(native: android.graphics.Canvas, bitmap: Bitmap, x: Float, y: Float) {
        synchronized(nativeDrawLock) {
            // x' = 0.66x + ox + spine, y' = -0.30x + y + oy + 0.10*spine
            matrixValues[0] = ShelfGeometry.DEPTH_X; matrixValues[1] = 0f; matrixValues[2] = x + spineW
            matrixValues[3] = ShelfGeometry.DEPTH_Y; matrixValues[4] = 1f; matrixValues[5] = y + spineW * 0.10f
            matrixValues[6] = 0f; matrixValues[7] = 0f; matrixValues[8] = 1f
            coverMatrix.setValues(matrixValues)
            native.drawBitmap(bitmap, coverMatrix, bitmapPaint)
        }
    }

    private fun getOrRender(
        key: String,
        widthPx: Int,
        heightPx: Int,
        density: Density,
        layoutDirection: LayoutDirection,
        cacheResult: Boolean = true,
        block: DrawScope.() -> Unit,
    ): Bitmap {
        // 不缓存的临时位图绝不返回池内共享实例（调用方随后会 recycle 它）。
        if (cacheResult) ShelfTexturePool.get(key)?.let { return it }
        // createBitmap(w, h, config) 产出的本身就是不可变 Bitmap，无需再拷贝一份。
        val rendered = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = GraphicsCanvas(rendered.asImageBitmap())
        scopeByThread.get().draw(density, layoutDirection, canvas, Size(widthPx.toFloat(), heightPx.toFloat()), block)
        if (cacheResult) ShelfTexturePool.put(key, rendered)
        return rendered
    }

    fun spine(
        book: ShelfBook,
        number: Int,
        runs: List<String>,
        textMeasurer: TextMeasurer,
        density: Density,
        layoutDirection: LayoutDirection,
        cacheResult: Boolean = true,
    ): Bitmap {
        val key = "s|${book.canonical}|$number|${metrics.spine}|${metrics.bodyHeight}|${colors.dark}"
        return getOrRender(
            key = key,
            cacheResult = cacheResult,
            widthPx = ceil(metrics.spine * px).toInt().coerceAtLeast(1),
            heightPx = ceil(metrics.bodyHeight * px).toInt().coerceAtLeast(1),
            density = density,
            layoutDirection = layoutDirection,
        ) {
            drawSpineFace(
                number = number,
                titleRuns = runs,
                textMeasurer = textMeasurer,
                codeStyle = codeStyle,
                titleStyle = titleStyle,
                colors = colors,
                px = px,
                spineW = metrics.spine * px,
                heightPx = metrics.bodyHeight * px,
                source = book.key.source,
            )
        }
    }

    fun cover(
        book: ShelfBook,
        number: Int,
        coverBitmap: ImageBitmap?,
        textMeasurer: TextMeasurer,
        density: Density,
        layoutDirection: LayoutDirection,
        cacheResult: Boolean = true,
    ): Bitmap {
        val coverTag = coverBitmap?.let { System.identityHashCode(it).toString() } ?: "none"
        val key = "c|${book.canonical}|$number|${metrics.cover}|${metrics.bodyHeight}|${colors.dark}|$coverTag"
        return getOrRender(
            key = key,
            cacheResult = cacheResult,
            widthPx = ceil(metrics.cover * px).toInt().coerceAtLeast(1),
            heightPx = ceil(metrics.bodyHeight * px).toInt().coerceAtLeast(1),
            density = density,
            layoutDirection = layoutDirection,
        ) {
            drawCoverFace(
                book = book,
                number = number,
                coverBitmap = coverBitmap,
                textMeasurer = textMeasurer,
                codeStyle = codeStyle,
                colors = colors,
                px = px,
                coverW = metrics.cover * px,
                coverH = metrics.bodyHeight * px,
            )
        }
    }

    /**
     * Resting (weight == 0) volumes combine cap + spine + cover into one immutable texture:
     * one translated blit per frame instead of two vector fills and two transformed bitmaps.
     */
    fun restVolume(
        book: ShelfBook,
        number: Int,
        runs: List<String>,
        coverBitmap: ImageBitmap?,
        textMeasurer: TextMeasurer,
        density: Density,
        layoutDirection: LayoutDirection,
    ): Bitmap {
        val coverTag = coverBitmap?.let { System.identityHashCode(it).toString() } ?: "none"
        val key = "r|${book.canonical}|$number|${metrics.spine}|${metrics.cover}|${metrics.bodyHeight}|${colors.dark}|$coverTag"
        ShelfTexturePool.get(key)?.let { return it }
        val marginX = 10f * px
        val w = ceil(marginX + spineW + depthX).toInt().coerceAtLeast(1) + 1
        val h = ceil(heightPx + 10f * px - depthY).toInt().coerceAtLeast(1) + 1
        val rendered = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val native = android.graphics.Canvas(rendered)
        native.translate(marginX, -depthY)
            // 合成用的一次性书脊/封面不放入缓存池（池里只保留最终 restVolume，节省约一半内存预算）；
        // 软件 Canvas.drawBitmap 是同步拷贝像素，绘制完成后可立即回收临时位图。
        val spineBitmap = spine(book, number, runs, textMeasurer, density, layoutDirection, cacheResult = false)
        val coverFace = cover(book, number, coverBitmap, textMeasurer, density, layoutDirection, cacheResult = false)
        drawFloor(native, 0f, heightPx)
        drawCap(native, 0f, 0f)
        drawSpine(native, spineBitmap, 0f, 0f)
        drawCover(native, coverFace, 0f, 0f)
        spineBitmap.recycle()
        coverFace.recycle()
        ShelfTexturePool.put(key, rendered)
        return rendered
    }

    fun drawRest(native: android.graphics.Canvas, bitmap: Bitmap, x: Float, y: Float) {
        synchronized(nativeDrawLock) {
            matrixValues[0] = 1f; matrixValues[1] = 0f; matrixValues[2] = x - 10f * px
            matrixValues[3] = 0f; matrixValues[4] = 1f; matrixValues[5] = y + depthY
            matrixValues[6] = 0f; matrixValues[7] = 0f; matrixValues[8] = 1f
            spineMatrix.setValues(matrixValues)
            native.drawBitmap(bitmap, spineMatrix, bitmapPaint)
        }
    }

    // 以下为 draw pass 专用的只读缓存查询（绝不现场光栅化文字或创建 Bitmap，保证主线程绘制零重活）。
    fun peekRest(book: ShelfBook, number: Int, coverBitmap: ImageBitmap?): Bitmap? {
        val prefix = "r|${book.canonical}|$number|${metrics.spine}|${metrics.cover}|${metrics.bodyHeight}|${colors.dark}|"
        val coverTag = coverBitmap?.let { System.identityHashCode(it).toString() } ?: "none"
        return ShelfTexturePool.get(prefix + coverTag)
            ?: (if (coverBitmap != null) ShelfTexturePool.get(prefix + "none") else null)
    }

    fun peekSpine(book: ShelfBook, number: Int): Bitmap? {
        val key = "s|${book.canonical}|$number|${metrics.spine}|${metrics.bodyHeight}|${colors.dark}"
        return ShelfTexturePool.get(key)
    }

    fun hasRest(book: ShelfBook, number: Int, coverBitmap: ImageBitmap?): Boolean {
        val prefix = "r|${book.canonical}|$number|${metrics.spine}|${metrics.cover}|${metrics.bodyHeight}|${colors.dark}|"
        val coverTag = coverBitmap?.let { System.identityHashCode(it).toString() } ?: "none"
        return ShelfTexturePool.get(prefix + coverTag) != null
    }

    fun hasSpine(book: ShelfBook, number: Int): Boolean {
        val key = "s|${book.canonical}|$number|${metrics.spine}|${metrics.bodyHeight}|${colors.dark}"
        return ShelfTexturePool.get(key) != null
    }

    fun hasCover(book: ShelfBook, number: Int, coverBitmap: ImageBitmap?): Boolean {
        val prefix = "c|${book.canonical}|$number|${metrics.cover}|${metrics.bodyHeight}|${colors.dark}|"
        val coverTag = coverBitmap?.let { System.identityHashCode(it).toString() } ?: "none"
        return ShelfTexturePool.get(prefix + coverTag) != null
    }

    fun peekCover(book: ShelfBook, number: Int, coverBitmap: ImageBitmap?): Bitmap? {
        val prefix = "c|${book.canonical}|$number|${metrics.cover}|${metrics.bodyHeight}|${colors.dark}|"
        val coverTag = coverBitmap?.let { System.identityHashCode(it).toString() } ?: "none"
        return ShelfTexturePool.get(prefix + coverTag)
            ?: (if (coverBitmap != null) ShelfTexturePool.get(prefix + "none") else null)
    }
}

@Composable
internal fun ArchiveShelf(
    books: List<ShelfBook>,
    onBookClick: (BookKey) -> Unit,
    onContinue: (ShelfBook) -> Unit,
    modifier: Modifier = Modifier,
    initialFocus: Float = 0f,
    onFocusSaved: (Float) -> Unit = {},
) {
    if (books.isEmpty()) return
    val density = LocalDensity.current
    val colors = rememberShelfColors()
    val scope = rememberCoroutineScope()
    val motion = remember { ShelfMotion() }
    val latestClick by rememberUpdatedState(onBookClick)
    val latestFocusSaved by rememberUpdatedState(onFocusSaved)
    val pose = remember { ShelfPose(books.size, initialFocus) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { latestFocusSaved(pose.logicalFocus) }
    }
    val spineRuns = remember(books) { books.map { archiveSpineRuns(it.title) } }

    val activeIndex by remember(books) {
        derivedStateOf {
            val size = books.size
            if (size == 0) 0 else Math.floorMod(pose.logicalFocus.roundToInt(), size)
        }
    }
    val activeBook = books.getOrNull(activeIndex.coerceIn(0, books.lastIndex)) ?: books.first()
    val perfConfig = LocalPerfConfig.current
    val coverCache = rememberShelfCoverBitmaps(books, activeIndex)
    val covers = coverCache.map

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val widthDp = if (maxWidth.value.isFinite()) minOf(maxWidth.value, ShelfGeometry.MAX_VIEWPORT_WIDTH) else 320f
        val metrics = remember(widthDp) { metricsFor(widthDp) }
        SideEffect {
            pose.configure(count = books.size, widthDp = widthDp, edgeSlots = metrics.edgeSlots)
            ShelfTexturePool.updateBudgetMb(perfConfig.shelfCacheMb)
        }
        val pitchPx = with(density) { metrics.pitch.dp.toPx() }
        val listKey = remember(books) { books.map { it.canonical } }
        val faces = remember(metrics, colors) {
            ShelfRenderer(density.density, metrics, colors)
        }
        val layoutDirection = LocalLayoutDirection.current
        val fontFamilyResolver = LocalFontFamilyResolver.current
        // 后台烘焙专用 TextMeasurer（只在单线程 bakeDispatcher 上串行使用，不与 draw 帧共享内部缓存）。
        val bakeTextMeasurer = remember(fontFamilyResolver, density, layoutDirection) {
            TextMeasurer(fontFamilyResolver, density, layoutDirection, cacheSize = 256)
        }
        val bakeVersion = remember { androidx.compose.runtime.mutableIntStateOf(0) }
        val coverBatch = coverCache.version.intValue
        val currentIndexState = androidx.compose.runtime.rememberUpdatedState(activeIndex)

        // 持续跟随焦点的后台预烘焙：滑到哪里就补齐哪里，只烘缓存中缺失的纹理；
        // 只在真正生成了新纹理时刷新画布，并以最短间隔节流，绝不打断滑动手势帧。
        LaunchedEffect(listKey, faces, coverBatch, metrics.reach) {
            if (books.isEmpty()) return@LaunchedEffect
            val snapshotBooks = books
            val snapshotRuns = spineRuns
            withContext(shelfBakeDispatcher) {
                val size = snapshotBooks.size
                val preheatRadius = 26
                val movingRadius = 4
                while (true) {
                    ensureActive()
                    val center = Math.floorMod(currentIndexState.value, size)
                    // 按离当前焦点由近到远收集窗口内缺失纹理的任务
                    val orderedOffsets = ArrayList<Int>((preheatRadius * 2) + 1)
                    orderedOffsets.add(0)
                    for (r in 1..preheatRadius) { orderedOffsets.add(r); orderedOffsets.add(-r) }

                    var bakedThisRound = 0
                    var lastNotifyMs = 0L
                    for (offset in orderedOffsets) {
                        ensureActive()
                        // 每完成一批后若用户焦点已大幅移动，优先切换到新中心
                        if ((offset and 7) == 0) {
                            val nowCenter = Math.floorMod(currentIndexState.value, size)
                            if (kotlin.math.abs(nowCenter - center) > movingRadius + 4 && kotlin.math.abs(nowCenter - center) < size / 2) {
                                break
                            }
                        }
                        val index = Math.floorMod(center + offset, size)
                        val book = snapshotBooks[index]
                        val runs = snapshotRuns.getOrElse(index) { archiveSpineRuns(book.title) }
                        val coverImg = book.coverUrl?.let { coverCache.map[it] }

                        var created = false
                        if (!faces.hasRest(book, index + 1, coverImg)) {
                            faces.restVolume(book, index + 1, runs, coverImg, bakeTextMeasurer, density, layoutDirection)
                            created = true
                        }
                        if (kotlin.math.abs(offset) <= movingRadius) {
                            if (!faces.hasSpine(book, index + 1)) {
                                faces.spine(book, index + 1, runs, bakeTextMeasurer, density, layoutDirection)
                                created = true
                            }
                            if (!faces.hasCover(book, index + 1, coverImg)) {
                                faces.cover(book, index + 1, coverImg, bakeTextMeasurer, density, layoutDirection)
                                created = true
                            }
                        }
                        if (created) {
                            bakedThisRound++
                            val nowMs = System.currentTimeMillis()
                            if (bakedThisRound == 1 || nowMs - lastNotifyMs >= 140L) {
                                lastNotifyMs = nowMs
                                withContext(Dispatchers.Main.immediate) { bakeVersion.intValue += 1 }
                            }
                        }
                    }
                    if (bakedThisRound > 0) {
                        withContext(Dispatchers.Main.immediate) { bakeVersion.intValue += 1 }
                    } else {
                        // 当前窗口纹理齐全时轻休眠，不消耗 CPU 也不触发任何重绘。
                        kotlinx.coroutines.delay(140)
                    }
                }
            }
        }

        GlassCard(contentPadding = PaddingValues(0.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "3D 书架",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val index = activeIndex
                Text(
                    text = "‹",
                    modifier = Modifier
                        .clickable(enabled = books.size > 1) {
                            stepShelf(pose, motion, scope, -1)
                        }
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (books.size > 1) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                )
                Text(
                    text = "${(index + 1).toString().padStart(2, '0')} / ${books.size.toString().padStart(2, '0')}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "›",
                    modifier = Modifier
                        .clickable(enabled = books.size > 1) {
                            stepShelf(pose, motion, scope, 1)
                        }
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (books.size > 1) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                )
            }

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Canvas(
                    modifier = Modifier
                        .width(widthDp.dp)
                        .height(metrics.rowHeight.dp)
                        // Own hardware layer: scroll frames only re-record this canvas and
                        // never invalidate the surrounding glass cards / blurred backdrop.
                        .graphicsLayer { clip = true }
                        .pointerInput(listKey, pitchPx, metrics) {
                            detectTapGestures { tap ->
                                val hit = hitTestSlot(tap, pose, metrics, density.density)
                                if (hit != null) {
                                    val distance = abs(hit - pose.focus)
                                    val settled = abs(pose.logicalFocus - pose.logicalFocus.roundToInt()) < 0.05f
                                    if (distance < 0.05f && settled && pose.focus.roundToInt() == hit) {
                                        motion.cancel()
                                        latestClick(books[pose.bookIndex(hit)].key)
                                    } else {
                                        animateToLane(pose, pose.logicalLane(hit), motion, scope)
                                    }
                                }
                            }
                        }
                        .pointerInput(listKey, pitchPx, metrics) {
                            val tracker = VelocityTracker()
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    motion.cancel()
                                    tracker.resetTracking()
                                },
                                onDragCancel = {
                                    launchFling(pose, motion, scope, 0f)
                                },
                                onDragEnd = {
                                    val velocity = tracker.calculateVelocity().x
                                    launchFling(pose, motion, scope, -velocity / pitchPx)
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    pose.move(pose.logicalFocus - dragAmount / pitchPx, allowWrap = pose.repeatFill)
                                },
                            )
                        },
                        ) {
                    // 读取烘焙批次版本：后台每完成一批纹理就递增它，触发 Canvas 重绘补齐刚生成好的书脊。
                    bakeVersion.intValue
                    drawShelfScene(
                        pose = pose,
                        books = books,
                        covers = covers,
                        metrics = metrics,
                        colors = colors,
                        faces = faces,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = activeBook.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = activeBook.key.source.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = { onBookClick(activeBook.key) }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                        contentDescription = "详情",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

private fun stepShelf(pose: ShelfPose, motion: ShelfMotion, scope: CoroutineScope, delta: Int) {
    val current = pose.logicalFocus.roundToInt()
    var target = current + delta
    if (!pose.repeatFill) target = target.coerceIn(0, (pose.count - 1).coerceAtLeast(0))
    animateToLane(pose, target, motion, scope)
}

private fun animateToLane(pose: ShelfPose, target: Int, motion: ShelfMotion, scope: CoroutineScope) {
    if (pose.count < 2) return
    val destination = if (pose.repeatFill) target.toFloat() else target.coerceIn(0, pose.count - 1).toFloat()
    val start = pose.logicalFocus
    if (abs(destination - start) < 0.001f) return
    motion.cancel()
    motion.job = scope.launch {
        val easing = CubicBezierEasing(0.2f, 1.06f, 0.35f, 1f)
        val durationNanos = 420_000_000L
        var startTime = 0L
        withFrameNanos { startTime = it }
        while (true) {
            val frame = withFrameNanos { it }
            val fraction = ((frame - startTime).toFloat() / durationNanos).coerceIn(0f, 1f)
            pose.move(start + (destination - start) * easing.transform(fraction), allowWrap = true)
            if (fraction >= 1f) break
        }
        pose.move(destination, allowWrap = true)
    }
}

private fun launchFling(
    pose: ShelfPose,
    motion: ShelfMotion,
    scope: CoroutineScope,
    velocityLanes: Float,
) {
    if (pose.count < 2) return
    motion.cancel()
    val simulation = ShelfFling(pose.logicalFocus, velocityLanes)
    motion.job = scope.launch {
        var startTime = 0L
        withFrameNanos { startTime = it }
        while (true) {
            val frame = withFrameNanos { it }
            val seconds = (frame - startTime).toFloat() / 1_000_000_000f
            pose.move(simulation.valueAt(seconds), allowWrap = pose.repeatFill)
            if (simulation.isDone(seconds)) break
        }
        pose.move(simulation.target, allowWrap = pose.repeatFill)
    }
}

private fun hitTestSlot(
    tap: Offset,
    pose: ShelfPose,
    metrics: ShelfMetrics,
    px: Float,
): Int? {
    val focus = pose.focus
    val centerSlot = focus.roundToInt()
    val reach = metrics.reach
    for (slot in (centerSlot + reach) downTo (centerSlot - reach)) {
        if (pose.count < 2) {
            if (slot != 0) continue
        } else if (!pose.repeatFill && (slot < 0 || slot >= pose.count)) {
            continue
        }
        val rel = slot - focus
        val weight = ShelfGeometry.weight(rel)
        val origin = ShelfGeometry.origin(metrics.cover, metrics.bodyHeight, weight)
        val baseX = (metrics.widthDp / 2f - metrics.footprint / 2f + metrics.pull * ShelfGeometry.DEPTH_X +
            slot * metrics.pitch - focus * metrics.pitch + origin.x) * px
        val baseY = (ShelfGeometry.railY(rel) + origin.y) * px
        val left = baseX
        val top = baseY + metrics.cover * ShelfGeometry.DEPTH_Y * px
        val right = baseX + metrics.footprint * px
        val bottom = baseY + (metrics.bodyHeight + metrics.spine * 0.10f) * px
        if (tap.x in left..right && tap.y in top..bottom) return slot
    }
    return null
}

private fun bakeRest(
    faces: ShelfRenderer,
    book: ShelfBook,
    index: Int,
    runs: List<List<String>>,
    covers: Map<String, ImageBitmap>,
    textMeasurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
) {
    faces.restVolume(
        book = book,
        number = index + 1,
        runs = runs.getOrElse(index) { archiveSpineRuns(book.title) },
        coverBitmap = book.coverUrl?.let { covers[it] },
        textMeasurer = textMeasurer,
        density = density,
        layoutDirection = layoutDirection,
    )
}

private class ShelfCoverCache {
    val map: HashMap<String, ImageBitmap> = HashMap()
    val version = androidx.compose.runtime.mutableIntStateOf(0)
}

@Composable
private fun rememberShelfCoverBitmaps(
    books: List<ShelfBook>,
    activeIndex: Int,
): ShelfCoverCache {
    val context = LocalContext.current
    val coverPx = LocalPerfConfig.current.coverSizePx
    // 用普通 HashMap 存封面位图，避免组合作用域读取 SnapshotStateMap 导致每张图到位都重组整个书架。
    val cache = remember { ShelfCoverCache() }
    val targets = remember(books, activeIndex) {
        if (books.isEmpty()) {
            emptyList()
        } else {
            val size = books.size
            val center = Math.floorMod(activeIndex, size)
            (-10..10).mapNotNull { offset ->
                books[Math.floorMod(center + offset, size)].coverUrl?.takeIf { it.isNotBlank() }
            }.distinct()
        }
    }
    LaunchedEffect(targets, coverPx) {
        val missing = targets.filter { cache.map[it] == null }
        val loaded = kotlinx.coroutines.coroutineScope {
            missing.chunked(6).flatMap { chunk ->
                chunk.map { url ->
                    async(Dispatchers.IO) {
                        runCatching {
                            val loader = SingletonImageLoader.get(context)
                            val request = ImageRequest.Builder(context)
                                .data(url)
                                .size(coverPx)
                                .crossfade(false)
                                .build()
                            val result = loader.execute(request)
                            val image = (result as? SuccessResult)?.image as? BitmapImage ?: return@runCatching null
                            val raw = image.bitmap
                            val software = if (raw.config == Bitmap.Config.HARDWARE) {
                                raw.copy(Bitmap.Config.ARGB_8888, false)
                            } else {
                                raw
                            }
                            software?.asImageBitmap()?.let { url to it }
                        }.getOrNull()
                    }
                }.mapNotNull { it.await() }
            }.toMap()
        }
        // 所有加载与清理一次性落盘，整批最多递增一次版本，杜绝频繁触发预烘焙与重绘。
        var changed = false
        if (loaded.isNotEmpty()) {
            cache.map.putAll(loaded)
            changed = true
        }
        if (cache.map.size > 80) {
            val keepUrls = targets.toSet()
            val centerBook = books.getOrNull(activeIndex.coerceIn(0, (books.size - 1).coerceAtLeast(0)))?.coverUrl
            val toRemove = cache.map.keys
                .filter { it !in keepUrls && it != centerBook }
                .take(cache.map.size - 80)
            toRemove.forEach { cache.map.remove(it) }
            if (toRemove.isNotEmpty()) changed = true
        }
        if (changed) cache.version.intValue += 1
    }
    return cache
}

private fun DrawScope.drawShelfScene(
    pose: ShelfPose,
    books: List<ShelfBook>,
    covers: Map<String, ImageBitmap>,
    metrics: ShelfMetrics,
    colors: ShelfColors,
    faces: ShelfRenderer,
) {
    val px = density
    val count = books.size
    if (count == 0) return
    val focus = pose.focus
    val centerSlot = focus.roundToInt()
    val halfWidth = metrics.widthDp / 2f
    val reach = metrics.reach
    val startDp = halfWidth - metrics.footprint / 2f + metrics.pull * ShelfGeometry.DEPTH_X

    data class SlotInfo(
        val slot: Int,
        val rel: Float,
        val weight: Float,
        val volumeX: Float,
        val volumeY: Float,
        val origin: Offset,
    )

    val visible = ArrayList<SlotInfo>(reach * 2 + 1)
    for (slot in (centerSlot - reach)..(centerSlot + reach)) {
        if (count < 2) {
            if (slot != 0) continue
        } else if (!pose.repeatFill && (slot < 0 || slot >= count)) {
            continue
        }
        val rel = slot - focus
        val weight = ShelfGeometry.weight(rel)
        val origin = ShelfGeometry.origin(metrics.cover, metrics.bodyHeight, weight)
        val volumeX = startDp + rel * metrics.pitch
        // Exact projected horizontal bounds: only draw volumes that intersect the viewport.
        val left = volumeX + origin.x
        if (left > metrics.widthDp || left + metrics.footprint < 0f) continue
        visible += SlotInfo(
            slot = slot,
            rel = rel,
            weight = weight,
            volumeX = volumeX,
            volumeY = ShelfGeometry.railY(rel),
            origin = origin,
        )
    }

    val native = drawContext.canvas.nativeCanvas

    // Pass 1: floor shadows for moving volumes only; resting volumes bake theirs.
    for (info in visible) {
        if (info.weight <= 0.0001f) continue
        faces.drawFloor(
            native,
            info.volumeX * px,
            (info.volumeY + metrics.baseY + metrics.bodyHeight) * px,
        )
    }

    // Pass 2: volumes in fixed slot order. 主线程只 blit 已烘焙纹理；未命中画纯色占位，后台烘焙完成后自动刷新。
    for (info in visible) {
        val bookIndex = pose.bookIndex(info.slot)
        val book = books[bookIndex]
        val ox = (info.volumeX + info.origin.x) * px
        val oy = (info.volumeY + info.origin.y) * px
        val coverImage = book.coverUrl?.let { covers[it] }
        val spineW = metrics.spine * px
        if (info.weight <= 0.0001f) {
            val rest = faces.peekRest(book, bookIndex + 1, coverImage)
            if (rest != null) {
                faces.drawRest(native, rest, ox, oy)
            } else {
                drawRect(
                    color = colors.spineBase,
                    topLeft = Offset(ox, oy),
                    size = Size(metrics.footprint * px * 0.65f, metrics.bodyHeight * px),
                )
            }
            continue
        }
        val spineBitmap = faces.peekSpine(book, bookIndex + 1)
        val coverBitmap = faces.peekCover(book, bookIndex + 1, coverImage)
        faces.drawCap(native, ox, oy)
        if (spineBitmap != null && coverBitmap != null) {
            faces.drawSpine(native, spineBitmap, ox, oy)
            faces.drawCover(native, coverBitmap, ox, oy)
        } else {
            // 缓存尚未就绪时退回绘制已合成的整书纹理，避免空白块。
            val rest = faces.peekRest(book, bookIndex + 1, coverImage)
            if (rest != null) faces.drawRest(native, rest, ox, oy)
            else drawRect(color = colors.spineBase, topLeft = Offset(ox, oy), size = Size(spineW, metrics.bodyHeight * px))
        }
    }
}

private fun DrawScope.drawSpineFace(
    number: Int,
    titleRuns: List<String>,
    textMeasurer: TextMeasurer,
    codeStyle: TextStyle,
    titleStyle: TextStyle,
    colors: ShelfColors,
    px: Float,
    spineW: Float,
    heightPx: Float,
    source: SourceId,
) {
    drawRect(color = colors.spineBase, topLeft = Offset.Zero, size = Size(spineW, heightPx))
    val numberLayout = textMeasurer.measure(
        text = number.toString().padStart(2, '0'),
        style = codeStyle,
        maxLines = 1,
        softWrap = false,
    )
    drawText(numberLayout, topLeft = Offset((spineW - numberLayout.size.width) / 2f, 9f * px))

    val dotColor = source.dotColor()
    drawCircle(color = dotColor, radius = 3f * px, center = Offset(spineW / 2f, heightPx - 12f * px))

    val runs = titleRuns.take(7)
    val overflow = titleRuns.size > 7
    if (runs.isEmpty()) return
    val measured = runs.map { run ->
        run to textMeasurer.measure(text = run, style = titleStyle, maxLines = 1, softWrap = false)
    }
    val ellipsisLayout = if (overflow) {
        textMeasurer.measure(text = "…", style = titleStyle, maxLines = 1, softWrap = false)
    } else {
        null
    }
    val gap = 1.5f * px
    var total = 0f
    measured.forEach { (run, layout) ->
        total += if (isAsciiRun(run)) layout.size.width.toFloat() else layout.size.height.toFloat()
        total += gap
    }
    ellipsisLayout?.let { total += it.size.height + gap }
    val top = 9f * px + numberLayout.size.height + 10f * px
    val bottom = heightPx - 10f * px - 6f * px - 6f * px
    val available = (bottom - top).coerceAtLeast(1f)
    val scale = if (total > available) available / total else 1f
    val centerY = (top + bottom) / 2f
    drawContext.canvas.save()
    if (scale < 1f) {
        val cx = spineW / 2f
        drawContext.canvas.translate(cx, centerY)
        drawContext.canvas.scale(scale, scale)
        drawContext.canvas.translate(-cx, -centerY)
    }
    var y = top
    measured.forEach { (run, layout) ->
        if (isAsciiRun(run)) {
            val textWidth = layout.size.width
            val cx = spineW / 2f
            drawContext.canvas.save()
            drawContext.canvas.rotate(90f)
            drawText(layout, topLeft = Offset(y, -(cx + layout.size.height / 2f)))
            drawContext.canvas.restore()
            y += textWidth + gap
        } else {
            drawText(layout, topLeft = Offset((spineW - layout.size.width) / 2f, y))
            y += layout.size.height + gap
        }
    }
    ellipsisLayout?.let { layout ->
        drawText(layout, topLeft = Offset((spineW - layout.size.width) / 2f, y))
    }
    drawContext.canvas.restore()
}

private fun DrawScope.drawCoverFace(
    book: ShelfBook,
    number: Int,
    coverBitmap: ImageBitmap?,
    textMeasurer: TextMeasurer,
    codeStyle: TextStyle,
    colors: ShelfColors,
    px: Float,
    coverW: Float,
    coverH: Float,
) {
    drawRect(color = colors.milk, topLeft = Offset.Zero, size = Size(coverW, coverH))
    val padH = 10f * px
    val padTop = 9f * px
    val padBottom = 8f * px
    val numberLayout = textMeasurer.measure(
        text = "NO.${number.toString().padStart(3, '0')}",
        style = codeStyle,
        maxLines = 1,
        softWrap = false,
    )
    drawText(numberLayout, topLeft = Offset(padH, padTop))
    val visual = book.key.source.visual()
    val badgeStyle = codeStyle.copy(color = visual.content)
    val badgeLayout = textMeasurer.measure(
        text = visual.label,
        style = badgeStyle,
        maxLines = 1,
        softWrap = false,
    )
    drawText(badgeLayout, topLeft = Offset(coverW - padH - badgeLayout.size.width, padTop))

    val innerLeft = padH
    val innerTop = padTop + maxOf(numberLayout.size.height, badgeLayout.size.height).toFloat() + 7f * px
    val innerW = coverW - 2f * padH
    val innerH = innerW * 166f / 118f

    if (coverBitmap != null) {
        drawImage(
            image = coverBitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(coverBitmap.width, coverBitmap.height),
            dstOffset = IntOffset(innerLeft.toInt(), innerTop.toInt()),
            dstSize = IntSize(innerW.toInt().coerceAtLeast(1), innerH.toInt().coerceAtLeast(1)),
            filterQuality = FilterQuality.Medium,
        )
    } else {
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(visual.container, visual.container.darken(0.12f))),
            topLeft = Offset(innerLeft, innerTop),
            size = Size(innerW, innerH),
            cornerRadius = CornerRadius(3f * px, 3f * px),
        )
        val pad = 7f * px
        val labelLayout = textMeasurer.measure(
            text = visual.label,
            style = TextStyle(
                fontSize = 8.sp,
                lineHeight = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = visual.content.copy(alpha = 0.78f),
            ),
            maxLines = 1,
            softWrap = false,
        )
        drawText(labelLayout, topLeft = Offset(innerLeft + pad, innerTop + pad))
        val titleStyle = TextStyle(
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Bold,
            color = visual.content,
        )
        val titleLayout = textMeasurer.measure(
            text = book.title,
            style = titleStyle,
            overflow = TextOverflow.Ellipsis,
            maxLines = 4,
            constraints = Constraints(maxWidth = (innerW - pad * 2f).toInt().coerceAtLeast(1)),
        )
        val authorLayout = if (book.author.isNotBlank()) {
            textMeasurer.measure(
                text = book.author,
                style = TextStyle(
                    fontSize = 8.sp,
                    lineHeight = 10.sp,
                    color = visual.content.copy(alpha = 0.72f),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = (innerW - pad * 2f).toInt().coerceAtLeast(1)),
            )
        } else {
            null
        }
        val authorH = authorLayout?.size?.height ?: 0
        val titleTop = innerTop + innerH - pad - authorH - (if (authorLayout != null) 3f * px else 0f) - titleLayout.size.height
        drawText(titleLayout, topLeft = Offset(innerLeft + pad, titleTop.coerceAtLeast(innerTop + pad + labelLayout.size.height + 6f * px)))
        authorLayout?.let {
            drawText(it, topLeft = Offset(innerLeft + pad, innerTop + innerH - pad - it.size.height))
        }
    }

    val fileLayout = textMeasurer.measure(
        text = book.key.bookId.fileCode(),
        style = codeStyle,
        maxLines = 1,
        softWrap = false,
    )
    drawText(fileLayout, topLeft = Offset(padH, coverH - padBottom - fileLayout.size.height))
}

private fun SourceId.dotColor(): Color = when (this) {
    SourceId.ESJ -> Color(0xFF3F63DD)
    SourceId.WENKU8 -> Color(0xFFB8863B)
    SourceId.NOVELIA -> Color(0xFF2E8B6E)
    SourceId.LEGER -> Color(0xFF4CAF50)
    SourceId.LOCAL -> Color(0xFFC9A227)
    SourceId.PLUGIN -> Color(0xFF8E5EA2)
}

private fun Color.darken(amount: Float): Color {
    val f = 1f - amount
    return Color(
        red = red * f,
        green = green * f,
        blue = blue * f,
        alpha = alpha,
    )
}
