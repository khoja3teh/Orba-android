package com.orba.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.orba.app.model.AppTab
import com.orba.app.ui.components.DictationColors
import com.orba.app.ui.screens.*
import com.orba.app.ui.theme.*
import com.orba.app.viewmodel.OrbaViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OrbaTheme {
                OrbaAppRoot()
            }
        }
    }
}

@Composable
fun OrbaAppRoot(vm: OrbaViewModel = viewModel()) {
    val context = LocalContext.current
    val appData by vm.appData.collectAsState()
    val currentTab by vm.currentTab.collectAsState()
    val activeConversation by vm.activeConversation.collectAsState()
    val showCourses by vm.showCoursesScreen.collectAsState()
    val showSettings by vm.showSettingsSheet.collectAsState()
    val orbState by vm.orbState.collectAsState()
    val audioLevel by vm.speechEngine.audioLevel.collectAsState()
    val audioPitch by vm.speechEngine.audioPitch.collectAsState()
    val vadHearingSpeech by vm.speechEngine.vadHearingSpeech.collectAsState()
    val partialTranscript by vm.speechEngine.partialText.collectAsState()
    val toastMsg by vm.toastMessage.collectAsState()
    val connectionTestState by vm.connectionTestState.collectAsState()
    val ttsTestState by vm.ttsTestState.collectAsState()
    val availableModels by vm.availableModels.collectAsState()
    val isLoadingModels by vm.isLoadingModels.collectAsState()

    LaunchedEffect(toastMsg) {
        if (!toastMsg.isNullOrBlank()) {
            Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
            vm.consumeToast()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            vm.startVoiceInput()
        } else {
            Toast.makeText(context, "Microphone permission is needed to speak.", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestMicAndListen() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            vm.startVoiceInput()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(vm.buildExportJson(includeApiKey = false).toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "Backup exported!", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Export failed: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.readText()
                    .orEmpty()
                if (json.isNotBlank()) {
                    vm.restoreFromJson(json)
                }
            }.onFailure {
                Toast.makeText(context, "Import failed: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (activeConversation != null) {
        // Full-bleed edge-to-edge #1d2733 slate navy screen so EdgeLight wraps the physical edges!
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = DictationColors.Background
        ) {
            ConversationScreen(
                conversation = activeConversation!!,
                settings = appData.settings,
                orbState = orbState,
                audioLevel = audioLevel,
                audioPitch = audioPitch,
                vadHearingSpeech = vadHearingSpeech,
                partialTranscript = partialTranscript,
                onRequestMicAndListen = { requestMicAndListen() },
                onStopOrPauseListening = { vm.pauseOrStopVoiceInput() },
                onCancelTurn = { vm.cancelActiveTurn() },
                onRetryTurn = {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) vm.retryTurn() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onSendTypedMessage = { vm.sendUserMessage(it) },
                onReplay = { text, slow -> vm.replayMessage(text, slow) },
                onTapWordToSave = { word, ctx -> vm.saveWordFromChat(word, ctx) },
                onToggleHandsfree = { enabled -> vm.setHandsfreeInConversation(enabled) },
                onEndConversation = { vm.endConversation() }
            )
        }
        return
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding(),
        color = WarmBackground
    ) {
        when {
            showCourses -> {
                CoursesScreen(
                    completedLessonIds = appData.completedLessonIds,
                    onBack = { vm.openCourses(false) },
                    onSelectLesson = { vm.startCourseLesson(it) }
                )
            }

            else -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    when (currentTab) {
                        AppTab.HOME -> HomeScreen(
                            appData = appData,
                            orbState = orbState,
                            onTapOrb = { vm.startFreeTalk() },
                            onSelectPersona = { vm.previewPersona(it) },
                            onOpenCourses = { vm.openCourses(true) },
                            onOpenSettings = { vm.openSettings(true) }
                        )
                        AppTab.SPEAK -> SpeakScreen(
                            onStartScenario = { scenario, tutor -> vm.startScenario(scenario, tutor) },
                            onStartCustom = { topic, tutor -> vm.startCustomScenario(topic, tutor) }
                        )
                        AppTab.VOCAB -> VocabScreen(
                            appData = appData,
                            onCreateDeck = { vm.createDeck(it) },
                            onAddWord = { w, m, ex, d -> vm.addManualWord(w, m, ex, d) },
                            onTogglePractice = { id, np -> vm.toggleWordPracticeState(id, np) },
                            onDeleteWord = { vm.deleteWord(it) },
                            onSpeakWord = { vm.replayMessage(it, slow = false) }
                        )
                        AppTab.PROGRESS -> ProgressScreen(
                            appData = appData,
                            onOpenSettings = { vm.openSettings(true) }
                        )
                    }

                    FloatingBottomNavBar(
                        currentTab = currentTab,
                        onSelectTab = { vm.selectTab(it) },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 18.dp, vertical = 12.dp)
                    )
                }
            }
        }

        if (showSettings) {
            SettingsBottomSheet(
                settings = appData.settings,
                connectionTestState = connectionTestState,
                ttsTestState = ttsTestState,
                availableModels = availableModels,
                isLoadingModels = isLoadingModels,
                onDismiss = { vm.openSettings(false) },
                onPreviewPersona = { vm.previewPersona(it) },
                onUpdateSettings = { vm.updateSettings(it) },
                onTestConnection = { vm.testApiConnection() },
                onTestVoice = { vm.testVoiceEngine() },
                onFetchModels = { vm.fetchModels() },
                onExportBackup = { exportLauncher.launch("orba_backup.json") },
                onImportBackup = { importLauncher.launch(arrayOf("application/json", "*/*")) }
            )
        }
    }
}

@Composable
private fun FloatingBottomNavBar(
    currentTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = SurfaceCard,
        shadowElevation = 10.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavItem(AppTab.HOME, Icons.Rounded.Home, currentTab == AppTab.HOME) { onSelectTab(AppTab.HOME) }
            NavItem(AppTab.SPEAK, Icons.Rounded.GraphicEq, currentTab == AppTab.SPEAK) { onSelectTab(AppTab.SPEAK) }
            NavItem(AppTab.VOCAB, Icons.Rounded.MenuBook, currentTab == AppTab.VOCAB) { onSelectTab(AppTab.VOCAB) }
            NavItem(AppTab.PROGRESS, Icons.Rounded.ShowChart, currentTab == AppTab.PROGRESS) { onSelectTab(AppTab.PROGRESS) }
        }
    }
}

@Composable
private fun RowScope.NavItem(
    tab: AppTab,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(50))
            .background(if (selected) SoftCoralBg else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = tab.label,
            tint = if (selected) AccentCoral else PrimaryDark,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = tab.label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) AccentCoral else PrimaryDark
        )
    }
}
