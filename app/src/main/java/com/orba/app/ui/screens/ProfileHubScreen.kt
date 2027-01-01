package com.orba.app.ui.screens

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orba.app.model.*
import com.orba.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private enum class HubSubScreen(val title: String) {
    AI_ENGINE("AI Engine & API Key"),
    VOICE_PERSONA("Voice & Persona"),
    SPEECH_INPUT("Speech Input (Mic)"),
    BADGES("Badges & Milestones"),
    APPEARANCE("Appearance & Behavior"),
    LEVEL("English Level"),
    BACKUP("Offline Data & Backup"),
    HELP("Quick Guide & FAQ"),
    PRIVACY("Privacy & Zero-Server")
}

private data class OrbaBadge(
    val emoji: String,
    val name: String,
    val description: String,
    val earned: Boolean,
    val tintLight: Color,
    val tintDark: Color
)

private sealed class HubSheet {
    data object EditProfile : HubSheet()
    data class BadgeDetail(val badge: OrbaBadge) : HubSheet()
    data object ResetConfirm : HubSheet()
}

private val ProfileEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val AvatarSwatches = listOf(
    0xFF2F5BFFL,
    0xFF1C1C1EL,
    0xFF5A5A60L,
    0xFF8D8D93L,
    0xFFC4A484L,
    0xFF7A8B7AL,
    0xFFB07A6AL
)
private val EnglishLevels = listOf(
    "Beginner (A2)",
    "Intermediate (B1)",
    "Upper-Intermediate (B2)",
    "Advanced (C1)"
)

