package com.orba.app.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.orba.app.model.AppSettings
import com.orba.app.model.ChatMessage
import com.orba.app.model.OrbState
import com.orba.app.ui.components.DictationColors
import com.orba.app.ui.components.DictationEdgeLight
import com.orba.app.ui.components.DictationMicGlyph
import com.orba.app.ui.components.DictationSineWave
import com.orba.app.viewmodel.ActiveConversation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.pow
import kotlin.math.sin

private enum class DictationUiMode {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    DONE
}

private val EaseOutCubic = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
private val CardOvershootEasing = CubicBezierEasing(0.20f, 1.14f, 0.34f, 1.0f)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ConversationScreen(
    conversation: ActiveConversation,
    settings: AppSettings,
    orbState: OrbState,
    audioLevel: Float,
    audioPitch: Float,
    vadHearingSpeech: Boolean,
    partialTranscript: String,
    onRequestMicAndListen: () -> Unit,
    onStopOrPauseListening: () -> Unit,
    onCancelTurn: () -> Unit,
    onRetryTurn: () -> Unit,
    onSendTypedMessage: (String) -> Unit,
    onReplay: (String, Boolean) -> Unit,
    onTapWordToSave: (String, String) -> Unit,
    onToggleHandsfree: (Boolean) -> Unit,
    onEndConversation: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // Paint Android system bars #1d2733 so the edge light wraps the entire screen edge-to-edge
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val prevStatus = window?.statusBarColor
        val prevNav = window?.navigationBarColor
        if (window != null) {
            window.statusBarColor = 0xFF1D2733.toInt()
            window.navigationBarColor = 0xFF1D2733.toInt()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
        onDispose {
            if (window != null && prevStatus != null && prevNav != null) {
                window.statusBarColor = prevStatus
                window.navigationBarColor = prevNav
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = true
                    isAppearanceLightNavigationBars = true
                }
            }
        }
    }

    fun hapticTick() {
        if (settings.hapticsEnabled) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    var showHistorySheet by remember { mutableStateOf(false) }
    var showKeyboardBar by remember { mutableStateOf(false) }
    var typedText by remember { mutableStateOf("") }
    var copiedReply by remember { mutableStateOf(false) }
    var isMicPressed by remember { mutableStateOf(false) }
    var measuredCardHeightPx by remember { mutableIntStateOf(0) }

    val lastUserMsg = conversation.messages.lastOrNull { it.isUser }
    val lastAiMsg = conversation.messages.lastOrNull { !it.isUser }

    // Map Orba's real conversation state to the Dictation UI state machine
    val uiMode: DictationUiMode = when (orbState) {
        OrbState.LISTENING -> DictationUiMode.LISTENING
        OrbState.THINKING -> DictationUiMode.THINKING
        OrbState.SPEAKING -> DictationUiMode.SPEAKING
        OrbState.IDLE -> if (lastAiMsg != null) DictationUiMode.DONE else DictationUiMode.IDLE
    }

    val showReplyCard = (uiMode == DictationUiMode.DONE || uiMode == DictationUiMode.SPEAKING) && lastAiMsg != null

    // Real-time 60fps physics loop (exact easing values from the spec!)
    val latestLevel by rememberUpdatedState(audioLevel)
    val latestPitch by rememberUpdatedState(audioPitch)
    val latestUiMode by rememberUpdatedState(uiMode)

    var clock by remember { mutableFloatStateOf(0f) }
    var spin by remember { mutableFloatStateOf(0f) }
    var easedLevel by remember { mutableFloatStateOf(0f) }
    var easedSoft by remember { mutableFloatStateOf(0f) }
    var easedPitch by remember { mutableFloatStateOf(0.5f) }
    var waveAmpDp by remember { mutableFloatStateOf(1.4f) }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 0.016f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = now
                clock += dt
                spin += dt * 0.45f

                val modeNow = latestUiMode
                val isVoiceActive = (modeNow == DictationUiMode.LISTENING || modeNow == DictationUiMode.SPEAKING)
                val targetLevel = if (isVoiceActive) latestLevel.coerceIn(0f, 1f) else 0f
                val targetPitch = if (isVoiceActive) latestPitch.coerceIn(0f, 1f) else 0.5f

                // Normalize frame easing to 60fps so it feels identical on 60Hz, 90Hz, and 120Hz phones
                val frameScale = dt * 60f
                val lvlAlpha = 1f - (1f - 0.18f).pow(frameScale)
                val pitchAlpha = 1f - (1f - 0.06f).pow(frameScale)
                val softAlpha = 1f - (1f - 0.05f).pow(frameScale)

                easedLevel += (targetLevel - easedLevel) * lvlAlpha
                easedPitch += (targetPitch - easedPitch) * pitchAlpha
                easedSoft += (easedLevel - easedSoft) * softAlpha

                val targetAmp = when (modeNow) {
                    DictationUiMode.LISTENING, DictationUiMode.SPEAKING -> 9f + 26f * easedSoft
                    DictationUiMode.THINKING -> 3f
                    else -> 1.4f
                }
                waveAmpDp += (targetAmp - waveAmpDp) * softAlpha
            }
        }
    }

    // Edge light fades in over 600ms while listening/thinking/speaking, fades out when done/idle
    val isLightOn = uiMode == DictationUiMode.LISTENING || uiMode == DictationUiMode.THINKING || uiMode == DictationUiMode.SPEAKING
    val lightFade by animateFloatAsState(
        targetValue = if (isLightOn) 1f else 0f,
        animationSpec = tween(durationMillis = 600, easing = EaseOutCubic),
        label = "edgeLightFade"
    )
    val effectiveLightOpacity = when (uiMode) {
        DictationUiMode.LISTENING, DictationUiMode.SPEAKING -> lightFade * (0.82f + 0.18f * easedLevel)
        DictationUiMode.THINKING -> lightFade * (0.90f + 0.10f * sin(clock * 4.2f))
        else -> lightFade * 0.82f
    }

    // Wave grows in from center: opacity 0->1, width 60%->100%
    val waveVisibility by animateFloatAsState(
        targetValue = if (isLightOn) 1f else 0f,
        animationSpec = tween(durationMillis = 480, easing = EaseOutCubic),
        label = "waveVis"
    )

    // Summary / Reply card rise + slight overshoot scale (560ms)
    val cardAnim = remember { Animatable(0f) }
    LaunchedEffect(showReplyCard, lastAiMsg?.id) {
        if (showReplyCard) {
            cardAnim.snapTo(0f)
            cardAnim.animateTo(1f, animationSpec = tween(durationMillis = 560, easing = CardOvershootEasing))
        } else {
            cardAnim.animateTo(0f, animationSpec = tween(durationMillis = 260, easing = EaseOutCubic))
        }
    }

    // Transcript glides up by (cardHeight + 14dp) and dims to 55% when reply card is visible
    val extraGapPx = with(density) { 14.dp.toPx() }
    val targetShiftY = if (showReplyCard && measuredCardHeightPx > 0) -(measuredCardHeightPx + extraGapPx) else 0f
    val transcriptShiftY by animateFloatAsState(
        targetValue = targetShiftY,
        animationSpec = tween(durationMillis = 520, easing = EaseOutCubic),
        label = "transcriptShift"
    )
    val transcriptAlpha by animateFloatAsState(
        targetValue = if (showReplyCard) 0.55f else 1f,
        animationSpec = tween(durationMillis = 450, easing = EaseOutCubic),
        label = "transcriptDim"
    )

    // Blinking underscore cursor for AI LISTENING… _
    var blinkOn by remember { mutableStateOf(true) }
    LaunchedEffect(uiMode) {
        if (uiMode == DictationUiMode.LISTENING || uiMode == DictationUiMode.SPEAKING) {
            while (true) {
                blinkOn = true
                delay(520L)
                blinkOn = false
                delay(520L)
            }
        } else {
            blinkOn = false
        }
    }

    // Mic press scale (0.94 when pressed)
    val micScale by animateFloatAsState(
        targetValue = if (isMicPressed) 0.94f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "micScale"
    )

    // Determine words displayed in the giant 31sp transcript area
    val spokenSourceText: String = when {
        uiMode == DictationUiMode.LISTENING && partialTranscript.isNotBlank() -> partialTranscript
        lastUserMsg != null -> lastUserMsg.text
        else -> ""
    }
    val transcriptWords = remember(spokenSourceText) {
        spokenSourceText.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    }

    // Swipe-down (> 90dp) to cancel gesture — fresh state every touch so it never gets stuck!
    val swipeThresholdPx = with(density) { 90.dp.toPx() }
    val latestOnCancel by rememberUpdatedState(onCancelTurn)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DictationColors.Background)
            .pointerInput(Unit) {
                var totalDown = 0f
                var cancelledThisDrag = false
                detectVerticalDragGestures(
                    onDragStart = {
                        totalDown = 0f
                        cancelledThisDrag = false
                    },
                    onDragEnd = {
                        totalDown = 0f
                        cancelledThisDrag = false
                    },
                    onDragCancel = {
                        totalDown = 0f
                        cancelledThisDrag = false
                    },
                    onVerticalDrag = { _, dragAmount ->
                        if (dragAmount > 0f) totalDown += dragAmount
                        if (!cancelledThisDrag && totalDown > swipeThresholdPx) {
                            cancelledThisDrag = true
                            hapticTick()
                            latestOnCancel()
                        }
                    }
                )
            }
    ) {
        // 1. FULL-SCREEN EDGE LIGHT (brightest at very edge, fades in ~32dp, corners 44dp)
        DictationEdgeLight(
            spin = spin,
            pitch = easedPitch,
            opacity = effectiveLightOpacity,
            glowWidth = 32.dp,
            cornerRadius = 44.dp
        )

        // 2. INNER SAFE-AREA CONTENT
        Box(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
        ) {
            // Minimal unobtrusive top controls tucked inside the top 56dp (above the 64dp transcript zone)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onEndConversation) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = DictationColors.Label.copy(alpha = 0.85f),
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(Modifier.width(4.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(Color(settings.persona.primaryColorHex))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = conversation.title.uppercase(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.6.sp,
                        color = DictationColors.Label.copy(alpha = 0.78f),
                        maxLines = 1
                    )
                }

                // Handsfree toggle icon
                IconButton(onClick = {
                    hapticTick()
                    onToggleHandsfree(!settings.handsfree)
                }) {
                    Icon(
                        Icons.Rounded.HeadsetMic,
                        contentDescription = "Handsfree",
                        tint = if (settings.handsfree) DictationColors.CardDot else DictationColors.Label.copy(alpha = 0.45f),
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Keyboard input toggle
                IconButton(onClick = { showKeyboardBar = !showKeyboardBar }) {
                    Icon(
                        Icons.Rounded.Keyboard,
                        contentDescription = "Type",
                        tint = if (showKeyboardBar) Color.White else DictationColors.Label.copy(alpha = 0.65f),
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Full conversation history toggle
                IconButton(onClick = { showHistorySheet = true }) {
                    Icon(
                        Icons.Rounded.History,
                        contentDescription = "History",
                        tint = DictationColors.Label.copy(alpha = 0.65f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Optional subtle error banner if API/mic error occurs
            if (!conversation.statusBanner.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 54.dp, start = 24.dp, end = 24.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x33FF6B6B))
                        .border(1.dp, Color(0x55FF8A8A), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = conversation.statusBanner,
                        fontSize = 12.sp,
                        color = Color(0xFFFFC5C5)
                    )
                }
            }

            // 3. TRANSCRIPT AREA: 64dp from top to 262dp from bottom, 28dp sides, newest line at bottom!
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 64.dp, bottom = 262.dp, start = 28.dp, end = 28.dp)
                    .graphicsLayer {
                        translationY = transcriptShiftY
                        alpha = transcriptAlpha
                    }
                    .clipToBounds()
            ) {
                if (transcriptWords.isEmpty()) {
                    // Idle big dim hint at bottom of transcript area
                    Text(
                        text = "Tap the mic and say what\u2019s on your mind.",
                        fontSize = 31.sp,
                        lineHeight = 36.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.8).sp,
                        color = DictationColors.Sub,
                        modifier = Modifier.align(Alignment.BottomStart)
                    )
                } else {
                    // Rising word-by-word big transcript anchored at bottom
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomStart),
                        horizontalArrangement = Arrangement.Start,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        transcriptWords.forEachIndexed { idx, word ->
                            key("${lastUserMsg?.id ?: "live"}_${idx}_$word") {
                                RisingWord(word = word, color = DictationColors.Text)
                            }
                        }
                    }
                }

                // Exact Top 80% Gradient Fade Overlay (1 -> .94 -> .78 -> .50 -> .22 -> 0)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.80f)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                0.00f to DictationColors.Background.copy(alpha = 1.00f),
                                0.15f to DictationColors.Background.copy(alpha = 0.94f),
                                0.375f to DictationColors.Background.copy(alpha = 0.78f),
                                0.60f to DictationColors.Background.copy(alpha = 0.50f),
                                0.80f to DictationColors.Background.copy(alpha = 0.22f),
                                1.00f to DictationColors.Background.copy(alpha = 0.00f)
                            )
                        )
                )
            }

            // 4. SUMMARY / ORBA REPLY CARD (left/right 18dp, 252dp above bottom, radius 22, NO drop shadow)
            if (lastAiMsg != null && cardAnim.value > 0.01f) {
                val cleanReply = remember(lastAiMsg.text) {
                    lastAiMsg.text.replace(Regex("\\[[^\\]]+\\]"), "").replace(Regex("\\s+"), " ").trim()
                }
                val p = cardAnim.value
                val risePx = with(density) { 16.dp.toPx() }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, bottom = 252.dp)
                        .onGloballyPositioned { coords ->
                            measuredCardHeightPx = coords.size.height
                        }
                        .graphicsLayer {
                            alpha = p.coerceIn(0f, 1f)
                            translationY = (1f - p) * risePx
                            val s = 0.97f + 0.03f * p
                            scaleX = s
                            scaleY = s
                        }
                        .clip(RoundedCornerShape(22.dp))
                        .background(DictationColors.CardBg)
                        .border(1.dp, DictationColors.CardBorder, RoundedCornerShape(22.dp))
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Header: 7dp dot #8f86ff + "Summary" / Persona + Replay controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(DictationColors.CardDot)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Orba · ${settings.persona.displayName}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = DictationColors.CardHeader,
                                modifier = Modifier.weight(1f)
                            )
                            // Subtle Replay & 0.7x buttons right inside header
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.VolumeUp,
                                    contentDescription = "Replay",
                                    tint = DictationColors.CardHeader,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable {
                                            hapticTick()
                                            onReplay(lastAiMsg.text, false)
                                        }
                                )
                                Text(
                                    text = "0.7x",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = DictationColors.CardHeader,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            hapticTick()
                                            onReplay(lastAiMsg.text, true)
                                        }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Reply text (15sp/22sp #e8ebf3) — tap any word to save to Vocab!
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            cleanReply.split(" ").filter { it.isNotBlank() }.forEach { token ->
                                Text(
                                    text = token,
                                    fontSize = 15.sp,
                                    lineHeight = 22.sp,
                                    color = DictationColors.CardText,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .clickable { onTapWordToSave(token, lastAiMsg.text) }
                                )
                            }
                        }

                        // Compact Tutor Coaching Tip if available
                        val tip = lastUserMsg?.tutorFeedback
                        if (!tip.isNullOrBlank()) {
                            Spacer(Modifier.height(9.dp))
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(
                                    Icons.Rounded.TipsAndUpdates,
                                    contentDescription = null,
                                    tint = DictationColors.TutorTip,
                                    modifier = Modifier.size(14.dp).padding(top = 2.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = tip,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = DictationColors.TutorTip
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        // Action Buttons Row: Copy | Retry ... [Speak / Reply]
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CardActionButton(
                                text = if (copiedReply) "Copied" else "Copy",
                                isPrimary = false,
                                onClick = {
                                    hapticTick()
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("Orba Reply", cleanReply))
                                    copiedReply = true
                                    scope.launch {
                                        delay(1400L)
                                        copiedReply = false
                                    }
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            CardActionButton(
                                text = "Retry",
                                isPrimary = false,
                                onClick = {
                                    hapticTick()
                                    onRetryTurn()
                                }
                            )
                            Spacer(Modifier.weight(1f))
                            CardActionButton(
                                text = if (uiMode == DictationUiMode.SPEAKING) "Jump in" else "Reply",
                                isPrimary = true,
                                onClick = {
                                    hapticTick()
                                    onRequestMicAndListen()
                                }
                            )
                        }
                    }
                }
            }

            // 5. MONOSPACE STATUS LABEL (centered 226dp above bottom)
            val labelText = when (uiMode) {
                DictationUiMode.IDLE -> "TAP TO SPEAK"
                DictationUiMode.LISTENING -> {
                    val base = if (vadHearingSpeech) "AI LISTENING\u2026" else "AI LISTENING\u2026"
                    if (blinkOn) "$base _" else "$base  "
                }
                DictationUiMode.THINKING -> (conversation.thinkingStage ?: "THINKING\u2026").uppercase()
                DictationUiMode.SPEAKING -> if (blinkOn) "ORBA SPEAKING\u2026 _" else "ORBA SPEAKING\u2026  "
                DictationUiMode.DONE -> if (settings.handsfree) "HANDSFREE READY" else "TAP TO SPEAK"
            }

            Text(
                text = labelText,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.5.sp,
                color = DictationColors.Label,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 226.dp)
            )

            // 6. THE 4-LINE SINE WAVE (260x96dp centered 104dp above bottom)
            DictationSineWave(
                clock = clock,
                ampDp = waveAmpDp,
                pitch = easedPitch,
                visibility = waveVisibility,
                isThinking = uiMode == DictationUiMode.THINKING,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 104.dp)
            )

            // 7. FROSTED 56dp MIC BUTTON (40dp above bottom) — Tap OR Hold (Push-to-Talk)!
            if (!showKeyboardBar) {
                val isStopGlyph = uiMode == DictationUiMode.LISTENING || uiMode == DictationUiMode.SPEAKING
                val latestStart by rememberUpdatedState(onRequestMicAndListen)
                val latestStop by rememberUpdatedState(onStopOrPauseListening)
                val latestMode by rememberUpdatedState(uiMode)

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 40.dp)
                        .size(56.dp)
                        .graphicsLayer {
                            scaleX = micScale
                            scaleY = micScale
                        }
                        .clip(CircleShape)
                        .background(DictationColors.MicBg)
                        .border(1.dp, DictationColors.MicBorder, CircleShape)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                isMicPressed = true
                                val downTime = System.currentTimeMillis()
                                val startedMode = latestMode
                                var holdTriggered = false

                                // Launch delayed check: if user keeps holding > 240ms while idle/done, start Push-to-Talk!
                                val holdJob = scope.launch {
                                    delay(240L)
                                    if (isMicPressed && startedMode != DictationUiMode.LISTENING) {
                                        holdTriggered = true
                                        hapticTick()
                                        latestStart()
                                    }
                                }

                                waitForUpOrCancellation()
                                holdJob.cancel()
                                isMicPressed = false
                                val heldMs = System.currentTimeMillis() - downTime

                                if (holdTriggered) {
                                    // Push-to-talk released -> stop & send!
                                    hapticTick()
                                    latestStop()
                                } else if (heldMs < 600L) {
                                    // Quick tap toggle
                                    hapticTick()
                                    if (startedMode == DictationUiMode.LISTENING) {
                                        latestStop()
                                    } else {
                                        latestStart()
                                    }
                                }
                            }
                        }
                ) {
                    DictationMicGlyph(isStop = isStopGlyph, color = Color.White)
                }
            } else {
                // Clean Keyboard Bar (optional fallback when user taps Keyboard icon)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 24.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(DictationColors.CardBg)
                        .border(1.dp, DictationColors.CardBorder, RoundedCornerShape(22.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showKeyboardBar = false }) {
                        Icon(Icons.Rounded.Mic, contentDescription = "Voice", tint = Color.White)
                    }
                    OutlinedTextField(
                        value = typedText,
                        onValueChange = { typedText = it },
                        placeholder = { Text("Type in English...", color = DictationColors.CardHeader) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = DictationColors.Text,
                            unfocusedTextColor = DictationColors.Text,
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            if (typedText.isNotBlank()) {
                                hapticTick()
                                onSendTypedMessage(typedText)
                                typedText = ""
                                showKeyboardBar = false
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Send", tint = DictationColors.SendBg)
                    }
                }
            }
        }
    }

    // Optional Full Conversation History Bottom Sheet
    if (showHistorySheet) {
        ModalBottomSheet(
            onDismissRequest = { showHistorySheet = false },
            containerColor = DictationColors.Background,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            HistoryDrawerContent(
                messages = conversation.messages,
                personaName = settings.persona.displayName,
                onReplay = onReplay,
                onTapWord = onTapWordToSave,
                onClose = { showHistorySheet = false }
            )
        }
    }
}

