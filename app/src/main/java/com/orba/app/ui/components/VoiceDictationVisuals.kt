package com.orba.app.ui.components

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

object DictationColors {
    val Background = Color(0xFF1D2733)
    val Text = Color(0xFFF1F3F7)
    val Sub = Color(0x4DF1F3F7)           // rgba(241,243,247,0.3)
    val Label = Color(0xFFA9B6D8)
    val CardBg = Color(0x12FFFFFF)        // rgba(255,255,255,0.07)
    val CardBorder = Color(0x17FFFFFF)    // rgba(255,255,255,0.09)
    val CardHeader = Color(0xFF9AA6C4)
    val CardDot = Color(0xFF8F86FF)
    val CardText = Color(0xFFE8EBF3)
    val ButtonBg = Color(0x14FFFFFF)      // rgba(255,255,255,0.08)
    val SendBg = Color(0xFFF3F5FA)
    val MicBg = Color(0x14FFFFFF)         // rgba(255,255,255,0.08)
    val MicBorder = Color(0x24FFFFFF)     // rgba(255,255,255,0.14)
    val TutorTip = Color(0xFF9BE7B8)
}

object DictationPalettes {
    val Low = listOf(
        Color(0xFFFFB37A),
        Color(0xFFFF9F8A),
        Color(0xFFF7C59A),
        Color(0xFFD79BFF),
        Color(0xFFFFCF9E),
        Color(0xFFFF9FB4)
    )
    val Mid = listOf(
        Color(0xFFA3ACFF),
        Color(0xFF86B2FF),
        Color(0xFFB4D3FF),
        Color(0xFFF4CFA8),
        Color(0xFFD8C6F0),
        Color(0xFFB29DFF)
    )
    val High = listOf(
        Color(0xFF7FE3FF),
        Color(0xFF9FD4FF),
        Color(0xFFC6F2FF),
        Color(0xFF8FB8FF),
        Color(0xFFB8ECFF),
        Color(0xFF86D0FF)
    )

    fun blendPalette(pitch: Float): List<Color> {
        val p = pitch.coerceIn(0f, 1f)
        val wLow = max(0f, 1f - 2f * p)
        val wMid = 1f - abs(2f * p - 1f)
        val wHigh = max(0f, 2f * p - 1f)
        return List(6) { i ->
            val l = Low[i]
            val m = Mid[i]
            val h = High[i]
            Color(
                red = (l.red * wLow + m.red * wMid + h.red * wHigh).coerceIn(0f, 1f),
                green = (l.green * wLow + m.green * wMid + h.green * wHigh).coerceIn(0f, 1f),
                blue = (l.blue * wLow + m.blue * wMid + h.blue * wHigh).coerceIn(0f, 1f),
                alpha = 1f
            )
        }
    }

    fun colorAt(index: Int, pitch: Float): Color {
        val i = ((index % 6) + 6) % 6
        val p = pitch.coerceIn(0f, 1f)
        val wLow = max(0f, 1f - 2f * p)
        val wMid = 1f - abs(2f * p - 1f)
        val wHigh = max(0f, 2f * p - 1f)
        val l = Low[i]
        val m = Mid[i]
        val h = High[i]
        return Color(
            red = (l.red * wLow + m.red * wMid + h.red * wHigh).coerceIn(0f, 1f),
            green = (l.green * wLow + m.green * wMid + h.green * wHigh).coerceIn(0f, 1f),
            blue = (l.blue * wLow + m.blue * wMid + h.blue * wHigh).coerceIn(0f, 1f),
            alpha = 1f
        )
    }
}

/**
 * Pixel-for-pixel native Compose Edge Light:
 * - Wide stroke (0.85 * glowWidth) centered on screen edge (0,0,w,h, rx=cornerRadius),
 *   softened with BlurMaskFilter so half falls outside and glows smoothly inward (~32dp).
 * - Fine 1.5dp edge rim right on the border at opacity 0.9.
 * - 6-color linear gradient slowly rotating around the screen at 0.45 rad/s,
 *   cross-fading Low / Mid / High palettes by voice pitch.
 */
