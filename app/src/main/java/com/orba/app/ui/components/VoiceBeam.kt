package com.orba.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import com.orba.app.model.VoiceBeamVariant
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

enum class VoiceBeamPreset {
    DEFAULT,
    PILL,
    MOBILE
}

/**
 * Native Jetpack Compose VoiceBeam inspired by Libraries.dev (voice-glow):
 * - Multi-lobe (7 color lobes) sound-reactive glow rising & blooming along the bottom edge
 * - Input chain envelope (sensitivity, threshold, attack, release)
 * - Processing mode: gathers the glow into a concentrated luminous beam that sweeps across the edge
 * - Supports 8 colorVariant presets & dark/light theme blending
 */
@Composable
fun VoiceBeam(
    modifier: Modifier = Modifier,
    level: Float = 0f,
    processing: Boolean = false,
    active: Boolean = true,
    paused: Boolean = false,
    preset: VoiceBeamPreset = VoiceBeamPreset.MOBILE,
    colorVariant: VoiceBeamVariant = VoiceBeamVariant.COLORFUL,
    isDarkTheme: Boolean = true,
    sensitivity: Float = 1.45f,
    threshold: Float = 0.025f,
    attack: Float = 0.34f,
    release: Float = 0.095f,
    reach: Float = 1.0f,
    spread: Float = 1.0f,
    flow: Float = 1.0f,
    bend: Float = 1.0f,
    idle: Float = 0.16f,
    strength: Float = 1.0f,
    content: @Composable BoxScope.() -> Unit
) {
    val latestLevel by rememberUpdatedState(level)
    val latestProcessing by rememberUpdatedState(processing)
    val latestActive by rememberUpdatedState(active)
    val latestPaused by rememberUpdatedState(paused)

    var timeSec by remember { mutableFloatStateOf(0f) }
    var smoothedLevel by remember { mutableFloatStateOf(0f) }
    var processingBlend by remember { mutableFloatStateOf(0f) }
    var activeBlend by remember { mutableFloatStateOf(if (active) 1f else 0f) }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 0.016f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = now

                if (!latestPaused) {
                    timeSec += dt * flow
                }

                // Input chain: gate (threshold) -> gain (sensitivity) -> soft curve -> attack/release envelope
                val gated = ((latestLevel - threshold).coerceAtLeast(0f) * sensitivity).coerceIn(0f, 1f)
                val shaped = gated.pow(0.82f)
                val coeff = if (shaped > smoothedLevel) attack else release
                val frameAdjusted = (1f - (1f - coeff).pow(dt * 60f)).coerceIn(0.01f, 1f)
                smoothedLevel += (shaped - smoothedLevel) * frameAdjusted

                // Smooth morph between sound-reactive glow and sweeping processing beam
                val procTarget = if (latestProcessing) 1f else 0f
                val procStep = (dt * 4.5f).coerceIn(0f, 1f)
                processingBlend += (procTarget - processingBlend) * procStep

                val actTarget = if (latestActive) 1f else 0.28f
                activeBlend += (actTarget - activeBlend) * (dt * 4f).coerceIn(0f, 1f)
            }
        }
    }

    val lobeColors = remember(colorVariant) { colorVariant.lobeColors.map { Color(it) } }
    val coreColor = remember(colorVariant, isDarkTheme) {
        if (isDarkTheme) Color(colorVariant.coreHex) else Color(colorVariant.lobeColors[2])
    }

    Box(modifier = modifier) {
        content()

        // Overlay sound-reactive luminous glow along the bottom edge (pointer-transparent)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            val totalOpacity = (strength * activeBlend).coerceIn(0f, 1f)
            if (totalOpacity <= 0.01f) return@Canvas

            val blendMode = if (isDarkTheme) BlendMode.Screen else BlendMode.SrcOver
            val baseReach = when (preset) {
                VoiceBeamPreset.MOBILE -> h * 0.26f * reach
                VoiceBeamPreset.PILL -> h * 1.15f * reach
                VoiceBeamPreset.DEFAULT -> h * 0.45f * reach
            }

            // Combined voice energy + subtle organic idle breathing
            val breath = 0.5f + 0.5f * sin(timeSec * 2.1f)
            val energy = (idle * (0.72f + 0.28f * breath) + smoothedLevel * 1.05f).coerceIn(0.06f, 1.25f)

            // Processing sweep center travels smoothly across the bottom edge
            val sweepPos = 0.5f + 0.38f * sin(timeSec * 2.85f)
            val voiceWeight = (1f - processingBlend).coerceIn(0f, 1f)
            val procWeight = processingBlend.coerceIn(0f, 1f)

            // ---------------------------------------------------------
            // 1. Wide Ambient Aurora Wash (below / mid layers)
            // ---------------------------------------------------------
            val lobeCount = lobeColors.size
            for (idx in 0 until lobeCount) {
                val frac = if (lobeCount <= 1) 0.5f else idx.toFloat() / (lobeCount - 1).toFloat()
                val phase = idx * 1.17f

                // Voice-reactive horizontal drift & bloom
                val voiceX = w * (0.10f + frac * 0.80f + 0.055f * sin(timeSec * (1.25f + idx * 0.14f) + phase))
                // Processing mode gathers lobes tightly around the sweeping focal point
                val gatheredX = w * (sweepPos + (frac - 0.5f) * 0.22f * spread)
                val cx = voiceX * voiceWeight + gatheredX * procWeight

                // Bell-curve center emphasis (center rises higher like a real voice beam!)
                val centerFactor = 1f - (absDiff(frac, 0.5f) * 1.45f).coerceIn(0f, 0.82f)
                val lobePulse = 0.82f + 0.18f * sin(timeSec * (2.6f + idx * 0.35f) + phase)

                val voiceRadiusX = w * (0.20f + 0.12f * centerFactor) * spread * (0.85f + 0.35f * energy)
                val procRadiusX = w * (0.11f + 0.05f * centerFactor) * spread
                val rx = (voiceRadiusX * voiceWeight + procRadiusX * procWeight).coerceAtLeast(16f)

                val voiceRadiusY = baseReach * (0.36f + 0.78f * energy * centerFactor) * lobePulse
                val procRadiusY = baseReach * (0.30f + 0.22f * centerFactor)
                val ry = (voiceRadiusY * voiceWeight + procRadiusY * procWeight).coerceAtLeast(16f)

                // Slight upward bend near the center & soft curve at edges
                val cy = h + ry * 0.14f - (centerFactor * bend * ry * 0.12f * energy * voiceWeight)

                val baseAlpha = if (isDarkTheme) {
                    (0.24f + 0.38f * energy * centerFactor) * totalOpacity
                } else {
                    (0.20f + 0.34f * energy * centerFactor) * totalOpacity
                }
                val procBoost = if (isDarkTheme) 0.48f else 0.36f
                val alpha = (baseAlpha * voiceWeight + (procBoost * totalOpacity) * procWeight).coerceIn(0f, 0.85f)

                val col = lobeColors[idx]
                val aspectY = (ry / rx).coerceIn(0.25f, 3.0f)

                scale(scaleX = 1f, scaleY = aspectY, pivot = Offset(cx, cy)) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to col.copy(alpha = alpha),
                            0.42f to col.copy(alpha = alpha * 0.52f),
                            0.75f to col.copy(alpha = alpha * 0.14f),
                            1.0f to Color.Transparent,
                            center = Offset(cx, cy),
                            radius = rx
                        ),
                        radius = rx,
                        center = Offset(cx, cy),
                        blendMode = blendMode
                    )
                }
            }

            // ---------------------------------------------------------
            // 2. Incandescent Core Beam Rim along the Bottom Edge
            // ---------------------------------------------------------
            val coreSpan = (w * (0.38f + 0.46f * energy) * voiceWeight + w * 0.30f * procWeight)
            val coreCenter = (w * 0.5f * voiceWeight) + (w * sweepPos * procWeight)
            val coreStart = (coreCenter - coreSpan * 0.5f).coerceAtLeast(0f)
            val coreEnd = (coreCenter + coreSpan * 0.5f).coerceAtMost(w)

            val rimLift = (10f + 16f * energy * bend) * voiceWeight + 8f * procWeight
            val rimPath = Path().apply {
                moveTo(coreStart, h - 2f)
                quadraticTo(
                    coreCenter,
                    h - rimLift,
                    coreEnd,
                    h - 2f
                )
            }

            val midColor = lobeColors[(lobeColors.size / 2).coerceIn(0, lobeColors.lastIndex)]
            val coreAlpha = ((0.45f + 0.50f * energy) * voiceWeight + 0.88f * procWeight) * totalOpacity

            // Outer soft core halo
            drawPath(
                path = rimPath,
                brush = Brush.horizontalGradient(
                    0.0f to Color.Transparent,
                    0.22f to lobeColors.first().copy(alpha = coreAlpha * 0.72f),
                    0.50f to coreColor.copy(alpha = coreAlpha * 0.92f),
                    0.78f to lobeColors.last().copy(alpha = coreAlpha * 0.72f),
                    1.0f to Color.Transparent,
                    startX = coreStart,
                    endX = coreEnd
                ),
                style = Stroke(width = 14f + 10f * energy, cap = StrokeCap.Round),
                blendMode = blendMode
            )

            // Crisp bright inner core line
            drawPath(
                path = rimPath,
                brush = Brush.horizontalGradient(
                    0.0f to Color.Transparent,
                    0.25f to midColor.copy(alpha = coreAlpha * 0.85f),
                    0.50f to coreColor.copy(alpha = coreAlpha),
                    0.75f to midColor.copy(alpha = coreAlpha * 0.85f),
                    1.0f to Color.Transparent,
                    startX = coreStart,
                    endX = coreEnd
                ),
                style = Stroke(width = 4.5f + 3f * energy, cap = StrokeCap.Round),
                blendMode = blendMode
            )

            // Subtle sweeping focal glint during processing
            if (procWeight > 0.05f) {
                val glintX = w * sweepPos
                val glintRadius = (w * 0.14f).coerceAtLeast(36f)
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to coreColor.copy(alpha = 0.75f * procWeight * totalOpacity),
                        0.45f to midColor.copy(alpha = 0.32f * procWeight * totalOpacity),
                        1.0f to Color.Transparent,
                        center = Offset(glintX, h - 4f),
                        radius = glintRadius
                    ),
                    radius = glintRadius,
                    center = Offset(glintX, h - 4f),
                    blendMode = blendMode
                )
            }
        }
    }
}

private fun absDiff(a: Float, b: Float): Float = if (a > b) a - b else b - a
