package com.example.speech

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.data.JarvisLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single-instance Android SpeechRecognizer wrapper.
 * - Guarantees at most one active SpeechRecognizer instance at any time.
 * - Prefers on-device recognition on Android 12+ when available.
 * - Delivers partial results and normalized microphone RMS level.
 * - Restarts safely with exponential back-off when continuous wake-word listening is active.
 */
class JarvisSpeechManager(
    private val context: Context,
    private val onPartialResult: (String) -> Unit,
    private val onFinalResult: (String) -> Unit,
    private val onErrorEvent: (code: Int, fatalForSession: Boolean) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var isListeningInternal = false
    private var continuousMode = false
    private var pausedForSpeech = false
    private var currentLanguage: JarvisLanguage = JarvisLanguage.ENGLISH
    private var backoffAttempt = 0
    private var pendingRestartRunnable: Runnable? = null
    private var destroyed = false

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _isRecognizerActive = MutableStateFlow(false)
    val isRecognizerActive: StateFlow<Boolean> = _isRecognizerActive.asStateFlow()

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(language: JarvisLanguage, continuousWakeMode: Boolean) {
        mainHandler.post {
            if (destroyed) return@post
            currentLanguage = language
            continuousMode = continuousWakeMode
            pausedForSpeech = false
            cancelPendingRestart()
            startInternal()
        }
    }

    fun pauseForSpeaking() {
        mainHandler.post {
            pausedForSpeech = true
            cancelPendingRestart()
            stopAndClearRecognizer()
        }
    }

    fun resumeAfterSpeaking(language: JarvisLanguage, continuousWakeMode: Boolean) {
        mainHandler.post {
            if (destroyed) return@post
            currentLanguage = language
            continuousMode = continuousWakeMode
            pausedForSpeech = false
            if (continuousMode) {
                scheduleRestart(delayMs = 220L)
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            continuousMode = false
            pausedForSpeech = false
            cancelPendingRestart()
            stopAndClearRecognizer()
        }
    }

    fun destroy() {
        mainHandler.post {
            destroyed = true
            continuousMode = false
            pausedForSpeech = false
            cancelPendingRestart()
            stopAndClearRecognizer()
        }
    }

    private fun startInternal() {
        if (destroyed || pausedForSpeech) return
        if (!isAvailable()) {
            onErrorEvent(SpeechRecognizer.ERROR_CLIENT, true)
            return
        }

        // Never run two recognizers at once
        stopAndClearRecognizer()

        val rec = createBestRecognizer() ?: run {
            onErrorEvent(SpeechRecognizer.ERROR_CLIENT, true)
            return
        }
        recognizer = rec
        rec.setRecognitionListener(listener)

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLanguage.bcp47)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, currentLanguage.bcp47)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        }

        runCatching {
            isListeningInternal = true
            _isRecognizerActive.value = true
            rec.startListening(intent)
        }.onFailure {
            isListeningInternal = false
            _isRecognizerActive.value = false
            stopAndClearRecognizer()
            if (continuousMode && !pausedForSpeech) {
                scheduleBackoffRestart()
            } else {
                onErrorEvent(SpeechRecognizer.ERROR_CLIENT, true)
            }
        }
    }

    private fun createBestRecognizer(): SpeechRecognizer? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            ) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
        } catch (_: Exception) {
            runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        }
    }

    private fun stopAndClearRecognizer() {
        isListeningInternal = false
        _isRecognizerActive.value = false
        _rmsLevel.value = 0f
        val old = recognizer
        recognizer = null
        if (old != null) {
            runCatching { old.setRecognitionListener(null) }
            runCatching { old.cancel() }
            runCatching { old.destroy() }
        }
    }

    private fun cancelPendingRestart() {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
    }

    private fun scheduleBackoffRestart() {
        backoffAttempt = (backoffAttempt + 1).coerceAtMost(5)
        val delayMs = (350L shl (backoffAttempt - 1)).coerceAtMost(6000L)
        scheduleRestart(delayMs)
    }

    private fun scheduleRestart(delayMs: Long) {
        cancelPendingRestart()
        val task = Runnable {
            pendingRestartRunnable = null
            if (!destroyed && !pausedForSpeech && continuousMode) {
                startInternal()
            }
        }
        pendingRestartRunnable = task
        mainHandler.postDelayed(task, delayMs)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            backoffAttempt = 0
            _isRecognizerActive.value = true
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            // Typical Android RMS dB ranges from -2 to ~10
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            _rmsLevel.value = normalized
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _rmsLevel.value = 0f
        }

        override fun onError(error: Int) {
            isListeningInternal = false
            _isRecognizerActive.value = false
            _rmsLevel.value = 0f
            stopAndClearRecognizer()

            if (pausedForSpeech || destroyed) return

            val fatal = error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
                error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED

            if (continuousMode && !fatal) {
                val baseDelay = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 350L
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 900L
                    else -> null
                }
                if (baseDelay != null) {
                    scheduleRestart(baseDelay)
                } else {
                    scheduleBackoffRestart()
                }
            } else {
                onErrorEvent(error, fatal)
            }
        }

        override fun onResults(results: Bundle?) {
            isListeningInternal = false
            _isRecognizerActive.value = false
            _rmsLevel.value = 0f
            backoffAttempt = 0

            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val best = matches?.firstOrNull()?.trim().orEmpty()
            stopAndClearRecognizer()

            if (best.isNotEmpty()) {
                onFinalResult(best)
            } else if (continuousMode && !pausedForSpeech) {
                scheduleRestart(350L)
            } else {
                onErrorEvent(SpeechRecognizer.ERROR_NO_MATCH, false)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (pausedForSpeech || destroyed) return
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val best = matches?.firstOrNull()?.trim().orEmpty()
            if (best.isNotEmpty()) {
                onPartialResult(best)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}