/**
 * Each word fades in 0->1 and rises 8dp over 520ms (ease-out cubic), exact spec!
 */
@Composable
private fun RisingWord(
    word: String,
    color: Color
) {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        anim.animateTo(1f, animationSpec = tween(durationMillis = 520, easing = EaseOutCubic))
    }
    val offsetPx = with(LocalDensity.current) { 8.dp.toPx() }
    Text(
        text = "$word ",
        fontSize = 31.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = (-0.8).sp,
        color = color,
        modifier = Modifier.graphicsLayer {
            alpha = anim.value
            translationY = (1f - anim.value) * offsetPx
        }
    )
}

@Composable
private fun CardActionButton(
    text: String,
    isPrimary: Boolean,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (isPrimary) DictationColors.SendBg else DictationColors.ButtonBg)
            .clickable { onClick() }
            .padding(horizontal = 14.dp)
    ) {
        Text(
            text = text,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = if (isPrimary) DictationColors.Background else DictationColors.CardText
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryDrawerContent(
    messages: List<ChatMessage>,
    personaName: String,
    onReplay: (String, Boolean) -> Unit,
    onTapWord: (String, String) -> Unit,
    onClose: () -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 480.dp)
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "CONVERSATION LOG",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
                color = DictationColors.Label
            )
            TextButton(onClick = onClose) {
                Text("Done", color = DictationColors.Text)
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                val clean = remember(msg.text) {
                    msg.text.replace(Regex("\\[[^\\]]+\\]"), "").replace(Regex("\\s+"), " ").trim()
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (msg.isUser) Color(0x1EFFFFFF) else DictationColors.CardBg)
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (msg.isUser) "YOU" else personaName.uppercase(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 1.5.sp,
                            color = DictationColors.CardHeader
                        )
                        if (!msg.isUser) {
                            Icon(
                                Icons.Rounded.VolumeUp,
                                contentDescription = "Replay",
                                tint = DictationColors.CardHeader,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { onReplay(msg.text, false) }
                            )
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    if (msg.isUser) {
                        Text(text = clean, fontSize = 14.sp, color = DictationColors.Text, lineHeight = 20.sp)
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            clean.split(" ").filter { it.isNotBlank() }.forEach { tok ->
                                Text(
                                    text = tok,
                                    fontSize = 14.sp,
                                    color = DictationColors.CardText,
                                    lineHeight = 20.sp,
                                    modifier = Modifier.clickable { onTapWord(tok, msg.text) }
                                )
                            }
                        }
                    }
                    if (!msg.tutorFeedback.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = msg.tutorFeedback,
                            fontSize = 12.sp,
                            color = DictationColors.TutorTip
                        )
                    }
                }
            }
        }
    }
}