@Composable
fun DictationEdgeLight(
    spin: Float,
    pitch: Float,
    opacity: Float,
    glowWidth: Dp = 32.dp,
    cornerRadius: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val glowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
    }
    val rimPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
    }
    val outerRect = remember { RectF() }
    val innerRect = remember { RectF() }
    val gradientStops = remember { floatArrayOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 1.0f) }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        val alpha = opacity.coerceIn(0f, 1f)
        if (alpha <= 0.005f) return@Canvas

        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@Canvas

        val gwPx = glowWidth.toPx()
        val rPx = cornerRadius.toPx()
        val rimStrokePx = 1.5.dp.toPx()
        val insetPx = 0.75.dp.toPx()

        val palette = DictationPalettes.blendPalette(pitch)
        val intColors = IntArray(6) { idx -> palette[idx].toArgb() }

        val cx = w / 2f
        val cy = h / 2f
        val radius = max(w, h) / 2f
        val cosA = cos(spin)
        val sinA = sin(spin)

        val shader = android.graphics.LinearGradient(
            cx + cosA * radius,
            cy + sinA * radius,
            cx - cosA * radius,
            cy - sinA * radius,
            intColors,
            gradientStops,
            Shader.TileMode.CLAMP
        )

        // Match SVG FeGaussianBlur stdDeviation = 0.22 * glowWidth
        val blurRadius = (gwPx * 0.36f).coerceAtLeast(1f)
        glowPaint.shader = shader
        glowPaint.strokeWidth = gwPx * 0.85f
        glowPaint.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)
        glowPaint.maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)

        rimPaint.shader = shader
        rimPaint.strokeWidth = rimStrokePx
        rimPaint.alpha = (alpha * 0.90f * 255f).roundToInt().coerceIn(0, 255)
        rimPaint.maskFilter = null

        outerRect.set(0f, 0f, w, h)
        innerRect.set(insetPx, insetPx, max(insetPx, w - insetPx), max(insetPx, h - insetPx))

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.drawRoundRect(outerRect, rPx, rPx, glowPaint)
            native.drawRoundRect(innerRect, max(0f, rPx - insetPx), max(0f, rPx - insetPx), rimPaint)
        }
    }
}

private data class SineLineSpec(
    val k: Float,
    val speed: Float,
    val height: Float,
    val widthDp: Float
)

private val WAVE_SPECS = listOf(
    SineLineSpec(k = 1.6f, speed = -2.4f, height = 1.00f, widthDp = 2.2f),
    SineLineSpec(k = 2.4f, speed = -3.1f, height = 0.72f, widthDp = 1.6f),
    SineLineSpec(k = 3.3f, speed = -3.8f, height = 0.50f, widthDp = 1.3f),
    SineLineSpec(k = 1.1f, speed = -1.9f, height = 0.86f, widthDp = 1.8f)
)

/**
 * Pixel-for-pixel 260x96dp 4-line sine wave:
 * - x from 18dp to 242dp, step 4dp
 * - y = mid + sin(u * 2π * k + clock * speed) * amp * height * sin(π * u)^2.2
 * - Drawn twice: soft glow (3.2x width, opacity 0.16) + crisp line (width, opacity 0.90)
 * - Horizontal fade in over first 22% and out over last 22%
 * - Thinking state: small white dot travels smoothly along the flattened wave
 */
