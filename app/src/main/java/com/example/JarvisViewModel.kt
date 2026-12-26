package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.speech.SpeechRecognizer
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.actions.ActionExecutionResult
import com.example.actions.LocalCommandParser
import com.example.actions.PhoneAction
import com.example.ai.ConversationTurn
import com.example.ai.GeminiClient
import com.example.ai.GeminiError
import com.example.ai.GeminiModelInfo
import com.example.ai.GeminiTools
import com.example.ai.GeminiTurnEvent
import com.example.audio.JarvisTtsEngine
import com.example.audio.VoiceOption
import com.example.data.AppLaunchCandidate
import com.example.data.AppScreen
import com.example.data.AssistantState
import com.example.data.CaptionSpeaker
import com.example.data.CaptionState
import com.example.data.GeminiModelTier
import com.example.data.JarvisLanguage
import com.example.data.JarvisSettings
import com.example.data.LocalizedMessages
import com.example.data.db.ChatMessageEntity
import com.example.data.db.VoiceNoteEntity
import com.example.service.JarvisForegroundService
import com.example.speech.JarvisSpeechManager
import com.example.speech.WakeWordDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class KeyTestState(
    val testing: Boolean = false,
    val success: Boolean? = null,
    val message: String = ""
)

@OptIn(ExperimentalCoroutinesApi::class)
class JarvisViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as JarvisApplication
    private val prefs = app.preferences
    private val keyStore = app.apiKeyStore
    private val repo = app.repository
    private val gemini = app.geminiClient
    private val phoneController = app.phoneController

    private val _assistantState = MutableStateFlow(AssistantState.IDLE)
    val assistantState: StateFlow<AssistantState> = _assistantState.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _caption = MutableStateFlow(CaptionState())
    val caption: StateFlow<CaptionState> = _caption.asStateFlow()

    private val _settings = MutableStateFlow(JarvisSettings())
    val settings: StateFlow<JarvisSettings> = _settings.asStateFlow()

    private val _currentScreen = MutableStateFlow(AppScreen.MAIN)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _historySearch = MutableStateFlow("")
    val historySearch: StateFlow<String> = _historySearch.asStateFlow()

    val chatMessages: StateFlow<List<ChatMessageEntity>> = _historySearch
        .flatMapLatest { q -> repo.observeMessages(q) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val voiceNotes: StateFlow<List<VoiceNoteEntity>> = repo.voiceNotes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _availableModels = MutableStateFlow<List<GeminiModelInfo>>(emptyList())
    val availableModels: StateFlow<List<GeminiModelInfo>> = _availableModels.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<VoiceOption>>(emptyList())
    val availableVoices: StateFlow<List<VoiceOption>> = _availableVoices.asStateFlow()

    private val _voiceDataMissing = MutableStateFlow(false)
    val voiceDataMissing: StateFlow<Boolean> = _voiceDataMissing.asStateFlow()

    private val _disambiguation = MutableStateFlow<List<AppLaunchCandidate>>(emptyList())
    val disambiguation: StateFlow<List<AppLaunchCandidate>> = _disambiguation.asStateFlow()

    private val _maskedKeyPreview = MutableStateFlow("")
    val maskedKeyPreview: StateFlow<String> = _maskedKeyPreview.asStateFlow()

    private val _keyTestState = MutableStateFlow(KeyTestState())
    val keyTestState: StateFlow<KeyTestState> = _keyTestState.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _isDemoActive = MutableStateFlow(false)
    val isDemoActive: StateFlow<Boolean> = _isDemoActive.asStateFlow()

    private val _isAppVisible = MutableStateFlow(true)
    val isAppVisible: StateFlow<Boolean> = _isAppVisible.asStateFlow()

    private val _hasMicPermission = MutableStateFlow(false)
    val hasMicPermission: StateFlow<Boolean> = _hasMicPermission.asStateFlow()

    private val _requestMicPermissionEvent = MutableStateFlow(0)
    val requestMicPermissionEvent: StateFlow<Int> = _requestMicPermissionEvent.asStateFlow()

    private val _requestContactsPermissionEvent = MutableStateFlow(0)
    val requestContactsPermissionEvent: StateFlow<Int> = _requestContactsPermissionEvent.asStateFlow()

    private val _requestNotifPermissionEvent = MutableStateFlow(0)
    val requestNotifPermissionEvent: StateFlow<Int> = _requestNotifPermissionEvent.asStateFlow()

    // Internal conversation memory (last 10 turns)
    private val conversationHistory = mutableListOf<ConversationTurn>()

    @Volatile
    private var activeQueryJob: Job? = null

    @Volatile
    private var demoLevelJob: Job? = null

    @Volatile
    private var resumeListeningAfterSpeech = false

    @Volatile
    private var expectingFollowUpCommand = false

    // Lazy audio/speech subsystems initialized off the cold start path
    private val ttsEngine: JarvisTtsEngine by lazy {
        JarvisTtsEngine(
            context = app,
            onSpeakingStarted = { sentence ->
                _assistantState.value = AssistantState.SPEAKING
                showJarvisCaption(sentence, 0)
            },
            onWordChanged = { idx, full ->
                showJarvisCaption(full, idx)
            },
            onAudioLevel = { level ->
                _audioLevel.value = level
            },
            onQueueDrained = {
                viewModelScope.launch {
                    onSpeechFinished()
                }
            },
            onLanguageDataMissing = {
                _voiceDataMissing.value = true
            }
        )
    }

    private val speechManager: JarvisSpeechManager by lazy {
        JarvisSpeechManager(
            context = app,
            onPartialResult = { partial -> handleSpeechPartial(partial) },
            onFinalResult = { final -> handleSpeechFinal(final) },
            onErrorEvent = { code, fatal -> handleSpeechError(code, fatal) }
        )
    }

    private var rmsCollectJob: Job? = null

    init {
        // Load settings and encrypted key status lazily off main thread for instant cold start
        viewModelScope.launch(Dispatchers.IO) {
            val hasKey = keyStore.hasKey()
            val loaded = prefs.loadSettings(hasKey)
            val masked = if (hasKey) keyStore.getMaskedPreview() else ""
            _settings.value = loaded
            _maskedKeyPreview.value = masked
            if (loaded.captionShouldReset()) {
                _caption.value = CaptionState(
                    speaker = CaptionSpeaker.JARVIS,
                    fullText = LocalizedMessages.idlePrompt(loaded.language),
                    words = emptyList()
                )
            }
        }

        // Bind foreground service notification actions
        JarvisForegroundService.onTalkRequested = {
            viewModelScope.launch {
                _currentScreen.value = AppScreen.MAIN
                startManualListening()
            }
        }
        JarvisForegroundService.onStopRequested = {
            setBackgroundMode(false)
            stopAllListening()
        }
    }

    private fun JarvisSettings.captionShouldReset(): Boolean = _caption.value.fullText.isEmpty()

    private fun ensureRmsCollector() {
        if (rmsCollectJob != null) return
        rmsCollectJob = viewModelScope.launch {
            speechManager.rmsLevel.collect { rms ->
                if (_assistantState.value == AssistantState.LISTENING && !_isDemoActive.value) {
                    _audioLevel.value = rms
                }
            }
        }
    }

    // ---------- Lifecycle ----------

    fun onAppVisible() {
        _isAppVisible.value = true
        val st = _settings.value
        if (st.backgroundModeEnabled && _hasMicPermission.value) {
            JarvisForegroundService.start(app)
            if (_assistantState.value == AssistantState.IDLE) {
                startWakeListeningIfPermitted()
            }
        }
    }

    fun onAppHidden() {
        _isAppVisible.value = false
        demoLevelJob?.cancel()
        _isDemoActive.value = false
        if (!_settings.value.backgroundModeEnabled) {
            speechManager.stopListening()
            if (_assistantState.value == AssistantState.LISTENING) {
                _assistantState.value = AssistantState.IDLE
            }
        }
    }

    fun updateMicPermission(granted: Boolean) {
        _hasMicPermission.value = granted
        if (!granted && _settings.value.backgroundModeEnabled) {
            setBackgroundMode(false)
        }
    }

    // ---------- Navigation ----------

    fun navigateTo(screen: AppScreen) {
        _currentScreen.value = screen
        if (screen == AppScreen.SETTINGS) {
            refreshVoicesForCurrentLanguage()
            if (keyStore.hasKey() && _availableModels.value.isEmpty()) {
                refreshGeminiModels()
            }
        }
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun setHistorySearch(query: String) {
        _historySearch.value = query
    }

    // ---------- Phase 1 Demo Mode ----------

    fun cycleDemoState() {
        _isDemoActive.value = true
        demoLevelJob?.cancel()
        val next = when (_assistantState.value) {
            AssistantState.IDLE -> AssistantState.LISTENING
            AssistantState.LISTENING -> AssistantState.THINKING
            AssistantState.THINKING -> AssistantState.SPEAKING
            AssistantState.SPEAKING -> AssistantState.IDLE
        }
        _assistantState.value = next
        if (next == AssistantState.IDLE) {
            _isDemoActive.value = false
            _audioLevel.value = 0f
            _caption.value = CaptionState(
                speaker = CaptionSpeaker.JARVIS,
                fullText = LocalizedMessages.idlePrompt(_settings.value.language)
            )
            return
        }

        val sample = when (next) {
            AssistantState.LISTENING -> CaptionState(
                speaker = CaptionSpeaker.USER,
                fullText = "Hey Jarvis, YouTube lo Telugu songs search chey",
                words = "Hey Jarvis, YouTube lo Telugu songs search chey".split(" "),
                activeWordIndex = 4,
                burstToken = (_caption.value.burstToken + 1)
            )
            AssistantState.THINKING -> CaptionState(
                speaker = CaptionSpeaker.JARVIS,
                fullText = "Routing through neural core",
                words = "Routing through neural core".split(" "),
                activeWordIndex = 3,
                burstToken = (_caption.value.burstToken + 1)
            )
            AssistantState.SPEAKING -> CaptionState(
                speaker = CaptionSpeaker.JARVIS,
                fullText = "Searching YouTube for Telugu songs right now.",
                words = "Searching YouTube for Telugu songs right now.".split(" "),
                activeWordIndex = 0,
                burstToken = (_caption.value.burstToken + 1)
            )
            else -> CaptionState()
        }
        _caption.value = sample

        demoLevelJob = viewModelScope.launch {
            var tick = 0
            while (_isDemoActive.value && _assistantState.value == next) {
                val wave = (0.35f + 0.55f * kotlin.math.abs(kotlin.math.sin(tick * 0.24f))).coerceIn(0f, 1f)
                _audioLevel.value = if (next == AssistantState.THINKING) 0.35f else wave
                if (next == AssistantState.SPEAKING && sample.words.isNotEmpty()) {
                    val idx = (tick / 5) % sample.words.size
                    if (idx != _caption.value.activeWordIndex) {
                        _caption.update { it.copy(activeWordIndex = idx, burstToken = it.burstToken + 1) }
                    }
                }
                delay(70)
                tick++
            }
        }
    }

    // ---------- Orb / Mic / Interrupt ----------

    fun onOrbTapped() {
        _isDemoActive.value = false
        demoLevelJob?.cancel()
        when (_assistantState.value) {
            AssistantState.SPEAKING -> {
                // Tapping the orb interrupts speech immediately
                interruptSpeech()
                startManualListening()
            }
            AssistantState.THINKING -> {
                activeQueryJob?.cancel()
                _assistantState.value = AssistantState.IDLE
            }
            AssistantState.LISTENING -> {
                stopAllListening()
            }
            AssistantState.IDLE -> {
                startManualListening()
            }
        }
    }

    fun startManualListening() {
        _isDemoActive.value = false
        demoLevelJob?.cancel()
        _disambiguation.value = emptyList()

        if (!_hasMicPermission.value) {
            _requestMicPermissionEvent.update { it + 1 }
            speakSystemMessage(LocalizedMessages.micDenied(_settings.value.language))
            return
        }

        // Pause any speaking first so JARVIS doesn't hear itself
        ttsEngine.interrupt(notifyIdle = false)
        ensureRmsCollector()

        expectingFollowUpCommand = true
        _assistantState.value = AssistantState.LISTENING
        showUserCaption("")
        speechManager.startListening(
            language = _settings.value.language,
            continuousWakeMode = _settings.value.backgroundModeEnabled
        )
    }

    private fun startWakeListeningIfPermitted() {
        if (!_hasMicPermission.value) return
        ensureRmsCollector()
        expectingFollowUpCommand = false
        speechManager.startListening(
            language = _settings.value.language,
            continuousWakeMode = true
        )
    }

    fun stopAllListening() {
        expectingFollowUpCommand = false
        resumeListeningAfterSpeech = false
        speechManager.stopListening()
        _audioLevel.value = 0f
        if (_assistantState.value == AssistantState.LISTENING) {
            _assistantState.value = AssistantState.IDLE
        }
    }

    fun interruptSpeech() {
        activeQueryJob?.cancel()
        ttsEngine.interrupt(notifyIdle = false)
        _audioLevel.value = 0f
        _assistantState.value = AssistantState.IDLE
    }

    private fun handleSpeechPartial(partial: String) {
        if (_isDemoActive.value) return
        if (_assistantState.value == AssistantState.LISTENING || expectingFollowUpCommand) {
            showUserCaption(partial)
        } else if (_settings.value.wakeWordEnabled) {
            val wake = WakeWordDetector.detect(partial)
            if (wake.detected) {
                _assistantState.value = AssistantState.LISTENING
                showUserCaption(partial)
            }
        }
    }

    private fun handleSpeechFinal(finalText: String) {
        if (_isDemoActive.value) return
        val lang = _settings.value.language
        val wake = WakeWordDetector.detect(finalText)

        if (wake.detected) {
            if (wake.wakeWordOnly) {
                // Only wake word heard: say "Yes?" and listen for the command
                resumeListeningAfterSpeech = true
                expectingFollowUpCommand = true
                speakSystemMessage(LocalizedMessages.yesAck(lang))
            } else {
                // Command was in the same sentence: run it directly!
                expectingFollowUpCommand = false
                submitUserQuery(wake.trailingCommand)
            }
            return
        }

        if (expectingFollowUpCommand || _assistantState.value == AssistantState.LISTENING) {
            expectingFollowUpCommand = false
            submitUserQuery(finalText)
        } else if (_settings.value.backgroundModeEnabled) {
            // Stay quietly in wake mode
            startWakeListeningIfPermitted()
        }
    }

    private fun handleSpeechError(code: Int, fatal: Boolean) {
        if (_isDemoActive.value) return
        val lang = _settings.value.language
        when (code) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                _hasMicPermission.value = false
                speakSystemMessage(LocalizedMessages.micDenied(lang))
            }
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                if (expectingFollowUpCommand) {
                    expectingFollowUpCommand = false
                    speakSystemMessage(LocalizedMessages.notUnderstood(lang))
                } else {
                    _assistantState.value = AssistantState.IDLE
                }
            }
            else -> {
                if (fatal) {
                    _snackbarMessage.value = LocalizedMessages.notUnderstood(lang)
                }
                _assistantState.value = AssistantState.IDLE
            }
        }
    }

    // ---------- Core Query Pipeline ----------

    fun submitUserQuery(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return

        _isDemoActive.value = false
        demoLevelJob?.cancel()
        activeQueryJob?.cancel()
        _disambiguation.value = emptyList()

        // Pause listening while processing/speaking so JARVIS never hears itself
        speechManager.pauseForSpeaking()
        ttsEngine.interrupt(notifyIdle = false)

        val currentSettings = _settings.value
        val lang = currentSettings.language

        // Show user caption in warm amber
        showUserCaption(text)

        viewModelScope.launch(Dispatchers.IO) {
            repo.addMessage("user", text, lang.code, "user")
        }

        // If waiting for the user's city after "Good morning Jarvis"
        if (currentSettings.awaitingCityForBriefing) {
            prefs.setWeatherCity(text)
            _settings.update { it.copy(weatherCity = text, awaitingCityForBriefing = false) }
            activeQueryJob = viewModelScope.launch {
                _assistantState.value = AssistantState.THINKING
                val res = phoneController.execute(PhoneAction.GoodMorningBriefing, lang, text)
                handleActionResult(res, lang, source = "local")
            }
            return
        }

        // 1. Check on-device commands FIRST (instant, works offline & without API key!)
        val localAction = LocalCommandParser.parse(text)
        if (localAction != null) {
            activeQueryJob = viewModelScope.launch {
                _assistantState.value = AssistantState.THINKING
                val res = phoneController.execute(localAction, lang, currentSettings.weatherCity)
                handleActionResult(res, lang, source = "local")
            }
            return
        }

        // 2. Otherwise route to Gemini AI
        val apiKey = keyStore.getKey()
        if (apiKey.isNullOrBlank()) {
            val msg = LocalizedMessages.noApiKey(lang)
            speakSystemMessage(msg)
            viewModelScope.launch(Dispatchers.IO) {
                repo.addMessage("assistant", msg, lang.code, "system")
            }
            return
        }

        if (!isNetworkConnected()) {
            val msg = LocalizedMessages.noInternet(lang)
            speakSystemMessage(msg)
            viewModelScope.launch(Dispatchers.IO) {
                repo.addMessage("assistant", msg, lang.code, "system")
            }
            return
        }

        _assistantState.value = AssistantState.THINKING
        _audioLevel.value = 0.25f

        val userTurn = ConversationTurn(
            role = "user",
            parts = JSONArray().put(JSONObject().put("text", text))
        )
        conversationHistory.add(userTurn)
        if (conversationHistory.size > 10) {
            conversationHistory.removeAt(0)
        }

        activeQueryJob = viewModelScope.launch {
            var startedSpeaking = false
            val streamBuilder = StringBuilder()

            gemini.streamConversation(
                apiKey = apiKey,
                preferredModel = currentSettings.activeModelId,
                language = lang,
                historyTurns = conversationHistory.toList(),
                toolExecutor = { name, args -> executeGeminiTool(name, args, lang) },
                onEvent = { event ->
                    when (event) {
                        is GeminiTurnEvent.Sentence -> {
                            startedSpeaking = true
                            _assistantState.value = AssistantState.SPEAKING
                            ttsEngine.enqueue(event.text, _settings.value, flushPrevious = false)
                        }
                        is GeminiTurnEvent.PartialText -> {
                            streamBuilder.clear()
                            streamBuilder.append(event.fullTextSoFar)
                            if (!startedSpeaking && event.fullTextSoFar.isNotBlank()) {
                                _caption.value = CaptionState(
                                    speaker = CaptionSpeaker.JARVIS,
                                    fullText = event.fullTextSoFar,
                                    words = event.fullTextSoFar.split(Regex("\\s+")),
                                    activeWordIndex = 0
                                )
                            }
                        }
                        is GeminiTurnEvent.Complete -> {
                            val reply = event.fullText.ifBlank { streamBuilder.toString().trim() }
                            if (reply.isNotEmpty()) {
                                conversationHistory.add(
                                    ConversationTurn(
                                        role = "model",
                                        parts = JSONArray().put(JSONObject().put("text", reply))
                                    )
                                )
                                if (conversationHistory.size > 10) conversationHistory.removeAt(0)
                                viewModelScope.launch(Dispatchers.IO) {
                                    repo.addMessage("assistant", reply, lang.code, "gemini")
                                }
                                if (!startedSpeaking) {
                                    speakSystemMessage(reply)
                                }
                            } else {
                                _assistantState.value = AssistantState.IDLE
                            }
                        }
                        is GeminiTurnEvent.Error -> {
                            val errMsg = when (event.error) {
                                GeminiError.NoApiKey -> LocalizedMessages.noApiKey(lang)
                                GeminiError.Unauthorized -> LocalizedMessages.invalidApiKey(lang)
                                GeminiError.RateLimited -> LocalizedMessages.rateLimited(lang)
                                GeminiError.NoInternet -> LocalizedMessages.noInternet(lang)
                                GeminiError.Timeout -> LocalizedMessages.networkTimeout(lang)
                                is GeminiError.Http -> "${LocalizedMessages.notUnderstood(lang)} (${event.error.code})"
                            }
                            viewModelScope.launch(Dispatchers.IO) {
                                repo.addMessage("assistant", errMsg, lang.code, "system")
                            }
                            speakSystemMessage(errMsg)
                        }
                    }
                }
            )
        }
    }

    private suspend fun executeGeminiTool(
        name: String,
        args: JSONObject,
        lang: JarvisLanguage
    ): JSONObject {
        val action = GeminiTools.toPhoneAction(name, args)
            ?: return JSONObject().put("ok", false).put("error", "Unknown tool: $name")
        val res = phoneController.execute(action, lang, _settings.value.weatherCity)
        return when (res) {
            is ActionExecutionResult.Spoken -> JSONObject().put("ok", true).put("result", res.message)
            is ActionExecutionResult.LanguageChange -> {
                setLanguage(res.language, announce = false)
                JSONObject().put("ok", true).put("result", res.message)
            }
            is ActionExecutionResult.DisambiguateApps -> {
                _disambiguation.value = res.candidates
                JSONObject().put("ok", false).put("needs_choice", res.candidates.joinToString(", ") { it.label })
            }
            is ActionExecutionResult.NeedCityForBriefing -> {
                _settings.update { it.copy(awaitingCityForBriefing = true) }
                JSONObject().put("ok", false).put("needs_city", true).put("message", res.message)
            }
            is ActionExecutionResult.SaveNote -> {
                viewModelScope.launch(Dispatchers.IO) {
                    repo.addNote(res.content.take(36), res.content, lang.code)
                }
                JSONObject().put("ok", true).put("result", res.message)
            }
        }
    }

    private fun handleActionResult(
        result: ActionExecutionResult,
        lang: JarvisLanguage,
        source: String
    ) {
        val spokenText = when (result) {
            is ActionExecutionResult.Spoken -> result.message
            is ActionExecutionResult.DisambiguateApps -> {
                _disambiguation.value = result.candidates
                result.message
            }
            is ActionExecutionResult.LanguageChange -> {
                setLanguage(result.language, announce = false)
                result.message
            }
            is ActionExecutionResult.NeedCityForBriefing -> {
                _settings.update { it.copy(awaitingCityForBriefing = true) }
                resumeListeningAfterSpeech = true
                result.message
            }
            is ActionExecutionResult.SaveNote -> {
                viewModelScope.launch(Dispatchers.IO) {
                    repo.addNote(result.content.take(36), result.content, lang.code)
                }
                result.message
            }
        }

        val activeLang = _settings.value.language
        viewModelScope.launch(Dispatchers.IO) {
            repo.addMessage("assistant", spokenText, activeLang.code, source)
        }
        speakSystemMessage(spokenText)
    }

    fun selectDisambiguationApp(candidate: AppLaunchCandidate) {
        _disambiguation.value = emptyList()
        val msg = phoneController.launchCandidate(candidate, _settings.value.language)
        speakSystemMessage(msg)
    }

    private fun speakSystemMessage(message: String) {
        speechManager.pauseForSpeaking()
        _assistantState.value = AssistantState.SPEAKING
        ttsEngine.enqueue(message, _settings.value, flushPrevious = true)
    }

    private fun onSpeechFinished() {
        _audioLevel.value = 0f
        if (resumeListeningAfterSpeech) {
            resumeListeningAfterSpeech = false
            startManualListening()
            return
        }
        if (_settings.value.backgroundModeEnabled && _hasMicPermission.value) {
            _assistantState.value = AssistantState.IDLE
            speechManager.resumeAfterSpeaking(_settings.value.language, continuousWakeMode = true)
        } else {
            _assistantState.value = AssistantState.IDLE
        }
    }

    private fun showUserCaption(text: String) {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        _caption.value = CaptionState(
            speaker = CaptionSpeaker.USER,
            fullText = text,
            words = words,
            activeWordIndex = words.lastIndex,
            burstToken = _caption.value.burstToken + 1
        )
    }

    private fun showJarvisCaption(text: String, activeIdx: Int) {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        _caption.update { prev ->
            CaptionState(
                speaker = CaptionSpeaker.JARVIS,
                fullText = text,
                words = words,
                activeWordIndex = activeIdx.coerceIn(0, words.lastIndex.coerceAtLeast(0)),
                burstToken = if (prev.activeWordIndex != activeIdx || prev.fullText != text) {
                    prev.burstToken + 1
                } else prev.burstToken
            )
        }
    }

    // ---------- Settings & API Key ----------

    fun setLanguage(language: JarvisLanguage, announce: Boolean = false) {
        prefs.setLanguage(language)
        _settings.update { it.copy(language = language) }
        refreshVoicesForCurrentLanguage()
        if (announce) {
            speakSystemMessage(LocalizedMessages.languageSwitched(language))
        } else if (_assistantState.value == AssistantState.IDLE) {
            _caption.value = CaptionState(
                speaker = CaptionSpeaker.JARVIS,
                fullText = LocalizedMessages.idlePrompt(language)
            )
        }
    }

    fun setRoboticEffectEnabled(enabled: Boolean) {
        prefs.setRoboticEffectEnabled(enabled)
        _settings.update { it.copy(roboticEffectEnabled = enabled) }
    }

    fun setPitch(pitch: Float) {
        prefs.setPitch(pitch)
        _settings.update { it.copy(pitch = pitch) }
    }

    fun setSpeed(speed: Float) {
        prefs.setSpeed(speed)
        _settings.update { it.copy(speed = speed) }
    }

    fun setEffectStrength(strength: Float) {
        prefs.setEffectStrength(strength)
        _settings.update { it.copy(effectStrength = strength) }
    }

    fun setVoiceForCurrentLanguage(voiceName: String?) {
        val lang = _settings.value.language
        prefs.setVoiceForLanguage(lang, voiceName)
        _settings.update { st ->
            val updated = st.selectedVoiceNames.toMutableMap()
            if (voiceName.isNullOrBlank()) updated.remove(lang.code)
            else updated[lang.code] = voiceName
            st.copy(selectedVoiceNames = updated)
        }
    }

    fun refreshVoicesForCurrentLanguage() {
        viewModelScope.launch {
            val (voices, missing) = ttsEngine.getVoicesForLanguage(_settings.value.language)
            _availableVoices.value = voices
            _voiceDataMissing.value = missing
        }
    }

    fun testVoice() {
        val lang = _settings.value.language
        val sample = when (lang) {
            JarvisLanguage.TELUGU -> "నమస్కారం, నేను జార్విస్. మీకు ఎలా సహాయం చేయగలను?"
            JarvisLanguage.HINDI -> "नमस्ते, मैं जार्विस हूँ। बताइए मैं आपकी क्या मदद कर सकता हूँ?"
            JarvisLanguage.ENGLISH -> "Systems online. I am JARVIS, ready to assist you."
        }
        viewModelScope.launch {
            _assistantState.value = AssistantState.SPEAKING
            ttsEngine.speakImmediateAndWait(sample, _settings.value)
        }
    }

    fun openVoiceDataInstaller(context: Context) {
        ttsEngine.openVoiceDataInstaller(context)
    }

    fun setModelTier(tier: GeminiModelTier) {
        prefs.setModelTier(tier)
        _settings.update { it.copy(modelTier = tier, customModelId = tier.defaultModelId) }
    }

    fun setCustomModelId(modelId: String) {
        prefs.setCustomModelId(modelId)
        _settings.update { it.copy(customModelId = modelId) }
    }

    fun setWeatherCity(city: String) {
        prefs.setWeatherCity(city)
        _settings.update { it.copy(weatherCity = city.trim(), awaitingCityForBriefing = false) }
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        prefs.setWakeWordEnabled(enabled)
        _settings.update { it.copy(wakeWordEnabled = enabled) }
    }

    fun setBackgroundMode(enabled: Boolean) {
        if (enabled && !_hasMicPermission.value) {
            _requestMicPermissionEvent.update { it + 1 }
            return
        }
        prefs.setBackgroundModeEnabled(enabled)
        _settings.update { it.copy(backgroundModeEnabled = enabled) }
        if (enabled) {
            _requestNotifPermissionEvent.update { it + 1 }
            if (_isAppVisible.value) {
                JarvisForegroundService.start(app)
                startWakeListeningIfPermitted()
            }
        } else {
            JarvisForegroundService.stop(app)
            if (_assistantState.value == AssistantState.IDLE) {
                speechManager.stopListening()
            }
        }
    }

    fun saveApiKey(rawKey: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = keyStore.saveKey(rawKey)
            if (saved) {
                _settings.update { it.copy(hasApiKey = true) }
                _maskedKeyPreview.value = keyStore.getMaskedPreview()
                _keyTestState.value = KeyTestState(success = true, message = "API key encrypted & saved.")
                refreshGeminiModels()
            } else {
                _keyTestState.value = KeyTestState(success = false, message = "Could not save key. Enter a non-empty value.")
            }
        }
    }

    fun deleteApiKey() {
        viewModelScope.launch(Dispatchers.IO) {
            keyStore.deleteKey()
            conversationHistory.clear()
            _settings.update { it.copy(hasApiKey = false) }
            _maskedKeyPreview.value = ""
            _availableModels.value = emptyList()
            _keyTestState.value = KeyTestState(message = "API key deleted completely.")
        }
    }

    fun testSavedApiKey() {
        val key = keyStore.getKey()
        if (key.isNullOrBlank()) {
            _keyTestState.value = KeyTestState(success = false, message = "No API key saved yet.")
            return
        }
        _keyTestState.value = KeyTestState(testing = true, message = "Testing connection…")
        viewModelScope.launch {
            val res = gemini.testApiKey(key, _settings.value.activeModelId)
            if (res.isSuccess) {
                val model = res.getOrNull().orEmpty()
                _keyTestState.value = KeyTestState(
                    testing = false,
                    success = true,
                    message = "Key works! Ready with $model"
                )
            } else {
                val err = res.exceptionOrNull()?.message ?: "Connection failed"
                _keyTestState.value = KeyTestState(
                    testing = false,
                    success = false,
                    message = "Test failed: $err"
                )
            }
        }
    }

    fun refreshGeminiModels() {
        val key = keyStore.getKey() ?: return
        viewModelScope.launch {
            val res = gemini.fetchModels(key)
            if (res.isSuccess) {
                _availableModels.value = res.getOrNull().orEmpty()
            }
        }
    }

    fun completeOnboarding() {
        prefs.setOnboardingCompleted(true)
        _settings.update { it.copy(onboardingCompleted = true) }
    }

    fun requestContactsPermission() {
        _requestContactsPermissionEvent.update { it + 1 }
    }

    // ---------- History & Voice Notes ----------

    fun deleteAllHistory() {
        conversationHistory.clear()
        viewModelScope.launch(Dispatchers.IO) {
            repo.deleteAllMessages()
        }
    }

    fun deleteHistoryMessage(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.deleteMessage(id)
        }
    }

    fun addVoiceNote(title: String, content: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.addNote(title, content, _settings.value.language.code)
        }
    }

    fun deleteVoiceNote(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.deleteNote(id)
        }
    }

    fun speakNote(note: VoiceNoteEntity) {
        _currentScreen.value = AppScreen.MAIN
        speakSystemMessage(note.content)
    }

    private fun isNetworkConnected(): Boolean {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun onCleared() {
        super.onCleared()
        demoLevelJob?.cancel()
        activeQueryJob?.cancel()
        rmsCollectJob?.cancel()
        speechManager.destroy()
        ttsEngine.shutdown()
        JarvisForegroundService.onTalkRequested = null
        JarvisForegroundService.onStopRequested = null
    }
}
