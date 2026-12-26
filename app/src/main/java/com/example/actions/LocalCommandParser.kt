package com.example.actions

import com.example.data.JarvisLanguage

enum class VolumeTarget { MEDIA, RING, ALARM }
enum class VolumeOperation { UP, DOWN, MUTE, UNMUTE, SET_PERCENT }
enum class MediaOperation { PLAY, PAUSE, NEXT, PREVIOUS }
enum class SettingsPanelTarget { WIFI, BLUETOOTH, MOBILE_DATA }

sealed interface PhoneAction {
    data class SwitchLanguage(val language: JarvisLanguage) : PhoneAction
    data object GoodMorningBriefing : PhoneAction
    data class OpenApp(val appQuery: String) : PhoneAction
    data class YouTubeSearch(val query: String) : PhoneAction
    data class AdjustVolume(
        val target: VolumeTarget,
        val operation: VolumeOperation,
        val percent: Int? = null
    ) : PhoneAction
    data class MediaControl(val operation: MediaOperation) : PhoneAction
    data class SetFlashlight(val on: Boolean) : PhoneAction
    data class SetBrightness(val percent: Int?, val delta: Int = 0) : PhoneAction
    data class SetAlarm(val hour: Int, val minute: Int, val label: String = "JARVIS Alarm") : PhoneAction
    data class SetTimer(val seconds: Int, val label: String = "JARVIS Timer") : PhoneAction
    data class SetReminder(val title: String) : PhoneAction
    data class DialContact(val target: String) : PhoneAction
    data class PrepareMessage(val app: String, val recipient: String, val body: String) : PhoneAction
    data object OpenCamera : PhoneAction
    data class NavigateMaps(val destination: String) : PhoneAction
    data class WebSearch(val query: String) : PhoneAction
    data object BatteryStatus : PhoneAction
    data object TimeAndDate : PhoneAction
    data class OpenSettingsPanel(val target: SettingsPanelTarget) : PhoneAction
    data class CreateVoiceNote(val content: String) : PhoneAction
}

/**
 * Pure Kotlin multilingual on-device command parser (English, Telugu, Hindi, and mixed phrases).
 * Runs instantly before any network call so phone controls work offline and without an API key.
 */
object LocalCommandParser {

    fun parse(rawInput: String): PhoneAction? {
        val text = rawInput.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase()

        // 1. Language switch
        parseLanguageSwitch(text, lower)?.let { return it }

        // 2. Good Morning Jarvis briefing
        if (lower.contains("good morning") ||
            text.contains("శుభోదయం") ||
            text.contains("గుడ్ మార్నింగ్") ||
            text.contains("सुप्रभात") ||
            text.contains("गुड मॉर्निंग")
        ) {
            return PhoneAction.GoodMorningBriefing
        }

        // 3. YouTube search / play
        parseYouTube(text, lower)?.let { return it }

        // 4. Flashlight
        if (containsAny(lower, "flashlight", "torch", "flash light") ||
            containsAny(text, "టార్చ్", "ఫ్లాష్", "टॉर्च", "फ्लैश")
        ) {
            val isOff = containsAny(lower, "off", "stop", "close", "disable") ||
                containsAny(text, "ఆఫ్", "ఆపు", "బంద్", "बंद", "ऑफ")
            return PhoneAction.SetFlashlight(on = !isOff)
        }

        // 5. Brightness
        if (containsAny(lower, "brightness", "bright") ||
            containsAny(text, "బ్రైట్‌నెస్", "బ్రైట్నెస్", "ब्राइटनेस", "चमक")
        ) {
            val pct = extractPercent(text)
            return when {
                pct != null -> PhoneAction.SetBrightness(percent = pct)
                containsAny(lower, "down", "low", "decrease", "dim", "reduce") ||
                    containsAny(text, "తగ్గించు", "कम") -> PhoneAction.SetBrightness(null, delta = -20)
                else -> PhoneAction.SetBrightness(null, delta = 20)
            }
        }

        // 6. Volume
        parseVolume(text, lower)?.let { return it }

        // 7. Settings panels (Wi-Fi, Bluetooth, Mobile Data)
        if (containsAny(lower, "wi-fi", "wifi") || containsAny(text, "వైఫై", "वाईफाई")) {
            return PhoneAction.OpenSettingsPanel(SettingsPanelTarget.WIFI)
        }
        if (containsAny(lower, "bluetooth") || containsAny(text, "బ్లూటూత్", "ब्लूटूथ")) {
            return PhoneAction.OpenSettingsPanel(SettingsPanelTarget.BLUETOOTH)
        }
        if (containsAny(lower, "mobile data", "cellular data", "data on", "data off", "turn on data", "turn off data") ||
            containsAny(text, "మొబైల్ డేటా", "मोबाइल डेटा")
        ) {
            return PhoneAction.OpenSettingsPanel(SettingsPanelTarget.MOBILE_DATA)
        }

        // 8. Media controls
        parseMedia(text, lower)?.let { return it }

        // 9. Alarm & Timer & Reminder
        parseAlarmOrTimer(text, lower)?.let { return it }

        // 10. Battery, Time & Date
        if (containsAny(lower, "battery", "charge left", "power level") ||
            containsAny(text, "బ్యాటరీ", "बैटरी")
        ) {
            return PhoneAction.BatteryStatus
        }
        if (containsAny(lower, "what time", "current time", "tell me the time", "what's the time", "what is the date", "today's date", "what date", "time is it") ||
            lower == "time" || lower == "date" ||
            containsAny(text, "టైం ఎంత", "సమయం ఎంత", "తేదీ ఎంత", "समय क्या", "तारीख क्या", "कितने बजे")
        ) {
            return PhoneAction.TimeAndDate
        }

        // 11. Voice note
        val noteRegex = Regex("(?i)^(?:take a |save a |create a |make a |add a )?(?:voice )?note[:\\s]+(.+)$")
        noteRegex.find(text)?.let {
            return PhoneAction.CreateVoiceNote(it.groupValues[1].trim())
        }

        // 12. Camera
        if (containsAny(lower, "open camera", "take a photo", "take a picture", "selfie", "start camera") ||
            containsAny(text, "కెమెరా తెరువు", "ఫోటో తీయి", "कैमरा खोलो", "फोटो खींचो")
        ) {
            return PhoneAction.OpenCamera
        }

        // 13. Call / Dial
        parseCall(text, lower)?.let { return it }

        // 14. WhatsApp / SMS prepare message
        parseMessage(text, lower)?.let { return it }

        // 15. Maps navigation
        val navRegex = Regex("(?i)(?:navigate to|directions to|take me to|route to|open maps? for)\\s+(.+)")
        navRegex.find(text)?.let {
            return PhoneAction.NavigateMaps(it.groupValues[1].trim())
        }

        // 16. Web search
        val webRegex = Regex("(?i)(?:google|search google for|search the web for|web search for)\\s+(.+)")
        webRegex.find(text)?.let {
            return PhoneAction.WebSearch(it.groupValues[1].trim())
        }

        // 17. Open installed app (English, Telugu, Hindi)
        parseOpenApp(text, lower)?.let { return it }

        return null
    }