@Composable
fun ProfileHubScreen(
    appData: AppData,
    connectionTestState: String?,
    ttsTestState: String?,
    availableModels: List<String>,
    isLoadingModels: Boolean,
    onClose: () -> Unit,
    onPreviewPersona: (PersonaId) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onTestConnection: () -> Unit,
    onTestVoice: () -> Unit,
    onFetchModels: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onResetLocalData: () -> Unit
) {
    val c = LocalOrbaColors.current
    val settings = appData.settings
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    fun tick() {
        if (settings.hapticsEnabled) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    var containerWidthPx by remember { mutableIntStateOf(1080) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var activeSub by remember { mutableStateOf<HubSubScreen?>(null) }
    val subAnim = remember { Animatable(0f) }

    var activeSheet by remember { mutableStateOf<HubSheet?>(null) }
    val sheetAnim = remember { Animatable(0f) }

    var hubToast by remember { mutableStateOf<String?>(null) }
    fun showHubToast(msg: String) {
        hubToast = msg
    }
    LaunchedEffect(hubToast) {
        if (hubToast != null) {
            delay(2000L)
            hubToast = null
        }
    }

    fun openSub(sub: HubSubScreen) {
        tick()
        activeSub = sub
        scope.launch {
            subAnim.snapTo(0f)
            subAnim.animateTo(1f, animationSpec = tween(450, easing = ProfileEase))
        }
    }

    fun closeSub() {
        tick()
        scope.launch {
            subAnim.animateTo(0f, animationSpec = tween(420, easing = ProfileEase))
            activeSub = null
        }
    }

    fun openSheet(sh: HubSheet) {
        tick()
        activeSheet = sh
        scope.launch {
            sheetAnim.snapTo(0f)
            sheetAnim.animateTo(1f, animationSpec = tween(420, easing = ProfileEase))
        }
    }

    fun closeSheet() {
        scope.launch {
            sheetAnim.animateTo(0f, animationSpec = tween(280, easing = ProfileEase))
            activeSheet = null
        }
    }

    BackHandler {
        when {
            activeSheet != null -> closeSheet()
            activeSub != null -> closeSub()
            searchOpen -> {
                searchOpen = false
                searchQuery = ""
            }
            else -> onClose()
        }
    }

    // Compute real badges from user's local learning stats
    val totalWordsSpoken = remember(appData.sessions) { appData.sessions.sumOf { it.wordsSpoken } }
    val badges = remember(appData.sessions.size, appData.streakDays, totalWordsSpoken, appData.words.size, appData.completedLessonIds.size) {
        listOf(
            OrbaBadge("🌱", "First Chat", "Complete your very first speaking session.", appData.sessions.isNotEmpty(), Color(0xFFE5F6EA), Color(0xFF1A2F22)),
            OrbaBadge("🔥", "3-Day Streak", "Practice speaking 3 days in a row.", appData.streakDays >= 3, Color(0xFFFDE9E2), Color(0xFF33201B)),
            OrbaBadge("🗣️", "100 Words", "Speak at least 100 words across sessions.", totalWordsSpoken >= 100, Color(0xFFE6EFFF), Color(0xFF1B2438)),
            OrbaBadge("📚", "Vocab Builder", "Save 5 or more words to your decks.", appData.words.size >= 5, Color(0xFFFFF3D6), Color(0xFF332B19)),
            OrbaBadge("🎓", "Course Starter", "Finish your first guided course lesson.", appData.completedLessonIds.isNotEmpty(), Color(0xFFF0E7FF), Color(0xFF281F36)),
            OrbaBadge("🏆", "Fluent 500", "Reach 500 total spoken words.", totalWordsSpoken >= 500, Color(0xFFE2F7F6), Color(0xFF192E2D))
        )
    }
    val earnedBadgesCount = badges.count { it.earned }

    val q = if (searchOpen) searchQuery.trim() else ""
    fun matches(vararg haystacks: String): Boolean {
        if (q.isEmpty()) return true
        return haystacks.any { it.contains(q, ignoreCase = true) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .onSizeChanged { containerWidthPx = it.width.coerceAtLeast(1) }
    ) {
        // ============================================================
        // MAIN PROFILE HUB PAGE (shifts 26% left & dims to 0.6 when sub-screen opens)
        // ============================================================
        val mainShift = -containerWidthPx * 0.26f * subAnim.value
        val mainAlpha = 1f - 0.40f * subAnim.value

        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = mainShift
                    alpha = mainAlpha
                }
        ) {
            // Top Bar (52dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!searchOpen) {
                    IconButton(onClick = {
                        tick()
                        onClose()
                    }) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = c.ink, modifier = Modifier.size(22.dp))
                    }
                    Text(
                        text = "My Profile",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.ink,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        tick()
                        searchOpen = true
                    }) {
                        Icon(Icons.Rounded.Search, contentDescription = "Search", tint = c.ink, modifier = Modifier.size(22.dp))
                    }
                } else {
                    // 44dp Pill Search Input
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(c.card)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = c.mute, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (searchQuery.isEmpty()) {
                                Text("Search settings", fontSize = 15.sp, color = c.mute)
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = c.ink, fontSize = 15.sp),
                                cursorBrush = SolidColor(c.accent),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Clear",
                                tint = c.mute,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable { searchQuery = "" }
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = {
                        tick()
                        searchOpen = false
                        searchQuery = ""
                    }) {
                        Text("Cancel", color = c.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
            ) {
                if (q.isEmpty()) {
                    Spacer(Modifier.height(10.dp))

                    // Profile Card (radius 20dp, no drop shadow)
                    HubPressCard(
                        color = c.card,
                        radius = 20.dp,
                        onClick = { openSheet(HubSheet.EditProfile) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 46dp Avatar in chosen accent swatch with initials
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(Color(settings.avatarColorHex)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = computeInitials(settings.userName),
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(Modifier.width(13.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = settings.userName.ifBlank { "Orba Learner" },
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = c.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "${settings.userSubtitle.ifBlank { settings.userLevel }} · ${appData.streakDays}d streak",
                                    fontSize = 13.sp,
                                    color = c.mute,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                Icons.Outlined.Edit,
                                contentDescription = "Edit Profile",
                                tint = c.mute,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Breathing Star BYOK Status Row (radius 20dp)
                    val isKeySet = settings.apiKey.isNotBlank()
                    HubPressCard(
                        color = c.card,
                        radius = 20.dp,
                        onClick = { openSub(HubSubScreen.AI_ENGINE) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BreathingStarIcon(
                                color = if (isKeySet) c.accent else c.ink,
                                size = 26.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isKeySet) "BYOK Ready · ${shortProviderName(settings.provider)}" else "Connect AI Engine",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (isKeySet) settings.effectiveModel() else "Add your free Groq or Gemini key",
                                    fontSize = 13.sp,
                                    color = c.mute,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            if (!isKeySet) {
                                // Blue Setup Pill (34dp tall)
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(17.dp))
                                        .background(c.accent)
                                        .padding(horizontal = 16.dp)
                                ) {
                                    Text(
                                        text = "Setup",
                                        color = Color.White,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Manage", fontSize = 13.5.sp, color = c.mute, fontWeight = FontWeight.Medium)
                                    Spacer(Modifier.width(2.dp))
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.mute, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                // Build filterable rows
                val showAiRow = matches("AI Engine & API Key", "groq", "gemini", "openrouter", "worker", "model", "api", "key")
                val showVoiceRow = matches("Voice & Persona", "orpheus", "tts", "crazy", "cute", "mean", "speed", "sound")
                val showMicRow = matches("Speech Input (Mic)", "whisper", "stt", "microphone", "vad")
                val showBadgesRow = matches("Badges & Milestones", "streak", "achievements")
                val showHandsfreeRow = matches("Handsfree Mode", "auto", "call", "continuous")
                val hasGeneral = showAiRow || showVoiceRow || showMicRow || showBadgesRow || showHandsfreeRow

                val showAppearanceRow = matches("Appearance & Behavior", "dark", "light", "theme", "tutor", "haptics")
                val showLevelRow = matches("English Level", "language", "beginner", "intermediate", "advanced")
                val showBackupRow = matches("Offline Data & Backup", "json", "export", "restore", "import")
                val hasPrefs = showAppearanceRow || showLevelRow || showBackupRow

                val showHelpRow = matches("Quick Guide & FAQ", "help", "support", "vpn", "cloudflare")
                val showPrivacyRow = matches("Privacy & Zero-Server", "policy", "local", "security")
                val hasSupport = showHelpRow || showPrivacyRow

                if (!hasGeneral && !hasPrefs && !hasSupport) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 72.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("No settings match \"$q\"", color = c.mute, fontSize = 15.sp)
                    }
                } else {
                    if (hasGeneral) {
                        HubSectionHeading("General", c)
                        HubSectionCard(c) {
                            var first = true
                            if (showAiRow) {
                                HubRowItem(
                                    icon = Icons.Outlined.Hub,
                                    title = "AI Engine & API Key",
                                    query = q,
                                    value = if (settings.apiKey.isNotBlank()) shortProviderName(settings.provider) else "Not set",
                                    c = c,
                                    onClick = { openSub(HubSubScreen.AI_ENGINE) }
                                )
                                first = false
                            }
                            if (showVoiceRow) {
                                if (!first) HubRowDivider(c)
                                HubRowItem(
                                    icon = Icons.Outlined.GraphicEq,
                                    title = "Voice & Persona",
                                    query = q,
                                    value = "${settings.persona.displayName} · ${shortTtsName(settings.ttsEngine)}",
                                    c = c,
                                    onClick = { openSub(HubSubScreen.VOICE_PERSONA) }
                                )
                                first = false
                            }
                            if (showMicRow) {
                                if (!first) HubRowDivider(c)
                                HubRowItem(
                                    icon = Icons.Outlined.Mic,
                                    title = "Speech Input (Mic)",
                                    query = q,
                                    value = if (settings.sttEngine == SttEngine.GROQ_WHISPER) "Whisper VAD" else "Android",
                                    c = c,
                                    onClick = { openSub(HubSubScreen.SPEECH_INPUT) }
                                )
                                first = false
                            }
                            if (showBadgesRow) {
                                if (!first) HubRowDivider(c)
                                HubRowItem(
                                    icon = Icons.Outlined.WorkspacePremium,
                                    title = "Badges & Milestones",
                                    query = q,
                                    value = "$earnedBadgesCount/${badges.size}",
                                    c = c,
                                    onClick = { openSub(HubSubScreen.BADGES) }
                                )
                                first = false
                            }
                            if (showHandsfreeRow) {
                                if (!first) HubRowDivider(c)
                                HubSwitchRow(
                                    icon = Icons.Outlined.HeadsetMic,
                                    title = "Handsfree Mode",
                                    query = q,
                                    checked = settings.handsfree,
                                    c = c,
                                    onToggle = { on ->
                                        tick()
                                        onUpdateSettings { it.copy(handsfree = on) }
                                        showHubToast(if (on) "Handsfree Live is on" else "Handsfree Live is off")
                                    }
                                )
                            }
                        }
                    }

                    if (hasPrefs) {
                        HubSectionHeading("Preferences", c)
                        HubSectionCard(c) {
                            var first = true
                            if (showAppearanceRow) {
                                HubRowItem(
                                    icon = Icons.Outlined.Tune,
                                    title = "Appearance & Behavior",
                                    query = q,
                                    value = settings.appearance.displayName,
                                    c = c,
                                    onClick = { openSub(HubSubScreen.APPEARANCE) }
                                )
                                first = false
                            }
                            if (showLevelRow) {
                                if (!first) HubRowDivider(c)
                                HubRowItem(
                                    icon = Icons.Outlined.Language,
                                    title = "English Level",
                                    query = q,
                                    value = settings.userLevel.substringBefore(" "),
                                    c = c,
                                    onClick = { openSub(HubSubScreen.LEVEL) }
                                )
                                first = false
                            }
                            if (showBackupRow) {
                                if (!first) HubRowDivider(c)
                                HubRowItem(
                                    icon = Icons.Outlined.CloudDone,
                                    title = "Offline Data & Backup",
                                    query = q,
                                    value = "${appData.words.size} words",
                                    c = c,
                                    onClick = { openSub(HubSubScreen.BACKUP) }
                                )
                            }
                        }
                    }

                    if (hasSupport) {
                        HubSectionHeading("Support", c)
                        HubSectionCard(c) {
                            var first = true
                            if (showHelpRow) {
                                HubRowItem(
                                    icon = Icons.Outlined.HelpOutline,
                                    title = "Quick Guide & FAQ",
                                    query = q,
                                    value = null,
                                    c = c,
                                    onClick = { openSub(HubSubScreen.HELP) }
                                )
                                first = false
                            }
                            if (showPrivacyRow) {
                                if (!first) HubRowDivider(c)
                                HubRowItem(
                                    icon = Icons.Outlined.Shield,
                                    title = "Privacy & Zero-Server",
                                    query = q,
                                    value = null,
                                    c = c,
                                    onClick = { openSub(HubSubScreen.PRIVACY) }
                                )
                            }
                        }
                    }
                }

                if (q.isEmpty()) {
                    Spacer(Modifier.height(26.dp))

                    // Full-width ink action pill (54dp tall, radius 27dp)
                    HubPressCard(
                        color = c.ink,
                        radius = 27.dp,
                        onClick = {
                            tick()
                            onExportBackup()
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.CloudDownload,
                                contentDescription = null,
                                tint = c.bg,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Export Local Backup",
                                color = c.bg,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Red reset button + Version footer
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Reset all local data",
                            color = DangerRed,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { openSheet(HubSheet.ResetConfirm) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Version 1.6.1 · Zero-Server BYOK",
                        fontSize = 12.sp,
                        color = c.mute,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(40.dp))
            }
        }

        // ============================================================
        // SLIDE-IN SUB-SCREEN OVERLAY (from right, 450ms bezier(.22,1,.36,1))
        // ============================================================
        val subScreen = activeSub
        if (subScreen != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = containerWidthPx * (1f - subAnim.value)
                    }
                    .background(c.bg)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Sub-screen 52dp Top Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { closeSub() }) {
                            Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = c.ink, modifier = Modifier.size(22.dp))
                        }
                        Text(
                            text = subScreen.title,
                            fontSize = 17.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.ink,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(48.dp))
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        when (subScreen) {
                            HubSubScreen.AI_ENGINE -> AiEngineSubScreen(
                                settings = settings,
                                connectionTestState = connectionTestState,
                                availableModels = availableModels,
                                isLoadingModels = isLoadingModels,
                                c = c,
                                onTick = ::tick,
                                onUpdateSettings = onUpdateSettings,
                                onFetchModels = onFetchModels,
                                onTestConnection = onTestConnection
                            )
                            HubSubScreen.VOICE_PERSONA -> VoicePersonaSubScreen(
                                settings = settings,
                                ttsTestState = ttsTestState,
                                c = c,
                                onTick = ::tick,
                                onPreviewPersona = onPreviewPersona,
                                onUpdateSettings = onUpdateSettings,
                                onTestVoice = onTestVoice
                            )
                            HubSubScreen.SPEECH_INPUT -> SpeechInputSubScreen(
                                settings = settings,
                                c = c,
                                onTick = ::tick,
                                onUpdateSettings = onUpdateSettings
                            )
                            HubSubScreen.BADGES -> BadgesSubScreen(
                                badges = badges,
                                earnedCount = earnedBadgesCount,
                                c = c,
                                onTapBadge = { b -> openSheet(HubSheet.BadgeDetail(b)) }
                            )
                            HubSubScreen.APPEARANCE -> AppearanceSubScreen(
                                settings = settings,
                                c = c,
                                onTick = ::tick,
                                onUpdateSettings = onUpdateSettings,
                                onToast = ::showHubToast
                            )
                            HubSubScreen.LEVEL -> LevelPickerSubScreen(
                                currentLevel = settings.userLevel,
                                c = c,
                                onPick = { lvl ->
                                    tick()
                                    onUpdateSettings { it.copy(userLevel = lvl) }
                                    showHubToast("Level set to $lvl")
                                    closeSub()
                                }
                            )
                            HubSubScreen.BACKUP -> BackupSubScreen(
                                appData = appData,
                                c = c,
                                onExport = {
                                    tick()
                                    onExportBackup()
                                },
                                onImport = {
                                    tick()
                                    onImportBackup()
                                },
                                onResetRequest = { openSheet(HubSheet.ResetConfirm) }
                            )
                            HubSubScreen.HELP -> HelpFaqSubScreen(c = c, onTick = ::tick)
                            HubSubScreen.PRIVACY -> PrivacySubScreen(c = c)
                        }
                        Spacer(Modifier.height(32.dp))
                    }
                }
            }
        }

        // ============================================================
        // BOTTOM SHEETS (radius 38dp over 0.42 scrim)
        // ============================================================
        val sheet = activeSheet
        if (sheet != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f * sheetAnim.value))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { closeSheet() }
                    )
            ) {
                val sheetShiftPx = with(LocalDensity.current) { 320.dp.toPx() } * (1f - sheetAnim.value)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .graphicsLayer { translationY = sheetShiftPx }
                        .clip(RoundedCornerShape(topStart = 38.dp, topEnd = 38.dp))
                        .background(c.bg)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                        .padding(horizontal = 22.dp, vertical = 14.dp)
                        .navigationBarsPadding()
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .width(38.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(c.switchOff)
                        )
                        Spacer(Modifier.height(18.dp))

                        when (sheet) {
                            is HubSheet.EditProfile -> EditProfileSheetContent(
                                settings = settings,
                                c = c,
                                onTick = ::tick,
                                onSave = { name, subtitle, colorHex ->
                                    onUpdateSettings {
                                        it.copy(
                                            userName = name,
                                            userSubtitle = subtitle,
                                            avatarColorHex = colorHex
                                        )
                                    }
                                    showHubToast("Profile updated")
                                    closeSheet()
                                },
                                onCancel = { closeSheet() }
                            )

                            is HubSheet.BadgeDetail -> BadgeDetailSheetContent(
                                badge = sheet.badge,
                                c = c,
                                onClose = { closeSheet() }
                            )

                            is HubSheet.ResetConfirm -> ResetConfirmSheetContent(
                                c = c,
                                onConfirmDelete = {
                                    tick()
                                    onResetLocalData()
                                    closeSheet()
                                    if (activeSub != null) closeSub()
                                },
                                onCancel = { closeSheet() }
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }

        // Sleek floating bottom toast pill
        AnimatedVisibility(
            visible = hubToast != null,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 26.dp, start = 24.dp, end = 24.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(c.ink)
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = hubToast.orEmpty(),
                    color = c.bg,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

// ============================================================
// SUB-SCREENS
// ============================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiEngineSubScreen(
    settings: AppSettings,
    connectionTestState: String?,
    availableModels: List<String>,
    isLoadingModels: Boolean,
    c: OrbaPalette,
    onTick: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onFetchModels: () -> Unit,
    onTestConnection: () -> Unit
) {
    var apiKeyVisible by remember { mutableStateOf(false) }

    Text("Provider", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
    HubSectionCard(c) {
        AiProvider.entries.forEachIndexed { idx, prov ->
            if (idx > 0) HubRowDivider(c)
            val selected = settings.provider == prov
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onTick()
                        onUpdateSettings { it.copy(provider = prov, modelName = prov.defaultModel) }
                    }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(prov.displayName, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.ink)
                    Text(prov.hint, fontSize = 12.sp, color = c.mute)
                }
                if (selected) {
                    Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = c.accent, modifier = Modifier.size(20.dp))
                }
            }
        }
    }

    Text("Credentials & Endpoint", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
    HubSectionCard(c) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = settings.apiKey,
                onValueChange = { k -> onUpdateSettings { it.copy(apiKey = k) } },
                label = { Text("API Key") },
                placeholder = { Text("Paste your free or paid key") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                visualTransformation = if (apiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    TextButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                        Text(if (apiKeyVisible) "Hide" else "Show", color = c.accent, fontSize = 12.sp)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = settings.modelName,
                onValueChange = { m -> onUpdateSettings { it.copy(modelName = m) } },
                label = { Text("Chat Model Name") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            HubPressCard(color = c.chip, radius = 14.dp, onClick = {
                if (!isLoadingModels) {
                    onTick()
                    onFetchModels()
                }
            }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = c.ink, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (isLoadingModels) "Loading active models..." else "Load Active Models from API",
                        color = c.ink,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (availableModels.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    availableModels.forEach { modelId ->
                        val active = settings.modelName == modelId
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) c.accent else c.chip)
                                .clickable {
                                    onTick()
                                    onUpdateSettings { it.copy(modelName = modelId) }
                                }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = modelId,
                                fontSize = 11.5.sp,
                                color = if (active) Color.White else c.text,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = settings.customBaseUrl,
                onValueChange = { url -> onUpdateSettings { it.copy(customBaseUrl = url) } },
                label = { Text("Custom Base URL / Cloudflare Worker (optional)") },
                placeholder = { Text(settings.provider.defaultBaseUrl) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            HubPressCard(color = c.accent, radius = 25.dp, onClick = {
                onTick()
                onTestConnection()
            }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Test API Connection", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (!connectionTestState.isNullOrBlank()) {
                Text(
                    text = connectionTestState,
                    fontSize = 12.5.sp,
                    color = if (connectionTestState.startsWith("✅")) Color(0xFF22C55E) else DangerRed
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoicePersonaSubScreen(
    settings: AppSettings,
    ttsTestState: String?,
    c: OrbaPalette,
    onTick: () -> Unit,
    onPreviewPersona: (PersonaId) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onTestVoice: () -> Unit
) {
    var showAdvanced by remember { mutableStateOf(false) }

    Text("Persona (tap to preview voice)", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PersonaId.entries.forEach { persona ->
            val selected = settings.persona == persona
            val pColor = Color(persona.primaryColorHex)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (selected) pColor.copy(alpha = 0.14f) else c.card)
                    .border(
                        width = if (selected) 1.5.dp else 0.dp,
                        color = if (selected) pColor else Color.Transparent,
                        shape = RoundedCornerShape(18.dp)
                    )
                    .clickable {
                        onTick()
                        onPreviewPersona(persona)
                    }
                    .padding(vertical = 12.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(pColor)
                )
                Spacer(Modifier.height(7.dp))
                Text(persona.displayName, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
            }
        }
    }

    Text("Voice Engine", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
    HubSectionCard(c) {
        TtsEngine.entries.forEachIndexed { idx, eng ->
            if (idx > 0) HubRowDivider(c)
            val selected = settings.ttsEngine == eng
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onTick()
                        onUpdateSettings {
                            val defaultModel = when (eng) {
                                TtsEngine.GROQ_ORPHEUS -> "canopylabs/orpheus-v1-english"
                                TtsEngine.OPENAI_TTS -> "tts-1"
                                TtsEngine.ANDROID_LOCAL -> it.ttsModel
                            }
                            it.copy(ttsEngine = eng, ttsModel = defaultModel)
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(eng.displayName, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.ink)
                    Text(eng.subtitle, fontSize = 12.sp, color = c.mute)
                }
                if (selected) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(20.dp))
                }
            }
        }
    }

    if (settings.ttsEngine == TtsEngine.GROQ_ORPHEUS) {
        Text("Orpheus Voice", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
        val voices = listOf("" to "Auto", "troy" to "troy", "hannah" to "hannah", "diana" to "diana", "daniel" to "daniel", "autumn" to "autumn", "austin" to "austin")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            voices.forEach { (id, label) ->
                val active = settings.ttsCustomVoice.equals(id, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) c.accent else c.card)
                        .clickable {
                            onTick()
                            onUpdateSettings { it.copy(ttsCustomVoice = id) }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(label, fontSize = 13.sp, color = if (active) Color.White else c.text, fontWeight = FontWeight.Medium)
                }
            }
        }
    }

    HubSectionCard(c) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Speaking Speed", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.ink)
                Text(String.format(Locale.US, "%.2fx", settings.speechSpeed), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.accent)
            }
            Slider(
                value = settings.speechSpeed,
                onValueChange = { sp -> onUpdateSettings { it.copy(speechSpeed = sp) } },
                valueRange = 0.70f..1.35f,
                colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent)
            )

            if (settings.ttsEngine != TtsEngine.ANDROID_LOCAL) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAdvanced = !showAdvanced }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Advanced Voice Options", fontSize = 13.sp, color = c.accent, fontWeight = FontWeight.Medium)
                    Icon(if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = c.accent)
                }
                if (showAdvanced) {
                    OutlinedTextField(
                        value = settings.ttsModel,
                        onValueChange = { m -> onUpdateSettings { it.copy(ttsModel = m) } },
                        label = { Text("TTS Model ID") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = settings.ttsApiKey,
                        onValueChange = { k -> onUpdateSettings { it.copy(ttsApiKey = k) } },
                        label = { Text("Separate TTS API Key (optional)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = settings.ttsBaseUrl,
                        onValueChange = { u -> onUpdateSettings { it.copy(ttsBaseUrl = u) } },
                        label = { Text("Separate TTS Worker URL (optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            HubPressCard(color = c.accent, radius = 25.dp, onClick = {
                onTick()
                onTestVoice()
            }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Test Voice Now", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (!ttsTestState.isNullOrBlank()) {
                Text(
                    text = ttsTestState,
                    fontSize = 12.5.sp,
                    color = if (ttsTestState.startsWith("✅")) Color(0xFF22C55E) else DangerRed
                )
            }
        }
    }
}

@Composable
private fun SpeechInputSubScreen(
    settings: AppSettings,
    c: OrbaPalette,
    onTick: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    Text("Recognition Engine", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
    HubSectionCard(c) {
        SttEngine.entries.forEachIndexed { idx, stt ->
            if (idx > 0) HubRowDivider(c)
            val selected = settings.sttEngine == stt
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onTick()
                        onUpdateSettings { it.copy(sttEngine = stt) }
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stt.displayName, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.ink)
                    Spacer(Modifier.height(2.dp))
                    Text(stt.subtitle, fontSize = 12.sp, color = c.mute)
                }
                if (selected) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(20.dp))
                }
            }
        }
    }

    if (settings.sttEngine == SttEngine.GROQ_WHISPER) {
        HubSectionCard(c) {
            Column(modifier = Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = settings.whisperModel,
                    onValueChange = { m -> onUpdateSettings { it.copy(whisperModel = m) } },
                    label = { Text("Whisper Model ID") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun BadgesSubScreen(
    badges: List<OrbaBadge>,
    earnedCount: Int,
    c: OrbaPalette,
    onTapBadge: (OrbaBadge) -> Unit
) {
    Text(
        text = "$earnedCount of ${badges.size} earned",
        fontSize = 14.sp,
        color = c.mute
    )
    // 3-column badge grid (locked ones fade to 0.45!)
    val rows = badges.chunked(3)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowItems.forEach { badge ->
                    val bg = if (c.isDark) badge.tintDark else badge.tintLight
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .alpha(if (badge.earned) 1f else 0.45f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(bg)
                            .clickable { onTapBadge(badge) }
                            .padding(vertical = 18.dp, horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(badge.emoji, fontSize = 32.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = badge.name,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.ink,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                repeat(3 - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun AppearanceSubScreen(
    settings: AppSettings,
    c: OrbaPalette,
    onTick: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onToast: (String) -> Unit
) {
    Text("Theme", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(c.card)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        AppAppearance.entries.forEach { ap ->
            val selected = settings.appearance == ap
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) c.ink else Color.Transparent)
                    .clickable {
                        onTick()
                        onUpdateSettings { it.copy(appearance = ap) }
                        onToast("Appearance: ${ap.displayName}")
                    }
            ) {
                Text(
                    text = ap.displayName,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) c.bg else c.mute
                )
            }
        }
    }

    Text("Behavior", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
    HubSectionCard(c) {
        HubSwitchRow(
            icon = Icons.Outlined.TipsAndUpdates,
            title = "Tutor Feedback by Default",
            query = "",
            checked = settings.tutorModeDefault,
            c = c,
            onToggle = { v ->
                onTick()
                onUpdateSettings { it.copy(tutorModeDefault = v) }
            }
        )
        HubRowDivider(c)
        HubSwitchRow(
            icon = Icons.Outlined.Vibration,
            title = "Haptic Feedback",
            query = "",
            checked = settings.hapticsEnabled,
            c = c,
            onToggle = { v ->
                onUpdateSettings { it.copy(hapticsEnabled = v) }
                onToast(if (v) "Haptics enabled" else "Haptics off")
            }
        )
    }
}

@Composable
private fun LevelPickerSubScreen(
    currentLevel: String,
    c: OrbaPalette,
    onPick: (String) -> Unit
) {
    HubSectionCard(c) {
        EnglishLevels.forEachIndexed { idx, lvl ->
            if (idx > 0) HubRowDivider(c)
            val selected = currentLevel == lvl
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clickable { onPick(lvl) }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(lvl, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.ink, modifier = Modifier.weight(1f))
                if (selected) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun BackupSubScreen(
    appData: AppData,
    c: OrbaPalette,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onResetRequest: () -> Unit
) {
    HubSectionCard(c) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Local Storage Summary", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
            Text(
                text = "${appData.sessions.size} practice sessions · ${appData.words.size} saved words · ${appData.decks.size} decks · ${appData.completedLessonIds.size} completed lessons.",
                fontSize = 13.5.sp,
                color = c.mute,
                lineHeight = 20.sp
            )
            Text(
                text = "Exported JSON files exclude your API key by default for safety.",
                fontSize = 12.5.sp,
                color = c.mute
            )
        }
    }

    HubPressCard(color = c.ink, radius = 25.dp, onClick = onExport) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = c.bg, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
            Text("Export Backup (.json)", color = c.bg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    HubPressCard(color = c.card, radius = 25.dp, onClick = onImport) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = c.ink, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
            Text("Restore from Backup", color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    Spacer(Modifier.height(8.dp))
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text = "Reset all local data",
            color = DangerRed,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable { onResetRequest() }
                .padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun HelpFaqSubScreen(c: OrbaPalette, onTick: () -> Unit) {
    val faqs = remember {
        listOf(
            "How do I get a free API key?" to "Create a free account at console.groq.com (fastest for voice + Orpheus TTS + Whisper) or aistudio.google.com (Gemini), generate an API key, and paste it in AI Engine & API Key.",
            "How do I use Orba without a VPN?" to "Deploy the included cloudflare-worker/worker.js on Cloudflare Workers (free tier) and enter https://YOUR-WORKER.workers.dev/groq (or /gemini) as your Custom Base URL.",
            "Why does Orpheus sound much better than Device TTS?" to "Orpheus is a neural expressive voice model that supports natural tone and vocal cues like laughs, whereas Android Device TTS is offline and robotic.",
            "How do Handsfree gestures work?" to "Tap the mic to toggle, hold the mic for push-to-talk, or swipe down anywhere on the conversation screen to cancel immediately."
        )
    }
    var openIdx by remember { mutableIntStateOf(0) }

    HubSectionCard(c) {
        faqs.forEachIndexed { idx, (q, a) ->
            if (idx > 0) HubRowDivider(c)
            val expanded = openIdx == idx
            val rot by animateFloatAsState(if (expanded) 45f else 0f, tween(220), label = "faqRot")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onTick()
                        openIdx = if (expanded) -1 else idx
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(q, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.ink, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = null,
                        tint = c.mute,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer { rotationZ = rot }
                    )
                }
                if (expanded) {
                    Spacer(Modifier.height(8.dp))
                    Text(a, fontSize = 13.5.sp, color = c.mute, lineHeight = 20.sp)
                }
            }
        }
    }
}

@Composable
private fun PrivacySubScreen(c: OrbaPalette) {
    val sections = remember {
        listOf(
            "100% Zero-Server Architecture" to "Orba has no backend servers, no accounts, and no analytics. All conversations, saved vocabulary decks, streaks, and settings stay privately inside your device storage.",
            "Direct BYOK Connections" to "When you speak, audio and text go directly from your phone to the AI provider (Groq, Gemini, OpenRouter, or your own Cloudflare Worker) using your personal API key.",
            "Full Control & Portability" to "You can export a clean JSON backup of your progress at any time or erase everything permanently from Offline Data & Backup."
        )
    }
    sections.forEach { (title, body) ->
        HubSectionCard(c) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                Text(body, fontSize = 13.5.sp, color = c.mute, lineHeight = 20.sp)
            }
        }
    }
}

// ============================================================
// BOTTOM SHEETS
// ============================================================

@Composable
private fun EditProfileSheetContent(
    settings: AppSettings,
    c: OrbaPalette,
    onTick: () -> Unit,
    onSave: (String, String, Long) -> Unit,
    onCancel: () -> Unit
) {
    var name by remember { mutableStateOf(settings.userName) }
    var subtitle by remember { mutableStateOf(settings.userSubtitle) }
    var selectedColor by remember { mutableLongStateOf(settings.avatarColorHex) }

    Text("Edit Profile", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
    Spacer(Modifier.height(16.dp))

    Box(
        modifier = Modifier
            .size(60.dp)
            .clip(CircleShape)
            .background(Color(selectedColor)),
        contentAlignment = Alignment.Center
    ) {
        Text(computeInitials(name), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    }

    Spacer(Modifier.height(14.dp))

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AvatarSwatches.forEach { hex ->
            val picked = selectedColor == hex
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color(hex))
                    .border(
                        width = if (picked) 2.5.dp else 0.dp,
                        color = if (picked) c.ink else Color.Transparent,
                        shape = CircleShape
                    )
                    .clickable {
                        onTick()
                        selectedColor = hex
                    }
            )
        }
    }

    Spacer(Modifier.height(18.dp))

    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Display Name") },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(10.dp))
    OutlinedTextField(
        value = subtitle,
        onValueChange = { subtitle = it },
        label = { Text("Learning Goal / Tagline") },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(Modifier.height(18.dp))

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HubPressCard(color = c.card, radius = 24.dp, modifier = Modifier.weight(1f), onClick = onCancel) {
            Box(modifier = Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                Text("Cancel", color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
        HubPressCard(color = c.accent, radius = 24.dp, modifier = Modifier.weight(1f), onClick = {
            onTick()
            onSave(name.trim().ifEmpty { "Orba Learner" }, subtitle.trim(), selectedColor)
        }) {
            Box(modifier = Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                Text("Save", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun BadgeDetailSheetContent(
    badge: OrbaBadge,
    c: OrbaPalette,
    onClose: () -> Unit
) {
    Text(badge.emoji, fontSize = 48.sp)
    Spacer(Modifier.height(10.dp))
    Text(badge.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
    Spacer(Modifier.height(6.dp))
    Text(
        text = badge.description,
        fontSize = 14.sp,
        color = c.mute,
        textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(10.dp))
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (badge.earned) Color(0x2222C55E) else c.chip)
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Text(
            text = if (badge.earned) "Unlocked ✓" else "Locked · Keep practicing",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (badge.earned) Color(0xFF22C55E) else c.mute
        )
    }
    Spacer(Modifier.height(20.dp))
    HubPressCard(color = c.ink, radius = 24.dp, onClick = onClose) {
        Box(modifier = Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
            Text("Done", color = c.bg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ResetConfirmSheetContent(
    c: OrbaPalette,
    onConfirmDelete: () -> Unit,
    onCancel: () -> Unit
) {
    var confirmText by remember { mutableStateOf("") }
    val enabled = confirmText.trim() == "DELETE"

    Text("Reset Local Data", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
    Spacer(Modifier.height(8.dp))
    Text(
        text = "This permanently deletes your saved words, practice sessions, and settings on this device. Type DELETE to confirm.",
        fontSize = 13.5.sp,
        color = c.mute,
        textAlign = TextAlign.Center,
        lineHeight = 19.sp
    )
    Spacer(Modifier.height(14.dp))
    OutlinedTextField(
        value = confirmText,
        onValueChange = { confirmText = it },
        placeholder = { Text("Type DELETE") },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(16.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HubPressCard(color = c.card, radius = 24.dp, modifier = Modifier.weight(1f), onClick = onCancel) {
            Box(modifier = Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                Text("Cancel", color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(if (enabled) DangerRed else DangerRed.copy(alpha = 0.28f))
                .clickable(enabled = enabled) { onConfirmDelete() }
        ) {
            Text("Reset", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ============================================================
// REUSABLE PROFILE HUB PRIMITIVES (Spring Switch, Breathing Star, Highlighted Rows)
// ============================================================

@Composable
private fun HubSectionHeading(title: String, c: OrbaPalette) {
    Spacer(Modifier.height(22.dp))
    Text(
        text = title,
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        color = c.ink,
        modifier = Modifier.padding(start = 4.dp, bottom = 10.dp)
    )
}

@Composable
private fun HubSectionCard(c: OrbaPalette, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(c.card),
        content = content
    )
}

@Composable
private fun HubRowDivider(c: OrbaPalette) {
    HorizontalDivider(
        color = c.line,
        thickness = 0.8.dp,
        modifier = Modifier.padding(start = 52.dp)
    )
}

@Composable
private fun HubRowItem(
    icon: ImageVector,
    title: String,
    query: String,
    value: String?,
    c: OrbaPalette,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clickable { onClick() }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = c.ink, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(14.dp))
        HighlightedRowText(title = title, query = query, color = c.text, modifier = Modifier.weight(1f))
        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = value,
                fontSize = 13.5.sp,
                color = c.mute,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.mute, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun HubSwitchRow(
    icon: ImageVector,
    title: String,
    query: String,
    checked: Boolean,
    c: OrbaPalette,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clickable { onToggle(!checked) }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = c.ink, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(14.dp))
        HighlightedRowText(title = title, query = query, color = c.text, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        HubSpringSwitch(checked = checked, activeColor = c.accent, offColor = c.switchOff)
    }
}

@Composable
private fun HighlightedRowText(
    title: String,
    query: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    if (query.isBlank()) {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Normal,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
        )
        return
    }
    val idx = title.indexOf(query, ignoreCase = true)
    if (idx < 0) {
        Text(title, fontSize = 15.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
        return
    }
    val annotated = buildAnnotatedString {
        append(title.substring(0, idx))
        withStyle(SpanStyle(background = HighlightYellow, color = Color(0xFF111111), fontWeight = FontWeight.SemiBold)) {
            append(title.substring(idx, idx + query.length))
        }
        append(title.substring(idx + query.length))
    }
    Text(annotated, fontSize = 15.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/**
 * Springy 52x32dp switch (knob slides 20dp) matching Profile Hub spec
 */
@Composable
private fun HubSpringSwitch(
    checked: Boolean,
    activeColor: Color,
    offColor: Color
) {
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 360f),
        label = "switchSpring"
    )
    val knobShiftPx = with(LocalDensity.current) { 20.dp.toPx() }
    Box(
        modifier = Modifier
            .size(width = 52.dp, height = 32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (checked) activeColor else offColor)
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .graphicsLayer { translationX = progress * knobShiftPx }
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

/**
 * 0.97 press-scale flat card container (no drop shadows)
 */
@Composable
private fun HubPressCard(
    color: Color,
    radius: Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(110), label = "pressScale")

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (pressed) 0.88f else 1f
            }
            .clip(RoundedCornerShape(radius))
            .background(color)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        content()
    }
}

/**
 * Breathing 4-point sparkle star from Profile Hub
 */
@Composable
private fun BreathingStarIcon(color: Color, size: Dp = 26.dp) {
    val inf = rememberInfiniteTransition(label = "starBreath")
    val s by inf.animateFloat(
        initialValue = 1f,
        targetValue = 0.82f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "starScale"
    )
    Canvas(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = s
                scaleY = s
                rotationZ = (1f - s) * 60f
                alpha = (0.75f + (s - 0.82f) * 1.4f).coerceIn(0.6f, 1f)
            }
    ) {
        val w = this.size.width
        val h = this.size.height
        val sx = w / 44f
        val sy = h / 44f

        val bigStar = Path().apply {
            moveTo(24f * sx, 6f * sy)
            cubicTo(25f * sx, 15f * sy, 29f * sx, 19f * sy, 38f * sx, 20f * sy)
            cubicTo(29f * sx, 21f * sy, 25f * sx, 25f * sy, 24f * sx, 34f * sy)
            cubicTo(23f * sx, 25f * sy, 19f * sx, 21f * sy, 10f * sx, 20f * sy)
            cubicTo(19f * sx, 19f * sy, 23f * sx, 15f * sy, 24f * sx, 6f * sy)
            close()
        }
        val smallStar = Path().apply {
            moveTo(9f * sx, 3f * sy)
            cubicTo(9.5f * sx, 6f * sy, 10.7f * sx, 7.4f * sy, 13.5f * sx, 8f * sy)
            cubicTo(10.7f * sx, 8.6f * sy, 9.5f * sx, 10f * sy, 9f * sx, 13f * sy)
            cubicTo(8.5f * sx, 10f * sy, 7.3f * sx, 8.6f * sy, 4.5f * sx, 8f * sy)
            cubicTo(7.3f * sx, 7.4f * sy, 8.5f * sx, 6f * sy, 9f * sx, 3f * sy)
            close()
        }
        drawPath(bigStar, color)
        drawPath(smallStar, color)
    }
}

private fun computeInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (parts.isEmpty()) return "OR"
    return parts.map { it.first().uppercaseChar() }.joinToString("").take(2)
}

private fun shortProviderName(provider: AiProvider): String = when (provider) {
    AiProvider.GEMINI -> "Gemini"
    AiProvider.GROQ -> "Groq"
    AiProvider.OPENROUTER -> "OpenRouter"
    AiProvider.OPENAI_COMPATIBLE -> "Custom"
}

private fun shortTtsName(engine: TtsEngine): String = when (engine) {
    TtsEngine.GROQ_ORPHEUS -> "Orpheus"
    TtsEngine.OPENAI_TTS -> "Cloud"
    TtsEngine.ANDROID_LOCAL -> "Device"
}
