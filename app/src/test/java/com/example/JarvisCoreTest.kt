package com.example

import com.example.actions.LocalCommandParser
import com.example.actions.PhoneAction
import com.example.actions.SettingsPanelTarget
import com.example.actions.VolumeOperation
import com.example.actions.VolumeTarget
import com.example.ai.GeminiClient
import com.example.audio.RoboticVoiceProcessor
import com.example.data.JarvisLanguage
import com.example.speech.WakeWordDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class JarvisCoreTest {

    @Test
    fun `wake word handles english telugu hindi and near misses`() {
        val r1 = WakeWordDetector.detect("Hey Jarvis, open WhatsApp")
        assertTrue(r1.detected)
        assertFalse(r1.wakeWordOnly)
        assertEquals("open WhatsApp", r1.trailingCommand)

        val r2 = WakeWordDetector.detect("OK Jarvis, YouTube లో Telugu songs వెతుకు")
        assertTrue(r2.detected)
        assertEquals("YouTube లో Telugu songs వెతుకు", r2.trailingCommand)

        val r3 = WakeWordDetector.detect("jarves")
        assertTrue(r3.detected)
        assertTrue(r3.wakeWordOnly)

        val r4 = WakeWordDetector.detect("జార్విస్")
        assertTrue(r4.detected)
        assertTrue(r4.wakeWordOnly)

        val r5 = WakeWordDetector.detect("जार्विस टॉर्च चालू करो")
        assertTrue(r5.detected)
        assertEquals("टॉर्च चालू करो", r5.trailingCommand)
    }

    @Test
    fun `local parser handles key commands in all three languages`() {
        val openWa = LocalCommandParser.parse("open WhatsApp")
        assertEquals(PhoneAction.OpenApp("WhatsApp"), openWa)

        val ytTe = LocalCommandParser.parse("YouTube లో Telugu songs వెతుకు")
        assertEquals(PhoneAction.YouTubeSearch("Telugu songs"), ytTe)

        val vol = LocalCommandParser.parse("volume 50 percent")
        assertEquals(
            PhoneAction.AdjustVolume(VolumeTarget.MEDIA, VolumeOperation.SET_PERCENT, 50),
            vol
        )

        assertEquals(
            PhoneAction.SwitchLanguage(JarvisLanguage.TELUGU),
            LocalCommandParser.parse("తెలుగులో మాట్లాడు")
        )
        assertEquals(
            PhoneAction.SwitchLanguage(JarvisLanguage.HINDI),
            LocalCommandParser.parse("हिंदी में बोलो")
        )
        assertEquals(
            PhoneAction.OpenSettingsPanel(SettingsPanelTarget.WIFI),
            LocalCommandParser.parse("turn on wifi")
        )
    }

    @Test
    fun `robotic dsp processes pcm and generates normalized rms envelope`() {
        val sr = 16000
        val input = ShortArray(sr / 2) { i ->
            (sin(2.0 * PI * 440.0 * i / sr) * 18000.0).toInt().toShort()
        }
        val out = RoboticVoiceProcessor.processPcm16(input, sr, effectStrength = 0.30f)
        assertEquals(input.size, out.size)
        val peak = RoboticVoiceProcessor.peakAmplitude(out)
        assertTrue("Processed peak should be audible and bounded: $peak", peak > 0.2f && peak <= 1.0f)

        val env = RoboticVoiceProcessor.computeRmsEnvelope(out, sr)
        assertTrue(env.isNotEmpty())
        assertTrue(env.all { it in 0f..1f })
    }

    @Test
    fun `sentence splitter emits complete streaming sentences immediately`() {
        val buf = StringBuilder("Hello there. How can I help")
        val first = GeminiClient.drainCompleteSentences(buf)
        assertEquals(listOf("Hello there."), first)
        assertEquals("How can I help", buf.toString())

        val bufHi = StringBuilder("नमस्ते जार्विस। सब ठीक है")
        val hi = GeminiClient.drainCompleteSentences(bufHi)
        assertNotNull(hi.firstOrNull())
        assertEquals("नमस्ते जार्विस।", hi.first())
    }
}
