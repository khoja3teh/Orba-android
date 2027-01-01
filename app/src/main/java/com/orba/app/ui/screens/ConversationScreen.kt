package com.orba.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
    partialTranscript: String,
    onRequestMicAndListen: () -> Unit,
    onStopListening: () -> Unit,
    onSendTypedMessage: (String) -> Unit,
    onReplay: (String, Boolean) -> Unit,
    onTapWordToSave: (String, String) -> Unit,
    onToggleHandsfree: (Boolean) -> Unit,
    onEndConversation: () -> Unit
) {
    val listState = rememberLazyListState()
    var showKeyboardInput by remember { mutableStateOf(false) }
    var typedText by remember { mutableStateOf("") }

    LaunchedEffect(conversation.messages.size) {
        if (conversation.messages.isNotEmpty()) {
            listState.animateScrollToItem(conversation.messages.lastIndex)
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
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onEndConversation) {
                Icon(Icons.Rounded.Close, contentDescription = "End")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = conversation.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                val voiceTag = if (settings.ttsEngine == TtsEngine.GROQ_ORPHEUS) "Orpheus Voice" else if (settings.ttsEngine == TtsEngine.OPENAI_TTS) "Cloud Voice" else "Device Voice"
                Text(
                    text = "${settings.persona.displayName} • $voiceTag • ${if (conversation.isTutorMode) "Tutor" else "Chat"}",
                    fontSize = 11.sp,
                    color = TextMuted,
                    maxLines = 1
                )
            }
            FilterChip(
                selected = settings.handsfree,
                onClick = { onToggleHandsfree(!settings.handsfree) },
                label = { Text("Handsfree", fontSize = 11.sp) },
                leadingIcon = {
                    Icon(Icons.Rounded.HeadsetMic, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            )
        }

        // Compact Animated Orb Header
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                AloaOrb(
                    persona = settings.persona,
                    orbState = orbState,
                    audioLevel = audioLevel,
                    size = 112.dp,
                    onClick = {
                        if (orbState == OrbState.LISTENING) onStopListening() else onRequestMicAndListen()
                    }
                )
                Text(
                    text = when (orbState) {
                        OrbState.LISTENING -> {
                            if (settings.sttEngine == SttEngine.GROQ_WHISPER) {
                                "Recording (Whisper)... Tap Stop to send"
                            } else if (partialTranscript.isNotBlank()) {
                                "\"$partialTranscript\""
                            } else {
                                "Listening..."
                            }
                        }
                        OrbState.THINKING -> "Thinking..."
                        OrbState.SPEAKING -> "Speaking..."
                        OrbState.IDLE -> "Tap mic or Orb to speak • Tap any word to save"
                    },
                    fontSize = 12.sp,
                    color = if (orbState == OrbState.LISTENING) AccentCoral else TextMuted,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp)
                )
            }
        }

        // Error/Status banner
        if (!conversation.statusBanner.isNullOrBlank()) {
            Surface(
                color = SoftCoralBg,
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

        // Chat Transcript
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
                        onClick = { showKeyboardInput = true },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(SoftGrayCard)
                    ) {
                        Icon(Icons.Rounded.Keyboard, contentDescription = "Type")
                    }

                    // Primary Mic / Stop Button
                    val isListening = orbState == OrbState.LISTENING
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(if (isListening) AccentCoral else PrimaryDark)
                            .clickable {
                                if (isListening) onStopListening() else onRequestMicAndListen()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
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