    private fun parseLanguageSwitch(text: String, lower: String): PhoneAction.SwitchLanguage? {
        if (containsAny(lower, "speak in telugu", "switch to telugu", "change language to telugu", "talk in telugu") ||
            text.contains("తెలుగులో మాట్లాడు") || text.contains("తెలుగు లో మాట్లాడు") ||
            text.contains("తెలుగులోకి మార్చు") || text.contains("तेलुगु में बोलो")
        ) {
            return PhoneAction.SwitchLanguage(JarvisLanguage.TELUGU)
        }
        if (containsAny(lower, "speak in hindi", "switch to hindi", "change language to hindi", "talk in hindi") ||
            text.contains("हिंदी में बोलो") || text.contains("हिन्दी में बोलो") ||
            text.contains("హిందీలో మాట్లాడు")
        ) {
            return PhoneAction.SwitchLanguage(JarvisLanguage.HINDI)
        }
        if (containsAny(lower, "speak in english", "switch to english", "change language to english", "talk in english") ||
            text.contains("ఇంగ్లీష్‌లో మాట్లాడు") || text.contains("ఇంగ్లీషులో మాట్లాడు") ||
            text.contains("इंग्लिश में बोलो") || text.contains("अंग्रेजी में बोलो")
        ) {
            return PhoneAction.SwitchLanguage(JarvisLanguage.ENGLISH)
        }
        return null
    }

