package com.example.audio

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.data.JarvisLanguage
import com.example.data.JarvisSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class VoiceOption(
    val name: String,
    val label: String,
    val localeTag: String,
    val isOffline: Boolean
)

/**
 * Lazy on-device TextToSpeech engine with two playback modes:
 * - Robotic ON: synthesizeToFile -> RoboticVoiceProcessor (50 Hz ring mod + 15 ms echo) -> AudioTrack
 *   with live RMS loudness driving the orb and word timing spread over the clip length.
 * - Robotic OFF: direct tts.speak() with UtteranceProgressListener.onRangeStart word sync.
 *
 * Supports queuing sentences one by one so Gemini streaming begins speaking on sentence 1.
 */
class JarvisTtsEngine(
    private val context: Context,
    private val onSpeakingStarted: (String) -> Unit,
    private val onWordChanged: (wordIndex: Int, fullText: String) -> Unit,
    private val onAudioLevel: (Float) -> Unit,
    private val onQueueDrained: () -> Unit,
    private val onLanguageDataMissing: (JarvisLanguage) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var tts: TextToSpeech? = null
    private var initDeferred: CompletableDeferred<Boolean>? = null
    private val synthesisResults = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val speakDoneResults = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var interrupted = false

    @Volatile
    private var activeSentenceWords: List<String> = emptyList()

    @Volatile
    private var activeSentenceText: String = ""

    private data class QueuedUtterance(
        val text: String,
        val settings: JarvisSettings,
        val generation: Long
    )

    @Volatile
    private var currentGeneration = 0L

    private var queueChannel = Channel<QueuedUtterance>(Channel.UNLIMITED)
    private var consumerJob: Job? = null

    init {
        startConsumer()
    }

    private fun startConsumer() {
        consumerJob?.cancel()
        consumerJob = scope.launch {
            for (item in queueChannel) {
                if (item.generation != currentGeneration || interrupted) continue
                try {
                    speakSingle(item.text, item.settings, item.generation)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    // Fail gracefully without locking the assistant in SPEAKING
                }
                if (queueChannel.isEmpty && item.generation == currentGeneration && !interrupted) {
                    onAudioLevel(0f)
                    onQueueDrained()
                }
            }
        }
    }

    suspend fun ensureInitialized(): Boolean = withContext(Dispatchers.Main) {
        if (tts != null && initDeferred?.isCompleted == true) {
            return@withContext initDeferred?.getCompleted() == true
        }
        val existing = initDeferred
        if (existing != null) {
            return@withContext withTimeoutOrNull(6000) { existing.await() } ?: false
        }
        val deferred = CompletableDeferred<Boolean>()
        initDeferred = deferred
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                val ok = status == TextToSpeech.SUCCESS
                if (ok) attachListener()
                deferred.complete(ok)
            }
        } catch (_: Exception) {
            deferred.complete(false)
        }
        withTimeoutOrNull(6000) { deferred.await() } ?: false
    }

    private fun attachListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (!utteranceId.isNullOrEmpty() && utteranceId.startsWith("dir_")) {
                    onAudioLevel(0.45f)
                }
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId == null) return
                synthesisResults.remove(utteranceId)?.complete(true)
                speakDoneResults.remove(utteranceId)?.complete(Unit)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == null) return
                synthesisResults.remove(utteranceId)?.complete(false)
                speakDoneResults.remove(utteranceId)?.complete(Unit)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId == null) return
                synthesisResults.remove(utteranceId)?.complete(false)
                speakDoneResults.remove(utteranceId)?.complete(Unit)
            }

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                if (utteranceId == null || !utteranceId.startsWith("dir_")) return
                if (interrupted) return
                val full = activeSentenceText
                val words = activeSentenceWords
                if (full.isEmpty() || words.isEmpty()) return
                val wordIdx = findWordIndexAtChar(full, words, start)
                onWordChanged(wordIdx, full)
                onAudioLevel(0.55f + (wordIdx % 3) * 0.14f)
            }
        })
    }

    fun enqueue(text: String, settings: JarvisSettings, flushPrevious: Boolean = false) {
        val cleaned = cleanForSpeech(text)
        if (cleaned.isEmpty()) return
        if (flushPrevious) {
            interrupt(notifyIdle = false)
        }
        interrupted = false
        val gen = currentGeneration
        queueChannel.trySend(QueuedUtterance(cleaned, settings, gen))
    }

    /**
     * Speaks a single utterance synchronously inside a coroutine (useful for Test voice).
     */
    suspend fun speakImmediateAndWait(text: String, settings: JarvisSettings) {
        interrupt(notifyIdle = false)
        interrupted = false
        val gen = currentGeneration
        val cleaned = cleanForSpeech(text)
        if (cleaned.isEmpty()) return
        speakSingle(cleaned, settings, gen)
        onAudioLevel(0f)
        onQueueDrained()
    }

    private suspend fun speakSingle(text: String, settings: JarvisSettings, gen: Long) {
        if (gen != currentGeneration || interrupted) return
        val ready = ensureInitialized()
        if (!ready) return
        val engine = tts ?: return

        val langAvailable = applyLanguageAndVoice(engine, settings)
        if (!langAvailable) {
            onLanguageDataMissing(settings.language)
        }

        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        activeSentenceText = text
        activeSentenceWords = words
        onSpeakingStarted(text)

        if (settings.roboticEffectEnabled && settings.effectStrength > 0.01f) {
            val played = speakWithRoboticDsp(engine, text, words, settings, gen)
            if (!played && gen == currentGeneration && !interrupted) {
                speakDirect(engine, text, words, gen)
            }
        } else {
            speakDirect(engine, text, words, gen)
        }
    }

    private suspend fun speakWithRoboticDsp(
        engine: TextToSpeech,
        text: String,
        words: List<String>,
        settings: JarvisSettings,
        gen: Long
    ): Boolean {
        val cacheFile = File(context.cacheDir, "jarvis_tts_${UUID.randomUUID()}.wav")
        val utteranceId = "syn_${UUID.randomUUID()}"
        val done = CompletableDeferred<Boolean>()
        synthesisResults[utteranceId] = done

        return try {
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            val res = withContext(Dispatchers.Main) {
                engine.synthesizeToFile(text, params, cacheFile, utteranceId)
            }
            if (res != TextToSpeech.SUCCESS) {
                synthesisResults.remove(utteranceId)
                return false
            }

            val ok = withTimeoutOrNull(12_000) { done.await() } ?: false
            synthesisResults.remove(utteranceId)
            if (!ok || !cacheFile.exists() || gen != currentGeneration || interrupted) {
                return ok
            }

            val wavBytes = cacheFile.readBytes()
            val processed = RoboticVoiceProcessor.parseAndProcessWav(
                wavBytes = wavBytes,
                effectStrength = settings.effectStrength
            ) ?: return false

            playProcessedAudio(processed, text, words, gen)
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { cacheFile.delete() }
            synthesisResults.remove(utteranceId)
        }
    }

    private suspend fun playProcessedAudio(
        audio: RoboticVoiceProcessor.ProcessedAudio,
        fullText: String,
        words: List<String>,
        gen: Long
    ) = withContext(Dispatchers.IO) {
        val minBuf = AudioTrack.getMinBufferSize(
            audio.sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(audio.sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, 4096))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeTrack = track
        try {
            track.play()
            val totalSamples = audio.pcmSamples.size
            val chunkSize = maxOf(256, (audio.sampleRate * audio.envelopeFrameMs) / 1000)
            var sampleOffset = 0
            var lastWordIdx = -1

            while (isActive && sampleOffset < totalSamples && gen == currentGeneration && !interrupted) {
                val count = minOf(chunkSize, totalSamples - sampleOffset)
                val written = track.write(audio.pcmSamples, sampleOffset, count)
                if (written <= 0) break

                val frameIdx = (sampleOffset / chunkSize).coerceIn(0, audio.rmsEnvelope.lastIndex)
                val level = audio.rmsEnvelope[frameIdx]
                onAudioLevel(level)

                if (words.isNotEmpty()) {
                    val progress = sampleOffset.toFloat() / totalSamples.toFloat()
                    val wordIdx = (progress * words.size).toInt().coerceIn(0, words.lastIndex)
                    if (wordIdx != lastWordIdx) {
                        lastWordIdx = wordIdx
                        onWordChanged(wordIdx, fullText)
                    }
                }
                sampleOffset += written
            }

            if (gen == currentGeneration && !interrupted && words.isNotEmpty()) {
                onWordChanged(words.lastIndex, fullText)
            }
            // Wait briefly for tail buffers to finish draining
            if (gen == currentGeneration && !interrupted) {
                delay(80)
            }
        } catch (_: Exception) {
            // AudioTrack may throw if interrupted concurrently
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
            if (activeTrack === track) activeTrack = null
        }
    }

    private suspend fun speakDirect(
        engine: TextToSpeech,
        text: String,
        words: List<String>,
        gen: Long
    ) {
        if (gen != currentGeneration || interrupted) return
        val utteranceId = "dir_${UUID.randomUUID()}"
        val done = CompletableDeferred<Unit>()
        speakDoneResults[utteranceId] = done
        if (words.isNotEmpty()) onWordChanged(0, text)

        try {
            val res = withContext(Dispatchers.Main) {
                engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            }
            if (res == TextToSpeech.SUCCESS) {
                withTimeoutOrNull(25_000) { done.await() }
            }
        } finally {
            speakDoneResults.remove(utteranceId)
        }
    }

    private suspend fun applyLanguageAndVoice(engine: TextToSpeech, settings: JarvisSettings): Boolean =
        withContext(Dispatchers.Main) {
            val targetLocale = settings.language.toLocale()
            val availability = engine.isLanguageAvailable(targetLocale)
            val ok = availability != TextToSpeech.LANG_MISSING_DATA &&
                availability != TextToSpeech.LANG_NOT_SUPPORTED
            runCatching { engine.language = targetLocale }
            runCatching { engine.setPitch(settings.pitch) }
            runCatching { engine.setSpeechRate(settings.speed) }

            val preferredName = settings.selectedVoiceNames[settings.language.code]
            if (!preferredName.isNullOrBlank()) {
                val match = runCatching {
                    engine.voices?.firstOrNull { it.name == preferredName }
                }.getOrNull()
                if (match != null) {
                    runCatching { engine.voice = match }
                }
            } else {
                // Pick best matching offline voice for selected language if available
                val best = runCatching {
                    engine.voices
                        ?.filter { it.locale.language.equals(targetLocale.language, ignoreCase = true) }
                        ?.sortedWith(
                            compareByDescending<Voice> { it.locale.country.equals(targetLocale.country, ignoreCase = true) }
                                .thenBy { it.isNetworkConnectionRequired }
                                .thenByDescending { it.quality }
                        )
                        ?.firstOrNull()
                }.getOrNull()
                if (best != null) {
                    runCatching { engine.voice = best }
                }
            }
            ok
        }

    suspend fun getVoicesForLanguage(language: JarvisLanguage): Pair<List<VoiceOption>, Boolean> {
        val ready = ensureInitialized()
        if (!ready) return emptyList<VoiceOption>() to true
        val engine = tts ?: return emptyList<VoiceOption>() to true
        return withContext(Dispatchers.Main) {
            val locale = language.toLocale()
            val availability = runCatching { engine.isLanguageAvailable(locale) }
                .getOrDefault(TextToSpeech.LANG_MISSING_DATA)
            val missing = availability == TextToSpeech.LANG_MISSING_DATA ||
                availability == TextToSpeech.LANG_NOT_SUPPORTED

            val voices = runCatching {
                engine.voices
                    ?.filter { it.locale.language.equals(locale.language, ignoreCase = true) }
                    ?.sortedWith(
                        compareByDescending<Voice> { it.locale.country.equals(locale.country, ignoreCase = true) }
                            .thenBy { it.isNetworkConnectionRequired }
                            .thenBy { it.name }
                    )
                    ?.map { v ->
                        val country = v.locale.displayCountry.takeIf { it.isNotBlank() } ?: v.locale.toLanguageTag()
                        val mode = if (v.isNetworkConnectionRequired) "Online" else "Offline"
                        VoiceOption(
                            name = v.name,
                            label = "$country • ${v.name.substringAfterLast("-").take(14)} ($mode)",
                            localeTag = v.locale.toLanguageTag(),
                            isOffline = !v.isNetworkConnectionRequired
                        )
                    }.orEmpty()
            }.getOrDefault(emptyList())
            voices to missing
        }
    }

    fun openVoiceDataInstaller(activityContext: Context) {
        runCatching {
            val intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(intent)
        }
    }

    fun interrupt(notifyIdle: Boolean = true) {
        interrupted = true
        currentGeneration++
        runCatching {
            while (queueChannel.tryReceive().isSuccess) {
                // Drain queued sentences
            }
        }
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
            activeTrack?.stop()
        }
        runCatching { tts?.stop() }
        speakDoneResults.values.forEach { it.complete(Unit) }
        speakDoneResults.clear()
        synthesisResults.values.forEach { it.complete(false) }
        synthesisResults.clear()
        onAudioLevel(0f)
        if (notifyIdle) onQueueDrained()
    }

    fun shutdown() {
        interrupt(notifyIdle = false)
        consumerJob?.cancel()
        queueChannel.close()
        runCatching { tts?.shutdown() }
        tts = null
        initDeferred = null
    }

    private fun findWordIndexAtChar(full: String, words: List<String>, charStart: Int): Int {
        var cursor = 0
        for (i in words.indices) {
            val idx = full.indexOf(words[i], cursor)
            if (idx < 0) continue
            val end = idx + words[i].length
            if (charStart in idx..end || charStart < idx) return i
            cursor = end
        }
        return words.lastIndex.coerceAtLeast(0)
    }

    private fun cleanForSpeech(input: String): String {
        return input
            .replace(Regex("[*_`#~]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
