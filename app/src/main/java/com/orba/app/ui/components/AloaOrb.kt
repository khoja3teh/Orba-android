package com.orba.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.orba.app.model.OrbState
import com.orba.app.model.PersonaId
import kotlinx.coroutines.delay

@Composable
fun AloaOrb(
    persona: PersonaId,
    orbState: OrbState,
    audioLevel: Float = 0f,
    size: Dp = 180.dp,
    onClick: (() -> Unit)? = null
) {
    val primaryColor by animateColorAsState(
        targetValue = Color(persona.primaryColorHex),
        animationSpec = tween(450),
        label = "orbPrimary"
    )
    val secondaryColor by animateColorAsState(
        targetValue = Color(persona.secondaryColorHex),
        animationSpec = tween(450),
        label = "orbSecondary"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "orbAnim")
    val breathScale by infiniteTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (orbState == OrbState.SPEAKING) 420 else 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath"
    )

    val ringPulse by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringPulse"
    )

    val lookDrift by infiniteTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "lookDrift"
    )

    // Natural occasional blink
    var isBlinking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3400)
            isBlinking = true
            delay(140)
            isBlinking = false
        }
    }

    val dynamicScale = when (orbState) {
        OrbState.LISTENING -> 1.0f + (audioLevel * 0.14f)
        OrbState.SPEAKING -> breathScale * 1.04f
        OrbState.THINKING -> 0.95f + (breathScale - 0.96f)
        OrbState.IDLE -> breathScale
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick
                    )
                } else Modifier
            )
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val canvasCenter = Offset(this.size.width / 2f, this.size.height / 2f)
            val baseRadius = (this.size.minDimension / 2f) * 0.78f * dynamicScale

            // Outer ambient halo when listening or speaking
            if (orbState == OrbState.LISTENING || orbState == OrbState.SPEAKING) {
                val haloRadius = (baseRadius * ringPulse).coerceAtLeast(1f)
                val alpha = (1.28f - ringPulse).coerceIn(0f, 0.35f)
                drawCircle(
                    color = primaryColor.copy(alpha = alpha),
                    radius = haloRadius,
                    center = canvasCenter
                )
            }

            // Soft drop glow behind orb
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(canvasCenter.x, canvasCenter.y + baseRadius * 0.18f),
                    radius = (baseRadius * 1.25f).coerceAtLeast(1f)
                ),
                radius = baseRadius * 1.25f,
                center = Offset(canvasCenter.x, canvasCenter.y + baseRadius * 0.18f)
            )

            // Main 3D shaded orb
            val highlightCenter = Offset(
                canvasCenter.x - baseRadius * 0.28f,
                canvasCenter.y - baseRadius * 0.30f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        secondaryColor,
                        primaryColor,
                        primaryColor.copy(
                            red = (primaryColor.red * 0.72f).coerceIn(0f, 1f),
                            green = (primaryColor.green * 0.72f).coerceIn(0f, 1f),
                            blue = (primaryColor.blue * 0.72f).coerceIn(0f, 1f)
                        )
                    ),
                    center = highlightCenter,
                    radius = (baseRadius * 1.65f).coerceAtLeast(1f)
                ),
                radius = baseRadius,
                center = canvasCenter
            )

            // Subtle inner dimple shadow for playful depth
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(canvasCenter.x + baseRadius * 0.05f, canvasCenter.y + baseRadius * 0.08f),
                    radius = (baseRadius * 0.45f).coerceAtLeast(1f)
                ),
                radius = baseRadius * 0.45f,
                center = Offset(canvasCenter.x + baseRadius * 0.05f, canvasCenter.y + baseRadius * 0.08f)
            )

            // Expressive Eyes (positioned slightly upper-right just like Aloa!)
            val eyeShiftX = lookDrift * baseRadius * 0.04f
            val eyeShiftY = if (orbState == OrbState.THINKING) -baseRadius * 0.06f else 0f

            val eyeWidth = baseRadius * 0.15f
            val eyeHeight = if (isBlinking) baseRadius * 0.04f else baseRadius * 0.26f

            val leftEyeCenter = Offset(
                canvasCenter.x + baseRadius * 0.16f + eyeShiftX,
                canvasCenter.y - baseRadius * 0.14f + eyeShiftY
            )
            val rightEyeCenter = Offset(
                canvasCenter.x + baseRadius * 0.42f + eyeShiftX,
                canvasCenter.y - baseRadius * 0.26f + eyeShiftY
            )

            val eyeTilt = -18f

            listOf(leftEyeCenter, rightEyeCenter).forEach { eyePos ->
                rotate(degrees = eyeTilt, pivot = eyePos) {
                    drawRoundRect(
                        color = Color(0xFF101010),
                        topLeft = Offset(eyePos.x - eyeWidth / 2f, eyePos.y - eyeHeight / 2f),
                        size = Size(eyeWidth, eyeHeight),
                        cornerRadius = CornerRadius(eyeWidth / 2f, eyeWidth / 2f)
                    )
                    if (!isBlinking) {
                        drawCircle(
                            color = Color.White,
                            radius = eyeWidth * 0.24f,
                            center = Offset(eyePos.x - eyeWidth * 0.12f, eyePos.y - eyeHeight * 0.22f)
                        )
                    }
                }
            }
        }
    }
}
