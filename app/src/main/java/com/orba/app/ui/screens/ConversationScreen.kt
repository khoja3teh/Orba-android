package com.orba.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orba.app.model.AppSettings
import com.orba.app.model.ChatMessage
import com.orba.app.model.OrbState
import com.orba.app.model.SttEngine
import com.orba.app.model.TtsEngine
import com.orba.app.ui.components.AloaOrb
import com.orba.app.ui.components.VoiceBeam
import com.orba.app.ui.components.VoiceBeamPreset
import com.orba.app.ui.theme.*
import com.orba.app.viewmodel.ActiveConversation

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConversationScreen(
    conversation: ActiveConversation,
    settings: AppSettings,
    orbState: OrbState,
    audioLevel: Float,
    vadHearingSpeech: Boolean,
    partialTranscript: String,
    onRequestMicAndListen: () -> Unit,
    onStopOrPauseListening: () -> Unit,
    onSendTypedMessage: (String) -> Unit,
    onReplay: (String, Boolean) -> Unit,
    onTapWordToSave: (String, String) -> Unit,
    onToggleHandsfree: (Boolean) -> Unit,
    onCycleBeamVariant: () -> Unit,
    onToggleDarkCall: () -> Unit,
    onEndConversation: () -> Unit
) {
    val listState = rememberLazyListState()
    var showTranscriptView by remember { mutableStateOf(!settings.handsfree) }
    var showKeyboardInput by remember { mutableStateOf(false) }
    var typedText by remember { mutableStateOf("") }

    val isDark = settings.voiceCallDarkTheme
    val bgColor = if (isDark) Color(0xFF0A0B0F) else WarmBackground
    val cardColor = if (isDark) Color(0xFF161822) else SurfaceCard
    val softChipColor = if (isDark) Color(0xFF202331) else SoftGrayCard
    val primaryText = if (isDark) Color(0xFFF5F6FA) else PrimaryDark
    val mutedText = if (isDark) Color(0xFF9EA3B5) else TextMuted
    val userBubbleColor = if (isDark) Color(0xFF25293A) else PrimaryDark
    val tipBgColor = if (isDark) Color(0xFF132A1B) else Color(0xFFE8F5E9)
    val tipTextColor = if (isDark) Color(0xFF86EFAC) else Color(0xFF1B5E20)

    LaunchedEffect(conversation.messages.size) {
        if (showTranscriptView && conversation.messages.isNotEmpty()) {
            listState.animateScrollToItem(conversation.messages.lastIndex)
        }
    }

    val statusLabel = when (orbState) {
        OrbState.LISTENING -> {
            if (settings.sttEngine == SttEngine.GROQ_WHISPER) {
                if (settings.handsfree) {
                    if (vadHearingSpeech) "Hearing you..." else "Listening... Just talk!"
                } else {
                    "Recording... Tap Stop to send"
                }
            } else if (partialTranscript.isNotBlank()) {
                "Hearing you..."
            } else {
                "Listening... Just talk!"
            }
        }
        OrbState.THINKING -> conversation.thinkingStage ?: "Thinking..."
        OrbState.SPEAKING -> "Speaking • Tap Orb to jump in"
        OrbState.IDLE -> {
            if (settings.handsfree && conversation.handsfreePaused) {
                "Paused — Tap Orb or Mic to resume"
            } else if (settings.handsfree) {
                "Ready — Tap Orb to talk"
            } else {
                "Tap Mic or Orb to speak"
            }
        }
    }

    // Wrap the entire mobile conversation screen in VoiceBeam (type = MOBILE)
    // so the colorful aurora beam rises along the bottom edge of the phone and sweeps during processing!
    VoiceBeam(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor),
        level = audioLevel,
        processing = orbState == OrbState.THINKING,
        active = orbState != OrbState.IDLE || settings.handsfree,
        paused = conversation.handsfreePaused && orbState == OrbState.IDLE,
        preset = VoiceBeamPreset.MOBILE,
        colorVariant = settings.voiceBeamVariant,
        isDarkTheme = isDark,
        sensitivity = 1.55f,
        threshold = 0.02f,
        attack = 0.38f,
        release = 0.09f,
        reach = 1.05f,
        spread = 1.05f,
        idle = if (orbState == OrbState.IDLE) 0.10f else 0.18f,
        strength = 1.0f
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onEndConversation) {
                    Icon(Icons.Rounded.Close, contentDescription = "End", tint = primaryText)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = conversation.title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = primaryText,
                        maxLines = 1
                    )
                    val voiceTag = if (settings.ttsEngine == TtsEngine.GROQ_ORPHEUS) "Orpheus" else if (settings.ttsEngine == TtsEngine.OPENAI_TTS) "Cloud" else "Device"
                    val sttTag = if (settings.sttEngine == SttEngine.GROQ_WHISPER) "Whisper" else "Android"
                    Text(
                        text = "${settings.persona.displayName} • $voiceTag • $sttTag",
                        fontSize = 11.sp,
                        color = mutedText,
                        maxLines = 1
                    )
                }

                // Cycle VoiceBeam Color Variant
                IconButton(onClick = onCycleBeamVariant) {
                    Icon(Icons.Rounded.Palette, contentDescription = "Beam Color", tint = primaryText)
                }
                // Dark / Light Call Theme Toggle
                IconButton(onClick = onToggleDarkCall) {
                    Icon(
                        imageVector = if (isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = "Theme",
                        tint = primaryText
                    )
                }
                // Toggle Voice Call / Transcript Chat View
                IconButton(onClick = { showTranscriptView = !showTranscriptView }) {
                    Icon(
                        imageVector = if (showTranscriptView) Icons.Rounded.GraphicEq else Icons.Rounded.ChatBubbleOutline,
                        contentDescription = "Switch View",
                        tint = primaryText
                    )
                }
            }

            // Handsfree + Beam Variant Compact Status Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (settings.handsfree) AccentCoral.copy(alpha = 0.18f) else softChipColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onToggleHandsfree(!settings.handsfree) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.HeadsetMic,
                            contentDescription = null,
                            tint = if (settings.handsfree) AccentCoral else mutedText,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (settings.handsfree) "Handsfree Live" else "Tap-to-Talk",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (settings.handsfree) AccentCoral else mutedText
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = softChipColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onCycleBeamVariant() }
                ) {
                    Text(
                        text = "Glow: ${settings.voiceBeamVariant.displayName}",
                        fontSize = 11.sp,
                        color = mutedText,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                    )
                }
            }

            // Error/Status banner
            if (!conversation.statusBanner.isNullOrBlank()) {
                Surface(
                    color = AccentCoral.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = conversation.statusBanner,
                        fontSize = 12.sp,
                        color = AccentCoral,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (!showTranscriptView) {
                // ================= LIVE VOICE CALL VIEW =================
                val lastAiMsg = conversation.messages.lastOrNull { !it.isUser }
                val lastUserMsg = conversation.messages.lastOrNull { it.isUser }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    AloaOrb(
                        persona = settings.persona,
                        orbState = orbState,
                        audioLevel = audioLevel,
                        size = 186.dp,
                        onClick = {
                            if (orbState == OrbState.LISTENING) onStopOrPauseListening() else onRequestMicAndListen()
                        }
                    )

                    Spacer(Modifier.height(10.dp))

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (orbState == OrbState.LISTENING) AccentCoral.copy(alpha = 0.18f) else softChipColor
                    ) {
                        Text(
                            text = statusLabel,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (orbState == OrbState.LISTENING) AccentCoral else primaryText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    // User's Spoken Text Card
                    val userDisplay = when {
                        orbState == OrbState.LISTENING && partialTranscript.isNotBlank() -> partialTranscript
                        lastUserMsg != null -> lastUserMsg.text
                        else -> null
                    }

                    if (!userDisplay.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = userBubbleColor,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Text(
                                    text = "YOU SAID",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White.copy(alpha = 0.58f),
                                    letterSpacing = 0.8.sp
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = userDisplay,
                                    fontSize = 15.sp,
                                    color = Color.White,
                                    lineHeight = 21.sp
                                )
                            }
                        }

                        if (lastUserMsg != null && !lastUserMsg.tutorFeedback.isNullOrBlank() &&
                            !(orbState == OrbState.LISTENING && partialTranscript.isNotBlank())
                        ) {
                            Spacer(Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = tipBgColor,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        Icons.Rounded.TipsAndUpdates,
                                        contentDescription = null,
                                        tint = tipTextColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = lastUserMsg.tutorFeedback,
                                        fontSize = 12.sp,
                                        color = tipTextColor,
                                        lineHeight = 17.sp
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    // Orba's Spoken Subtitle Card (revealed sentence-by-sentence in sync with audio!)
                    if (lastAiMsg != null) {
                        val cleanSub = remember(lastAiMsg.text) {
                            lastAiMsg.text.replace(Regex("\\[[^\\]]+\\]"), "").replace(Regex("\\s+"), " ").trim()
                        }
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = cardColor.copy(alpha = if (isDark) 0.90f else 0.96f),
                            shadowElevation = if (isDark) 0.dp else 2.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isDark) Modifier.border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                                    else Modifier
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = settings.persona.displayName.uppercase(),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = mutedText,
                                    letterSpacing = 0.8.sp
                                )
                                Spacer(Modifier.height(6.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    cleanSub.split(" ").filter { it.isNotBlank() }.forEach { token ->
                                        Text(
                                            text = token,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = primaryText,
                                            lineHeight = 24.sp,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { onTapWordToSave(token, lastAiMsg.text) }
                                                .padding(horizontal = 1.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(softChipColor)
                                            .clickable { onReplay(lastAiMsg.text, false) }
                                            .padding(horizontal = 12.dp, vertical = 5.dp)
                                    ) {
                                        Icon(Icons.Rounded.VolumeUp, contentDescription = "Replay", modifier = Modifier.size(15.dp), tint = primaryText)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Replay", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = primaryText)
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(softChipColor)
                                            .clickable { onReplay(lastAiMsg.text, true) }
                                            .padding(horizontal = 12.dp, vertical = 5.dp)
                                    ) {
                                        Icon(Icons.Rounded.SlowMotionVideo, contentDescription = "Slow", modifier = Modifier.size(15.dp), tint = primaryText)
                                        Spacer(Modifier.width(4.dp))
                                        Text("0.7x", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = primaryText)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(18.dp))
                }
            } else {
                // ================= TRANSCRIPT CHAT VIEW =================
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        AloaOrb(
                            persona = settings.persona,
                            orbState = orbState,
                            audioLevel = audioLevel,
                            size = 96.dp,
                            onClick = {
                                if (orbState == OrbState.LISTENING) onStopOrPauseListening() else onRequestMicAndListen()
                            }
                        )
                        Text(
                            text = if (orbState == OrbState.LISTENING && partialTranscript.isNotBlank()) "\"$partialTranscript\"" else statusLabel,
                            fontSize = 12.sp,
                            color = if (orbState == OrbState.LISTENING) AccentCoral else mutedText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp)
                        )
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(conversation.messages, key = { it.id }) { msg ->
                        ChatBubbleItem(
                            message = msg,
                            isDark = isDark,
                            cardColor = cardColor,
                            userBubbleColor = userBubbleColor,
                            primaryText = primaryText,
                            mutedText = mutedText,
                            tipBgColor = tipBgColor,
                            tipTextColor = tipTextColor,
                            onReplay = onReplay,
                            onTapWord = { word -> onTapWordToSave(word, msg.text) }
                        )
                    }
                }
            }

            // Floating Translucent Bottom Dock so the VoiceBeam aurora shines brightly underneath & around it!
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Surface(
                    color = cardColor.copy(alpha = if (isDark) 0.78f else 0.88f),
                    shadowElevation = if (isDark) 0.dp else 6.dp,
                    shape = RoundedCornerShape(32.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isDark) Modifier.border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(32.dp))
                            else Modifier
                        )
                ) {
                    if (showKeyboardInput) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { showKeyboardInput = false }) {
                                Icon(Icons.Rounded.Mic, contentDescription = "Voice", tint = primaryText)
                            }
                            OutlinedTextField(
                                value = typedText,
                                onValueChange = { typedText = it },
                                placeholder = { Text("Type in English...", color = mutedText) },
                                singleLine = true,
                                shape = RoundedCornerShape(50),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = primaryText,
                                    unfocusedTextColor = primaryText,
                                    focusedBorderColor = AccentCoral,
                                    unfocusedBorderColor = mutedText.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            IconButton(
                                onClick = {
                                    if (typedText.isNotBlank()) {
                                        onSendTypedMessage(typedText)
                                        typedText = ""
                                    }
                                },
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(AccentCoral)
                            ) {
                                Icon(Icons.Rounded.Send, contentDescription = "Send", tint = Color.White)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    showTranscriptView = true
                                    showKeyboardInput = true
                                },
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(softChipColor)
                            ) {
                                Icon(Icons.Rounded.Keyboard, contentDescription = "Type", tint = primaryText)
                            }

                            // Primary Mic / Pause / Stop Button
                            val isListening = orbState == OrbState.LISTENING
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isListening -> AccentCoral
                                            isDark -> Color.White
                                            else -> PrimaryDark
                                        }
                                    )
                                    .clickable {
                                        if (isListening) onStopOrPauseListening() else onRequestMicAndListen()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = when {
                                        isListening && settings.handsfree -> Icons.Rounded.Pause
                                        isListening -> Icons.Rounded.Stop
                                        else -> Icons.Rounded.Mic
                                    },
                                    contentDescription = "Speak",
                                    tint = if (isListening || !isDark) Color.White else Color(0xFF0A0B0F),
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            TextButton(onClick = onEndConversation) {
                                Text("Finish", color = AccentCoral, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatBubbleItem(
    message: ChatMessage,
    isDark: Boolean,
    cardColor: Color,
    userBubbleColor: Color,
    primaryText: Color,
    mutedText: Color,
    tipBgColor: Color,
    tipTextColor: Color,
    onReplay: (String, Boolean) -> Unit,
    onTapWord: (String) -> Unit
) {
    val displayText = remember(message.text) {
        message.text.replace(Regex("\\[[^\\]]+\\]"), "").replace(Regex("\\s+"), " ").trim()
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (message.isUser) 20.dp else 6.dp,
                bottomEnd = if (message.isUser) 6.dp else 20.dp
            ),
            color = if (message.isUser) userBubbleColor else cardColor,
            shadowElevation = if (message.isUser || isDark) 0.dp else 1.dp,
            modifier = Modifier.widthIn(max = 310.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (message.isUser) {
                    Text(
                        text = message.text,
                        color = Color.White,
                        fontSize = 15.sp,
                        lineHeight = 21.sp
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        displayText.split(" ").filter { it.isNotBlank() }.forEach { token ->
                            Text(
                                text = token,
                                color = primaryText,
                                fontSize = 15.sp,
                                lineHeight = 22.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onTapWord(token) }
                                    .padding(horizontal = 1.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onReplay(message.text, false) }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = "Replay", modifier = Modifier.size(16.dp), tint = mutedText)
                            Spacer(Modifier.width(3.dp))
                            Text("Replay", fontSize = 11.sp, color = mutedText)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onReplay(message.text, true) }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Rounded.SlowMotionVideo, contentDescription = "Slow", modifier = Modifier.size(16.dp), tint = mutedText)
                            Spacer(Modifier.width(3.dp))
                            Text("0.7x", fontSize = 11.sp, color = mutedText)
                        }
                    }
                }
            }
        }

        if (message.isUser && !message.tutorFeedback.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = tipBgColor,
                modifier = Modifier.widthIn(max = 310.dp)
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        Icons.Rounded.TipsAndUpdates,
                        contentDescription = null,
                        tint = tipTextColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = message.tutorFeedback,
                        fontSize = 12.sp,
                        color = tipTextColor,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }
}
