package com.orba.app.ui.screens

import androidx.compose.foundation.background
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
    onEndConversation: () -> Unit
) {
    val listState = rememberLazyListState()
    var showTranscriptView by remember { mutableStateOf(!settings.handsfree) }
    var showKeyboardInput by remember { mutableStateOf(false) }
    var typedText by remember { mutableStateOf("") }

    LaunchedEffect(conversation.messages.size) {
        if (showTranscriptView && conversation.messages.isNotEmpty()) {
            listState.animateScrollToItem(conversation.messages.lastIndex)
        }
    }

    val statusLabel = when (orbState) {
        OrbState.LISTENING -> {
            if (settings.sttEngine == SttEngine.GROQ_WHISPER) {
                if (settings.handsfree) {
                    if (vadHearingSpeech) "Hearing you..." else "Listening... Just speak!"
                } else {
                    "Recording... Tap Stop to send"
                }
            } else if (partialTranscript.isNotBlank()) {
                "Hearing you..."
            } else if (settings.handsfree) {
                "Listening... Just speak!"
            } else {
                "Listening..."
            }
        }
        OrbState.THINKING -> conversation.thinkingStage ?: "Thinking..."
        OrbState.SPEAKING -> "Speaking... (Tap Orb to interrupt)"
        OrbState.IDLE -> {
            if (settings.handsfree && conversation.handsfreePaused) {
                "Handsfree paused — Tap Orb or Mic to resume"
            } else if (settings.handsfree) {
                "Handsfree ready — Tap Orb to talk"
            } else {
                "Tap mic or Orb to speak"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onEndConversation) {
                Icon(Icons.Rounded.Close, contentDescription = "End")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = conversation.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                val voiceTag = if (settings.ttsEngine == TtsEngine.GROQ_ORPHEUS) "Orpheus" else if (settings.ttsEngine == TtsEngine.OPENAI_TTS) "Cloud" else "Device"
                val sttTag = if (settings.sttEngine == SttEngine.GROQ_WHISPER) "Whisper" else "Android"
                Text(
                    text = "${settings.persona.displayName} • $voiceTag • $sttTag",
                    fontSize = 11.sp,
                    color = TextMuted,
                    maxLines = 1
                )
            }
            IconButton(onClick = { showTranscriptView = !showTranscriptView }) {
                Icon(
                    imageVector = if (showTranscriptView) Icons.Rounded.GraphicEq else Icons.Rounded.ChatBubbleOutline,
                    contentDescription = "Switch View",
                    tint = PrimaryDark
                )
            }
            FilterChip(
                selected = settings.handsfree,
                onClick = { onToggleHandsfree(!settings.handsfree) },
                label = { Text("Handsfree", fontSize = 11.sp) },
                leadingIcon = {
                    Icon(Icons.Rounded.HeadsetMic, contentDescription = null, modifier = Modifier.size(15.dp))
                }
            )
        }

        // Error/Status banner
        if (!conversation.statusBanner.isNullOrBlank()) {
            Surface(
                color = SoftCoralBg,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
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
            // ================= LIVE VOICE CALL VIEW (Aloa Face-to-Face Feel) =================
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
                    size = 195.dp,
                    onClick = {
                        if (orbState == OrbState.LISTENING) onStopOrPauseListening() else onRequestMicAndListen()
                    }
                )

                Spacer(Modifier.height(10.dp))

                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (orbState == OrbState.LISTENING) SoftCoralBg else SoftGrayCard
                ) {
                    Text(
                        text = statusLabel,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (orbState == OrbState.LISTENING) AccentCoral else PrimaryDark,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                    )
                }

                Spacer(Modifier.height(16.dp))

                // User's Spoken Text Card (Live partial OR last spoken sentence!)
                val userDisplay = when {
                    orbState == OrbState.LISTENING && partialTranscript.isNotBlank() -> partialTranscript
                    lastUserMsg != null -> lastUserMsg.text
                    else -> null
                }

                if (!userDisplay.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = PrimaryDark,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(
                                text = "YOU SAID",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White.copy(alpha = 0.6f),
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

                    // Tutor Coaching Tip attached right below what the user said
                    if (lastUserMsg != null && !lastUserMsg.tutorFeedback.isNullOrBlank() &&
                        !(orbState == OrbState.LISTENING && partialTranscript.isNotBlank())
                    ) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFFE8F5E9),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    Icons.Rounded.TipsAndUpdates,
                                    contentDescription = null,
                                    tint = Color(0xFF2E7D32),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = lastUserMsg.tutorFeedback,
                                    fontSize = 12.sp,
                                    color = Color(0xFF1B5E20),
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                // Orba's Spoken Subtitle Card (revealed in sync with voice playback!)
                if (lastAiMsg != null) {
                    val cleanSub = remember(lastAiMsg.text) {
                        lastAiMsg.text.replace(Regex("\\[[^\\]]+\\]"), "").replace(Regex("\\s+"), " ").trim()
                    }
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = SurfaceCard,
                        shadowElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = settings.persona.displayName.uppercase(),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextMuted,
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
                                        color = PrimaryDark,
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
                                        .background(SoftGrayCard)
                                        .clickable { onReplay(lastAiMsg.text, false) }
                                        .padding(horizontal = 12.dp, vertical = 5.dp)
                                ) {
                                    Icon(Icons.Rounded.VolumeUp, contentDescription = "Replay", modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Replay", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(SoftGrayCard)
                                        .clickable { onReplay(lastAiMsg.text, true) }
                                        .padding(horizontal = 12.dp, vertical = 5.dp)
                                ) {
                                    Icon(Icons.Rounded.SlowMotionVideo, contentDescription = "Slow", modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("0.7x", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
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
                        size = 104.dp,
                        onClick = {
                            if (orbState == OrbState.LISTENING) onStopOrPauseListening() else onRequestMicAndListen()
                        }
                    )
                    Text(
                        text = if (orbState == OrbState.LISTENING && partialTranscript.isNotBlank()) "\"$partialTranscript\"" else statusLabel,
                        fontSize = 12.sp,
                        color = if (orbState == OrbState.LISTENING) AccentCoral else TextMuted,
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
                        onReplay = onReplay,
                        onTapWord = { word -> onTapWordToSave(word, msg.text) }
                    )
                }
            }
        }

        // Bottom Controls (Voice or Keyboard)
        Surface(
            color = SurfaceCard,
            shadowElevation = 8.dp,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            if (showKeyboardInput) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showKeyboardInput = false }) {
                        Icon(Icons.Rounded.Mic, contentDescription = "Voice")
                    }
                    OutlinedTextField(
                        value = typedText,
                        onValueChange = { typedText = it },
                        placeholder = { Text("Type in English...") },
                        singleLine = true,
                        shape = RoundedCornerShape(50),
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
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(PrimaryDark)
                    ) {
                        Icon(Icons.Rounded.Send, contentDescription = "Send", tint = Color.White)
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            showTranscriptView = true
                            showKeyboardInput = true
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(SoftGrayCard)
                    ) {
                        Icon(Icons.Rounded.Keyboard, contentDescription = "Type")
                    }

                    // Primary Mic / Pause / Stop Button
                    val isListening = orbState == OrbState.LISTENING
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(if (isListening) AccentCoral else PrimaryDark)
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
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatBubbleItem(
    message: ChatMessage,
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
            color = if (message.isUser) PrimaryDark else SurfaceCard,
            shadowElevation = if (message.isUser) 0.dp else 1.dp,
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
                                color = PrimaryDark,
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
                            Icon(Icons.Rounded.VolumeUp, contentDescription = "Replay", modifier = Modifier.size(16.dp), tint = TextMuted)
                            Spacer(Modifier.width(3.dp))
                            Text("Replay", fontSize = 11.sp, color = TextMuted)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onReplay(message.text, true) }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Rounded.SlowMotionVideo, contentDescription = "Slow", modifier = Modifier.size(16.dp), tint = TextMuted)
                            Spacer(Modifier.width(3.dp))
                            Text("0.7x", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                }
            }
        }

        if (message.isUser && !message.tutorFeedback.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFFE8F5E9),
                modifier = Modifier.widthIn(max = 310.dp)
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        Icons.Rounded.TipsAndUpdates,
                        contentDescription = null,
                        tint = Color(0xFF2E7D32),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = message.tutorFeedback,
                        fontSize = 12.sp,
                        color = Color(0xFF1B5E20),
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }
}
