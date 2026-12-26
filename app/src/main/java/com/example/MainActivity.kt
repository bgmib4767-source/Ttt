package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppScreen
import com.example.ui.HistoryScreen
import com.example.ui.MainScreen
import com.example.ui.NotesScreen
import com.example.ui.OnboardingOverlay
import com.example.ui.SettingsScreen
import com.example.ui.theme.JarvisBackground
import com.example.ui.theme.JarvisTheme

class MainActivity : ComponentActivity() {

    private val viewModel: JarvisViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        viewModel.updateMicPermission(hasMic)

        handleIncomingIntent(intent)

        setContent {
            JarvisTheme {
                val context = LocalContext.current
                val lifecycleOwner = LocalLifecycleOwner.current
                val snackbarHostState = remember { SnackbarHostState() }

                val assistantState by viewModel.assistantState.collectAsStateWithLifecycle()
                val audioLevel by viewModel.audioLevel.collectAsStateWithLifecycle()
                val caption by viewModel.caption.collectAsStateWithLifecycle()
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
                val messages by viewModel.chatMessages.collectAsStateWithLifecycle()
                val historySearch by viewModel.historySearch.collectAsStateWithLifecycle()
                val voiceNotes by viewModel.voiceNotes.collectAsStateWithLifecycle()
                val availableModels by viewModel.availableModels.collectAsStateWithLifecycle()
                val availableVoices by viewModel.availableVoices.collectAsStateWithLifecycle()
                val voiceDataMissing by viewModel.voiceDataMissing.collectAsStateWithLifecycle()
                val disambiguation by viewModel.disambiguation.collectAsStateWithLifecycle()
                val maskedKeyPreview by viewModel.maskedKeyPreview.collectAsStateWithLifecycle()
                val keyTestState by viewModel.keyTestState.collectAsStateWithLifecycle()
                val isVisible by viewModel.isAppVisible.collectAsStateWithLifecycle()
                val hasMicPermission by viewModel.hasMicPermission.collectAsStateWithLifecycle()
                val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

                val micReqEvent by viewModel.requestMicPermissionEvent.collectAsStateWithLifecycle()
                val contactsReqEvent by viewModel.requestContactsPermissionEvent.collectAsStateWithLifecycle()
                val notifReqEvent by viewModel.requestNotifPermissionEvent.collectAsStateWithLifecycle()

                val micLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    viewModel.updateMicPermission(granted)
                }

                val contactsLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { _ -> /* Handled gracefully on next dial/message request */ }

                val notifLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { _ -> /* Foreground service still handles missing notif gracefully */ }

                LaunchedEffect(micReqEvent) {
                    if (micReqEvent > 0) micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
                LaunchedEffect(contactsReqEvent) {
                    if (contactsReqEvent > 0) contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
                }
                LaunchedEffect(notifReqEvent) {
                    if (notifReqEvent > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                LaunchedEffect(snackbarMessage) {
                    snackbarMessage?.let {
                        snackbarHostState.showSnackbar(it)
                        viewModel.consumeSnackbar()
                    }
                }

                // Lifecycle visibility tracking: stop animation & non-background listening when hidden
                LaunchedEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> {
                                val granted = ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                viewModel.updateMicPermission(granted)
                                viewModel.onAppVisible()
                            }
                            Lifecycle.Event.ON_PAUSE -> viewModel.onAppHidden()
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                }

                Scaffold(
                    containerColor = JarvisBackground,
                    snackbarHost = { SnackbarHost(snackbarHostState) }
                ) { _ ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (!settings.onboardingCompleted) {
                            OnboardingOverlay(
                                selectedLanguage = settings.language,
                                hasMicPermission = hasMicPermission,
                                onSelectLanguage = { viewModel.setLanguage(it, announce = false) },
                                onSaveApiKey = { viewModel.saveApiKey(it) },
                                onRequestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                onRequestContacts = { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) },
                                onFinish = { viewModel.completeOnboarding() }
                            )
                        } else {
                            when (currentScreen) {
                                AppScreen.MAIN -> MainScreen(
                                    assistantState = assistantState,
                                    audioLevel = audioLevel,
                                    caption = caption,
                                    settings = settings,
                                    isVisible = isVisible,
                                    disambiguation = disambiguation,
                                    onOrbTap = { viewModel.onOrbTapOrStart() },
                                    onMicClick = {
                                        if (assistantState == com.example.data.AssistantState.LISTENING) {
                                            viewModel.stopAllListening()
                                        } else if (assistantState == com.example.data.AssistantState.SPEAKING) {
                                            viewModel.interruptSpeech()
                                        } else {
                                            viewModel.startManualListening()
                                        }
                                    },
                                    onSendTyped = { viewModel.submitUserQuery(it) },
                                    onQuickCommand = { viewModel.submitUserQuery(it) },
                                    onSelectLanguage = { viewModel.setLanguage(it, announce = true) },
                                    onSelectAppCandidate = { viewModel.selectDisambiguationApp(it) },
                                    onDemoCycle = { viewModel.cycleDemoState() },
                                    onOpenSettings = { viewModel.navigateTo(AppScreen.SETTINGS) },
                                    onOpenHistory = { viewModel.navigateTo(AppScreen.HISTORY) },
                                    onOpenNotes = { viewModel.navigateTo(AppScreen.NOTES) }
                                )

                                AppScreen.SETTINGS -> SettingsScreen(
                                    settings = settings,
                                    maskedKeyPreview = maskedKeyPreview,
                                    keyTestState = keyTestState,
                                    availableModels = availableModels,
                                    availableVoices = availableVoices,
                                    voiceDataMissing = voiceDataMissing,
                                    hasMicPermission = hasMicPermission,
                                    onBack = { viewModel.navigateTo(AppScreen.MAIN) },
                                    onSaveApiKey = { viewModel.saveApiKey(it) },
                                    onDeleteApiKey = { viewModel.deleteApiKey() },
                                    onTestApiKey = { viewModel.testSavedApiKey() },
                                    onRefreshModels = { viewModel.refreshGeminiModels() },
                                    onSelectModelTier = { viewModel.setModelTier(it) },
                                    onSelectCustomModel = { viewModel.setCustomModelId(it) },
                                    onSelectLanguage = { viewModel.setLanguage(it, announce = false) },
                                    onToggleRobotic = { viewModel.setRoboticEffectEnabled(it) },
                                    onPitchChange = { viewModel.setPitch(it) },
                                    onSpeedChange = { viewModel.setSpeed(it) },
                                    onEffectStrengthChange = { viewModel.setEffectStrength(it) },
                                    onSelectVoice = { viewModel.setVoiceForCurrentLanguage(it) },
                                    onTestVoice = { viewModel.testVoice() },
                                    onInstallVoiceData = { viewModel.openVoiceDataInstaller(context) },
                                    onToggleWakeWord = { viewModel.setWakeWordEnabled(it) },
                                    onToggleBackgroundMode = { viewModel.setBackgroundMode(it) },
                                    onSaveWeatherCity = { viewModel.setWeatherCity(it) },
                                    onRequestMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                    onRequestContacts = { viewModel.requestContactsPermission() }
                                )

                                AppScreen.HISTORY -> HistoryScreen(
                                    messages = messages,
                                    searchQuery = historySearch,
                                    onSearchChange = { viewModel.setHistorySearch(it) },
                                    onDeleteAll = { viewModel.deleteAllHistory() },
                                    onDeleteOne = { viewModel.deleteHistoryMessage(it) },
                                    onBack = { viewModel.navigateTo(AppScreen.MAIN) }
                                )

                                AppScreen.NOTES -> NotesScreen(
                                    notes = voiceNotes,
                                    onAddNote = { title, content -> viewModel.addVoiceNote(title, content) },
                                    onDeleteNote = { viewModel.deleteVoiceNote(it) },
                                    onSpeakNote = { viewModel.speakNote(it) },
                                    onBack = { viewModel.navigateTo(AppScreen.MAIN) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == ACTION_SHORTCUT_LISTEN) {
            window.decorView.post {
                viewModel.navigateTo(AppScreen.MAIN)
                viewModel.startManualListening()
            }
        }
    }

    companion object {
        const val ACTION_SHORTCUT_LISTEN = "com.aistudio.jarvis.ACTION_LISTEN"
    }
}

private fun JarvisViewModel.onOrbTapOrStart() = onOrbTapped()