@Composable
fun DictationSineWave(
    clock: Float,
    ampDp: Float,
    pitch: Float,
    visibility: Float,
    isThinking: Boolean,
    modifier: Modifier = Modifier
) {
    val paths = remember { List(WAVE_SPECS.size) { Path() } }

    Canvas(modifier = modifier.size(width = 260.dp, height = 96.dp)) {
        val vis = visibility.coerceIn(0f, 1f)
        if (vis <= 0.005f) return@Canvas

        val w = size.width
        val h = size.height
        val midY = h / 2f

        // Grow in horizontally from center: width 60% -> 100%
        val widthScale = 0.60f + 0.40f * vis
        val rawX0 = 18.dp.toPx()
        val rawX1 = w - 18.dp.toPx()
        val cx = w / 2f
        val x0 = cx - (cx - rawX0) * widthScale
        val x1 = cx + (rawX1 - cx) * widthScale
        val span = (x1 - x0).coerceAtLeast(1f)
        val stepPx = 4.dp.toPx()
        val ampPx = ampDp.dp.toPx()

        for (i in WAVE_SPECS.indices) {
            val spec = WAVE_SPECS[i]
            val path = paths[i]
            path.reset()

            var x = x0
            var first = true
            while (x <= x1 + 0.5f) {
                val clampedX = x.coerceAtMost(x1)
                val u = ((clampedX - x0) / span).coerceIn(0f, 1f)
                val envelope = sin(PI * u).toFloat().coerceAtLeast(0f).pow(2.2f)
                val y = midY + sin((u * 2.0 * PI * spec.k) + (clock * spec.speed)).toFloat() * ampPx * spec.height * envelope
                if (first) {
                    path.moveTo(clampedX, y)
                    first = false
                } else {
                    path.lineTo(clampedX, y)
                }
                x += stepPx
            }

            val lineColor = DictationPalettes.colorAt(2 * i + 1, pitch)
            val strokePx = spec.widthDp.dp.toPx()

            val glowBrush = Brush.horizontalGradient(
                0.00f to lineColor.copy(alpha = 0f),
                0.22f to lineColor.copy(alpha = 0.16f * vis),
                0.78f to lineColor.copy(alpha = 0.16f * vis),
                1.00f to lineColor.copy(alpha = 0f),
                startX = x0,
                endX = x1
            )
            val coreBrush = Brush.horizontalGradient(
                0.00f to lineColor.copy(alpha = 0f),
                0.22f to lineColor.copy(alpha = 0.90f * vis),
                0.78f to lineColor.copy(alpha = 0.90f * vis),
                1.00f to lineColor.copy(alpha = 0f),
                startX = x0,
                endX = x1
            )

            drawPath(
                path = path,
                brush = glowBrush,
                style = Stroke(width = strokePx * 3.2f, cap = StrokeCap.Round)
            )
            drawPath(
                path = path,
                brush = coreBrush,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }

        // Thinking mode: a small luminous white dot travels smoothly along the flattened wave
        if (isThinking) {
            val u = ((clock * 0.72f) % 1.0f).let { if (it < 0f) it + 1f else it }
            val dotX = x0 + u * span
            val env = sin(PI * u).toFloat().coerceAtLeast(0f).pow(2.2f)
            val spec0 = WAVE_SPECS[0]
            val dotY = midY + sin((u * 2.0 * PI * spec0.k) + (clock * spec0.speed)).toFloat() * ampPx * spec0.height * env
            val edgeFade = sin(PI * u).toFloat().coerceIn(0f, 1f)
            val dotAlpha = (edgeFade * vis).coerceIn(0f, 1f)

            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to Color.White.copy(alpha = 0.60f * dotAlpha),
                    1.0f to Color.Transparent,
                    center = Offset(dotX, dotY),
                    radius = 11.dp.toPx()
                ),
                radius = 11.dp.toPx(),
                center = Offset(dotX, dotY)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.95f * dotAlpha),
                radius = 3.2.dp.toPx(),
                center = Offset(dotX, dotY)
            )
        }
    }
}

/**
 * Custom crisp 22dp mic icon (stroke 1.9dp) that transforms into a 10dp stop square (radius 2.5dp)
 */
@Composable
fun DictationMicGlyph(
    isStop: Boolean,
    color: Color = Color.White,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(22.dp)) {
        if (isStop) {
            val sq = 10.dp.toPx()
            val left = (size.width - sq) / 2f
            val top = (size.height - sq) / 2f
            val r = 2.5.dp.toPx()
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(sq, sq),
                cornerRadius = CornerRadius(r, r)
            )
        } else {
            val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round)
            val cx = size.width / 2f
            // Mic capsule
            val capW = 6.6.dp.toPx()
            val capH = 11.0.dp.toPx()
            val capTop = 2.0.dp.toPx()
            drawRoundRect(
                color = color,
                topLeft = Offset(cx - capW / 2f, capTop),
                size = Size(capW, capH),
                cornerRadius = CornerRadius(capW / 2f, capW / 2f),
                style = stroke
            )
            // U-shaped cradle arc
            val arcRadius = 6.4.dp.toPx()
            val arcTop = capTop + capH - arcRadius * 1.15f
            drawArc(
                color = color,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(cx - arcRadius, arcTop),
                size = Size(arcRadius * 2f, arcRadius * 2f),
                style = stroke
            )
            // Stem + base
            val stemTop = arcTop + arcRadius * 2f
            val stemBottom = size.height - 2.2.dp.toPx()
            drawLine(
                color = color,
                start = Offset(cx, stemTop),
                end = Offset(cx, stemBottom),
                strokeWidth = 1.9.dp.toPx(),
                cap = StrokeCap.Round
            )
            val baseHalf = 3.6.dp.toPx()
            drawLine(
                color = color,
                start = Offset(cx - baseHalf, stemBottom),
                end = Offset(cx + baseHalf, stemBottom),
                strokeWidth = 1.9.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}