    private fun parseYouTube(text: String, lower: String): PhoneAction.YouTubeSearch? {
        // Telugu mixed: "YouTube లో Telugu songs వెతుకు" or "యూట్యూబ్‌లో ... వెతుకు / ప్లే చెయ్"
        val tePattern = Regex("(?i)(?:youtube|యూట్యూబ్)\\s*(?:లో|lo|లోన)?\\s+(.+?)\\s+(?:వెతుకు|సెర్చ్|ప్లే\\s*చెయ్|ప్లే|చూపించు|పెట్టు|search|play)")
        tePattern.find(text)?.let {
            val q = it.groupValues[1].trim()
            if (q.isNotEmpty()) return PhoneAction.YouTubeSearch(q)
        }
        // Hindi mixed: "यूट्यूब पर X खोजो/चलाओ/सर्च करो"
        val hiPattern = Regex("(?i)(?:youtube|यूट्यूब)\\s*(?:पर|पे|par|pe)?\\s+(.+?)\\s+(?:खोजो|चलाओ|सर्च\\s*करो|बजाओ|दिखाओ|search|play)")
        hiPattern.find(text)?.let {
            val q = it.groupValues[1].trim()
            if (q.isNotEmpty()) return PhoneAction.YouTubeSearch(q)
        }
        // English: "search X on YouTube"
        val enSearchOnYt = Regex("(?i)(?:search|find|look up)\\s+(.+?)\\s+(?:on|in)\\s+youtube")
        enSearchOnYt.find(text)?.let {
            val q = it.groupValues[1].trim()
            if (q.isNotEmpty()) return PhoneAction.YouTubeSearch(q)
        }
        // "play X on YouTube"
        val enPlayOnYt = Regex("(?i)play\\s+(.+?)\\s+(?:on|in)\\s+youtube")
        enPlayOnYt.find(text)?.let {
            val q = it.groupValues[1].trim()
            if (q.isNotEmpty()) return PhoneAction.YouTubeSearch(q)
        }
        // "youtube X" when not just "open youtube"
        if (!lower.matches(Regex("(?:open|launch|start)\\s+youtube"))) {
            val directYt = Regex("(?i)(?:search\\s+)?youtube\\s+(?:for\\s+)?(.+)")
            directYt.find(text)?.let {
                val q = it.groupValues[1]
                    .removePrefix("lo ")
                    .removePrefix("లో ")
                    .removePrefix("पर ")
                    .trim()
                if (q.isNotEmpty() && !q.equals("app", ignoreCase = true)) {
                    return PhoneAction.YouTubeSearch(q)
                }
            }
        }
        // "play <song/video>" (excluding pure media play commands)
        val barePlay = Regex("(?i)^play\\s+(.+)$").find(text)
        if (barePlay != null) {
            val q = barePlay.groupValues[1].trim()
            if (q.isNotEmpty() && q.lowercase() !in setOf("music", "song", "audio", "media", "it", "this", "resume")) {
                return PhoneAction.YouTubeSearch(q)
            }
        }
        return null
    }

