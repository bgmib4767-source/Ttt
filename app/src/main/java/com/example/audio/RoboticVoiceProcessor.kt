package com.example.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure Kotlin 16-bit PCM DSP processor for JARVIS robotic voice synthesis.
 * Applies:
 * - Ring modulation near 50 Hz mixed ~30% (scaled by [effectStrength])
 * - 15 ms metallic echo delay with controlled feedback
 * - Soft tanh limiting to prevent clipping
 * - 20 ms RMS loudness envelope for real-time orb animation
 */
object RoboticVoiceProcessor {

    data class ProcessedAudio(
        val pcmSamples: ShortArray,
        val sampleRate: Int,
        val channels: Int,
        val durationMs: Long,
        val rmsEnvelope: FloatArray,
        val envelopeFrameMs: Int
    )

    private const val RING_MOD_HZ = 50.0
    private const val ECHO_DELAY_MS = 15
    private const val ENVELOPE_FRAME_MS = 20

    fun parseAndProcessWav(
        wavBytes: ByteArray,
        effectStrength: Float
    ): ProcessedAudio? {
        if (wavBytes.size < 44) return null
        val buf = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)

        val riff = String(wavBytes, 0, 4, Charsets.US_ASCII)
        val wave = String(wavBytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") return null

        var offset = 12
        var sampleRate = 22050
        var channels = 1
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= wavBytes.size) {
            val chunkId = String(wavBytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(offset + 4)
            val chunkDataStart = offset + 8
            if (chunkSize < 0) break

            when (chunkId) {
                "fmt " -> {
                    if (chunkDataStart + 16 <= wavBytes.size) {
                        channels = buf.getShort(chunkDataStart + 2).toInt().coerceAtLeast(1)
                        sampleRate = buf.getInt(chunkDataStart + 4).coerceIn(8000, 96000)
                        bitsPerSample = buf.getShort(chunkDataStart + 14).toInt()
                    }
                }
                "data" -> {
                    dataOffset = chunkDataStart
                    dataSize = minOf(chunkSize, wavBytes.size - chunkDataStart)
                    break
                }
            }
            val padded = if (chunkSize % 2 == 1) chunkSize + 1 else chunkSize
            offset = chunkDataStart + padded
        }

        if (dataOffset < 0 || dataSize <= 0 || bitsPerSample != 16) return null

        val totalSamples = dataSize / 2
        val rawSamples = ShortArray(totalSamples)
        val pcmBuf = ByteBuffer.wrap(wavBytes, dataOffset, totalSamples * 2)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until totalSamples) {
            rawSamples[i] = pcmBuf.short
        }

        // Convert to mono for clean robotic modulation & AudioTrack simplicity
        val monoSamples = if (channels == 1) {
            rawSamples
        } else {
            val frames = totalSamples / channels
            ShortArray(frames) { frame ->
                var sum = 0
                val base = frame * channels
                for (c in 0 until channels) {
                    sum += rawSamples[base + c].toInt()
                }
                (sum / channels).toShort()
            }
        }

        val processed = processPcm16(monoSamples, sampleRate, effectStrength)
        val envelope = computeRmsEnvelope(processed, sampleRate, ENVELOPE_FRAME_MS)
        val durationMs = (processed.size.toLong() * 1000L) / sampleRate.coerceAtLeast(1)

        return ProcessedAudio(
            pcmSamples = processed,
            sampleRate = sampleRate,
            channels = 1,
            durationMs = durationMs.coerceAtLeast(1L),
            rmsEnvelope = envelope,
            envelopeFrameMs = ENVELOPE_FRAME_MS
        )
    }

    /**
     * Pure PCM transformation suitable for unit testing.
     * When [effectStrength] == 0.30f (default), ring modulation mix is ~30% and 15 ms echo is subtle.
     */
    fun processPcm16(
        input: ShortArray,
        sampleRate: Int,
        effectStrength: Float
    ): ShortArray {
        val strength = effectStrength.coerceIn(0f, 1f)
        if (input.isEmpty() || strength <= 0.001f) return input.copyOf()

        val output = ShortArray(input.size)
        val delaySamples = max(1, (sampleRate * ECHO_DELAY_MS) / 1000)
        val delayBuffer = FloatArray(delaySamples)
        var delayIdx = 0

        val ringMix = strength.coerceIn(0f, 0.85f)
        val echoWet = (0.28f * (strength / 0.30f)).coerceIn(0f, 0.42f)
        val echoFeedback = (0.22f * (strength / 0.30f)).coerceIn(0f, 0.35f)
        val omega = 2.0 * PI * RING_MOD_HZ / sampleRate.toDouble()

        for (i in input.indices) {
            val dry = input[i].toFloat() / 32768f
            val carrier = sin(omega * i).toFloat()
            val ringMod = dry * carrier
            val modulated = dry * (1f - ringMix) + ringMod * ringMix

            val delayed = delayBuffer[delayIdx]
            delayBuffer[delayIdx] = (modulated + delayed * echoFeedback).coerceIn(-1.2f, 1.2f)
            delayIdx++
            if (delayIdx >= delaySamples) delayIdx = 0

            val mixed = modulated + delayed * echoWet
            val limited = tanh(mixed.toDouble() * 1.15).toFloat() / 0.82f
            val clamped = limited.coerceIn(-1f, 1f)
            output[i] = (clamped * 32767f).toInt().toShort()
        }
        return output
    }

    fun computeRmsEnvelope(
        samples: ShortArray,
        sampleRate: Int,
        frameMs: Int = ENVELOPE_FRAME_MS
    ): FloatArray {
        if (samples.isEmpty()) return floatArrayOf(0f)
        val frameSize = max(1, (sampleRate * frameMs) / 1000)
        val frameCount = (samples.size + frameSize - 1) / frameSize
        val envelope = FloatArray(frameCount)
        var peak = 0.001f

        for (f in 0 until frameCount) {
            val start = f * frameSize
            val end = minOf(samples.size, start + frameSize)
            var sumSq = 0.0
            for (i in start until end) {
                val v = samples[i].toDouble() / 32768.0
                sumSq += v * v
            }
            val rms = sqrt(sumSq / (end - start).coerceAtLeast(1)).toFloat()
            envelope[f] = rms
            if (rms > peak) peak = rms
        }

        // Normalize to 0..1 for responsive orb modulation
        for (f in envelope.indices) {
            envelope[f] = (envelope[f] / peak).coerceIn(0f, 1f)
        }
        return envelope
    }

    fun peakAmplitude(samples: ShortArray): Float {
        var maxVal = 0
        for (s in samples) {
            val a = abs(s.toInt())
            if (a > maxVal) maxVal = a
        }
        return maxVal / 32768f
    }
}
