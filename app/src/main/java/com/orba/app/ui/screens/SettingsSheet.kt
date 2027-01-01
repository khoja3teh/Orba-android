package com.orba.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orba.app.model.*
import com.orba.app.ui.theme.*
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsBottomSheet(
    settings: AppSettings,
    connectionTestState: String?,
    ttsTestState: String?,
    availableModels: List<String>,
    isLoadingModels: Boolean,
    onDismiss: () -> Unit,
    onPreviewPersona: (PersonaId) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onTestConnection: () -> Unit,
    onTestVoice: () -> Unit,
    onFetchModels: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    var apiKeyVisible by remember { mutableStateOf(false) }
    var showAdvancedTts by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = WarmBackground,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Settings", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close")
                }
            }

            // 1. Voice & Persona Selector (with live voice preview!)
            Text("Voice Persona (tap to preview)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PersonaId.entries.forEach { persona ->
                    val selected = settings.persona == persona
                    val color = Color(persona.primaryColorHex)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) color.copy(alpha = 0.16f) else SurfaceCard,
                        modifier = Modifier
                            .weight(1f)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) color else Color(0xFFE5E2DA),
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onPreviewPersona(persona) }
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(color)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(persona.displayName, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 2. Voice Output (TTS Engine — Fixes Robotic Voice!)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = SurfaceCard
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Voice Output (Natural Neural TTS)", fontWeight = FontWeight.Bold, fontSize = 16.sp)

                    TtsEngine.entries.forEach { eng ->
                        val isSelected = settings.ttsEngine == eng
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) SoftCoralBg else SoftGrayCard)
                                .clickable {
                                    onUpdateSettings {
                                        val defaultModel = when (eng) {
                                            TtsEngine.GROQ_ORPHEUS -> "canopylabs/orpheus-v1-english"
                                            TtsEngine.OPENAI_TTS -> "tts-1"
                                            TtsEngine.ANDROID_LOCAL -> it.ttsModel
                                        }
                                        it.copy(ttsEngine = eng, ttsModel = defaultModel)
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(eng.displayName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(eng.subtitle, fontSize = 11.sp, color = TextMuted)
                            }
                        }
                    }

                    if (settings.ttsEngine == TtsEngine.GROQ_ORPHEUS) {
                        Text("Orpheus Voice Override (Auto matches each persona)", fontSize = 12.sp, color = TextMuted)
                        val voices = listOf("" to "Auto", "troy" to "troy", "hannah" to "hannah", "diana" to "diana", "daniel" to "daniel", "autumn" to "autumn", "austin" to "austin")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            voices.forEach { (id, label) ->
                                FilterChip(
                                    selected = settings.ttsCustomVoice.equals(id, ignoreCase = true),
                                    onClick = { onUpdateSettings { it.copy(ttsCustomVoice = id) } },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }
                    }

                    if (settings.ttsEngine != TtsEngine.ANDROID_LOCAL) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showAdvancedTts = !showAdvancedTts }
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Advanced Voice Options (Model / Separate Key)", fontSize = 12.sp, color = AccentCoral, fontWeight = FontWeight.SemiBold)
                            Icon(
                                if (showAdvancedTts) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = AccentCoral
                            )
                        }

                        if (showAdvancedTts) {
                            OutlinedTextField(
                                value = settings.ttsModel,
                                onValueChange = { m -> onUpdateSettings { it.copy(ttsModel = m) } },
                                label = { Text("TTS Model ID") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = settings.ttsCustomVoice,
                                onValueChange = { v -> onUpdateSettings { it.copy(ttsCustomVoice = v) } },
                                label = { Text("Custom Voice Name (blank = auto)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = settings.ttsApiKey,
                                onValueChange = { k -> onUpdateSettings { it.copy(ttsApiKey = k) } },
                                label = { Text("Separate Groq/TTS API Key (optional)") },
                                placeholder = { Text("Leave blank to reuse main API Key") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = settings.ttsBaseUrl,
                                onValueChange = { u -> onUpdateSettings { it.copy(ttsBaseUrl = u) } },
                                label = { Text("Separate TTS Worker URL (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    Button(
                        onClick = onTestVoice,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCoral),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Test Voice Now")
                    }

                    if (!ttsTestState.isNullOrBlank()) {
                        Text(
                            text = ttsTestState,
                            fontSize = 12.sp,
                            color = if (ttsTestState.startsWith("✅")) Color(0xFF2E7D32) else AccentCoral
                        )
                    }
                }
            }

            // 3. Voice Input (STT Engine: Android vs Groq Whisper)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = SurfaceCard
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Voice Input (Speech-to-Text)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    SttEngine.entries.forEach { stt ->
                        val isSelected = settings.sttEngine == stt
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) SoftCoralBg else SoftGrayCard)
                                .clickable { onUpdateSettings { it.copy(sttEngine = stt) } }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(stt.displayName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(stt.subtitle, fontSize = 11.sp, color = TextMuted)
                            }
                        }
                    }
                }
            }

            // 4. BYOK AI Chat Provider Configuration
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = SurfaceCard
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("AI Chat Engine (Bring Your Own Key)", fontWeight = FontWeight.Bold, fontSize = 16.sp)

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AiProvider.entries.forEach { prov ->
                            val isSelected = settings.provider == prov
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) SoftCoralBg else SoftGrayCard)
                                    .clickable {
                                        onUpdateSettings {
                                            it.copy(
                                                provider = prov,
                                                modelName = prov.defaultModel
                                            )
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = isSelected, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(prov.displayName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(prov.hint, fontSize = 11.sp, color = TextMuted)
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = settings.apiKey,
                        onValueChange = { key -> onUpdateSettings { it.copy(apiKey = key) } },
                        label = { Text("API Key") },
                        placeholder = { Text("Paste your free or paid API key") },
                        singleLine = true,
                        visualTransformation = if (apiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                                Text(if (apiKeyVisible) "Hide" else "Show", fontSize = 12.sp)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = settings.modelName,
                        onValueChange = { m -> onUpdateSettings { it.copy(modelName = m) } },
                        label = { Text("Chat Model Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedButton(
                        onClick = onFetchModels,
                        enabled = !isLoadingModels,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isLoadingModels) "Loading active models..." else "Load Active Models from API")
                    }

                    if (availableModels.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            availableModels.forEach { modelId ->
                                FilterChip(
                                    selected = settings.modelName == modelId,
                                    onClick = { onUpdateSettings { it.copy(modelName = modelId) } },
                                    label = { Text(modelId, fontSize = 11.sp) }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = settings.customBaseUrl,
                        onValueChange = { url -> onUpdateSettings { it.copy(customBaseUrl = url) } },
                        label = { Text("Custom Base URL / Cloudflare Worker (optional)") },
                        placeholder = { Text(settings.provider.defaultBaseUrl) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = onTestConnection,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryDark),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Test API Connection")
                    }

                    if (!connectionTestState.isNullOrBlank()) {
                        Text(
                            text = connectionTestState,
                            fontSize = 12.sp,
                            color = if (connectionTestState.startsWith("✅")) Color(0xFF2E7D32) else AccentCoral
                        )
                    }
                }
            }

            
            // VoiceBeam Glow Theme Picker (voice-glow presets)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = SurfaceCard
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("VoiceBeam Glow Effect", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VoiceBeamVariant.entries.forEach { variant ->
                            FilterChip(
                                selected = settings.voiceBeamVariant == variant,
                                onClick = { onUpdateSettings { it.copy(voiceBeamVariant = variant) } },
                                label = { Text(variant.displayName, fontSize = 12.sp) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dark Voice Call Screen", fontWeight = FontWeight.SemiBold)
                            Text("Makes the luminous VoiceBeam glow pop", fontSize = 12.sp, color = TextMuted)
                        }
                        Switch(
                            checked = settings.voiceCallDarkTheme,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(voiceCallDarkTheme = v) } }
                        )
                    }
                }
            }

            // 5. Conversation Toggles & Speed
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = SurfaceCard
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Handsfree Mode", fontWeight = FontWeight.SemiBold)
                            Text("Auto-open mic after Orba finishes speaking", fontSize = 12.sp, color = TextMuted)
                        }
                        Switch(
                            checked = settings.handsfree,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(handsfree = v) } }
                        )
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Tutor Feedback by Default", fontWeight = FontWeight.SemiBold)
                            Text("Show grammar & natural phrasing tips", fontSize = 12.sp, color = TextMuted)
                        }
                        Switch(
                            checked = settings.tutorModeDefault,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(tutorModeDefault = v) } }
                        )
                    }

                    HorizontalDivider()

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Speaking Speed", fontWeight = FontWeight.SemiBold)
                            Text(String.format(Locale.US, "%.2fx", settings.speechSpeed), color = AccentCoral, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = settings.speechSpeed,
                            onValueChange = { sp -> onUpdateSettings { it.copy(speechSpeed = sp) } },
                            valueRange = 0.70f..1.35f
                        )
                    }
                }
            }

            // 6. Local Backup & Restore
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = SurfaceCard
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Offline Data Backup (JSON)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(
                        "100% local storage, zero servers. Export or restore your words, sessions & progress anytime.",
                        fontSize = 12.sp,
                        color = TextMuted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onExportBackup,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export")
                        }
                        OutlinedButton(
                            onClick = onImportBackup,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Restore")
                        }
                    }
                }
            }
        }
    }
}