    private fun parseVolume(text: String, lower: String): PhoneAction.AdjustVolume? {
        val mentionsVolume = containsAny(lower, "volume", "sound", "mute", "unmute") ||
            containsAny(text, "వాల్యూమ్", "సౌండ్", "మ్యూట్", "आवाज़", "वॉल्यूम", "म्यूट")
        if (!mentionsVolume) return null

        val target = when {
            containsAny(lower, "alarm") || containsAny(text, "అలారం", "अलार्म") -> VolumeTarget.ALARM
            containsAny(lower, "ring", "ringtone") || containsAny(text, "రింగ్", "रिंगटोन") -> VolumeTarget.RING
            else -> VolumeTarget.MEDIA
        }

        if (containsAny(lower, "unmute") || containsAny(text, "అన్‌మ్యూట్", "अनम्यूट")) {
            return PhoneAction.AdjustVolume(target, VolumeOperation.UNMUTE)
        }
        if (containsAny(lower, "mute") || containsAny(text, "మ్యూట్", "म्यूट")) {
            return PhoneAction.AdjustVolume(target, VolumeOperation.MUTE)
        }

        val pct = extractPercent(text) ?: Regex("(?i)volume\\s+(?:to\\s+|at\\s+)?(\\d{1,3})\\b")
            .find(text)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..100 }
        if (pct != null) {
            return PhoneAction.AdjustVolume(target, VolumeOperation.SET_PERCENT, pct.coerceIn(0, 100))
        }
        if (containsAny(lower, "down", "lower", "decrease", "quieter", "reduce") ||
            containsAny(text, "తగ్గించు", "कम")
        ) {
            return PhoneAction.AdjustVolume(target, VolumeOperation.DOWN)
        }
        if (containsAny(lower, "up", "higher", "increase", "louder", "raise", "full", "max") ||
            containsAny(text, "పెంచు", "बढ़ाओ", "ज़्यादा")
        ) {
            val op = if (containsAny(lower, "full", "max")) VolumeOperation.SET_PERCENT else VolumeOperation.UP
            return PhoneAction.AdjustVolume(target, op, if (op == VolumeOperation.SET_PERCENT) 100 else null)
        }
        return null
    }

    private fun parseMedia(text: String, lower: String): PhoneAction.MediaControl? {
        return when {
            lower in setOf("pause", "pause music", "stop music", "pause media", "pause song") ||
                containsAny(text, "పాట ఆపు", "గానా రోకో", "म्यूजिक रोको") ->
                PhoneAction.MediaControl(MediaOperation.PAUSE)
            lower in setOf("play", "resume", "resume music", "play music", "continue music") ||
                containsAny(text, "పాట ప్లే చేయి", "म्यूजिक चलाओ") ->
                PhoneAction.MediaControl(MediaOperation.PLAY)
            containsAny(lower, "next song", "next track", "skip song", "skip track") || lower == "next" ||
                containsAny(text, "తదుపరి పాట", "अगला गाना") ->
                PhoneAction.MediaControl(MediaOperation.NEXT)
            containsAny(lower, "previous song", "previous track", "last song", "prev track") || lower == "previous" ||
                containsAny(text, "మునుపటి పాట", "पिछला गाना") ->
                PhoneAction.MediaControl(MediaOperation.PREVIOUS)
            else -> null
        }
    }

    private fun parseAlarmOrTimer(text: String, lower: String): PhoneAction? {
        if (containsAny(lower, "timer") || containsAny(text, "టైమర్", "टाइमर")) {
            val min = Regex("(\\d+)\\s*(?:min|minute|minutes|నిమిష|मिनट)").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val sec = Regex("(\\d+)\\s*(?:sec|second|seconds|సెక|सेकंड)").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val hr = Regex("(\\d+)\\s*(?:hr|hour|hours|గంట|घंट)").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val totalSec = hr * 3600 + min * 60 + sec
            if (totalSec > 0) return PhoneAction.SetTimer(totalSec)
        }
        if (containsAny(lower, "alarm") || containsAny(text, "అలారం", "अलार्म")) {
            val timeMatch = Regex("(?i)(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.)?").find(text)
            if (timeMatch != null) {
                var hour = timeMatch.groupValues[1].toIntOrNull() ?: 7
                val minute = timeMatch.groupValues[2].toIntOrNull() ?: 0
                val ampm = timeMatch.groupValues[3].lowercase()
                if (ampm.startsWith("p") && hour in 1..11) hour += 12
                if (ampm.startsWith("a") && hour == 12) hour = 0
                if (hour in 0..23 && minute in 0..59) {
                    return PhoneAction.SetAlarm(hour, minute)
                }
            }
        }
        val remMatch = Regex("(?i)^remind me(?: to)?\\s+(.+)$").find(text)
        if (remMatch != null) {
            return PhoneAction.SetReminder(remMatch.groupValues[1].trim())
        }
        return null
    }

    private fun parseCall(text: String, lower: String): PhoneAction.DialContact? {
        val m = Regex("(?i)^(?:call|dial|phone)\\s+(.+)$").find(text)
        if (m != null) return PhoneAction.DialContact(m.groupValues[1].trim())
        val te = Regex("(.+?)\\s*(?:కి|కు)\\s*(?:కాల్|ఫోన్)\\s*(?:చేయి|చెయ్)").find(text)
        if (te != null) return PhoneAction.DialContact(te.groupValues[1].trim())
        val hi = Regex("(.+?)\\s*(?:को)\\s*(?:कॉल|फोन)\\s*(?:लगाओ|करो)").find(text)
        if (hi != null) return PhoneAction.DialContact(hi.groupValues[1].trim())
        return null
    }

    private fun parseMessage(text: String, lower: String): PhoneAction.PrepareMessage? {
        val wa = Regex("(?i)(?:send )?whatsapp(?: message)? to\\s+(.+?)\\s+(?:saying|message|text|:)\\s*(.+)").find(text)
        if (wa != null) return PhoneAction.PrepareMessage("whatsapp", wa.groupValues[1].trim(), wa.groupValues[2].trim())
        val sms = Regex("(?i)(?:send )?(?:sms|message|text) to\\s+(.+?)\\s+(?:saying|message|text|:)\\s*(.+)").find(text)
        if (sms != null) return PhoneAction.PrepareMessage("sms", sms.groupValues[1].trim(), sms.groupValues[2].trim())
        return null
    }

    private fun parseOpenApp(text: String, lower: String): PhoneAction.OpenApp? {
        Regex("(?i)^(?:open|launch|start)\\s+(?:the\\s+)?(.+?)(?:\\s+app)?$").find(text)?.let {
            val q = it.groupValues[1].trim()
            if (q.isNotEmpty() && !q.contains("settings panel")) return PhoneAction.OpenApp(q)
        }
        Regex("(.+?)\\s*(?:యాప్\\s*)?(?:తెరువు|ఓపెన్\\s*చేయి|ఓపెన్\\s*చెయ్|ఓపెన్)").find(text)?.let {
            val q = it.groupValues[1].trim()
            if (q.isNotEmpty()) return PhoneAction.OpenApp(q)
        }
        Regex("(.+?)\\s*(?:ऐप\\s*)?(?:खोलो|ओपन\\s*करो|चलाओ)").find(text)?.let {
            val q = it.groupValues[1].trim()
            if (q.isNotEmpty()) return PhoneAction.OpenApp(q)
        }
        return null
    }

    private fun extractPercent(text: String): Int? {
        return Regex("(\\d{1,3})\\s*(?:%|percent|per cent|శాతం|प्रतिशत|परसेंट)", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100)
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }
}
