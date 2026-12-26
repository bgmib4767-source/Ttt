package com.example.data

import java.util.Locale

enum class AssistantState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

enum class JarvisLanguage(
    val code: String,
    val bcp47: String,
    val shortLabel: String,
    val nativeName: String,
    val englishName: String
) {
    TELUGU("te", "te-IN", "TE", "తెలుగు", "Telugu"),
    ENGLISH("en", "en-IN", "EN", "English", "English"),
    HINDI("hi", "hi-IN", "HI", "हिन्दी", "Hindi");

    fun toLocale(): Locale = Locale.forLanguageTag(bcp47)

    companion object {
        fun fromCode(code: String?): JarvisLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ENGLISH
    }
}

enum class GeminiModelTier(
    val defaultModelId: String,
    val label: String,
    val description: String
) {
    FAST("gemini-3.5-flash-lite", "Fast", "Lowest latency replies"),
    SMART("gemini-3.8-flash", "Smart", "Deeper reasoning & detail")
}

enum class CaptionSpeaker {
    USER,
    JARVIS
}

data class CaptionState(
    val speaker: CaptionSpeaker = CaptionSpeaker.JARVIS,
    val fullText: String = "",
    val words: List<String> = emptyList(),
    val activeWordIndex: Int = -1,
    val burstToken: Int = 0
)

data class AppLaunchCandidate(
    val label: String,
    val packageName: String
)

data class JarvisSettings(
    val language: JarvisLanguage = JarvisLanguage.ENGLISH,
    val roboticEffectEnabled: Boolean = true,
    val pitch: Float = 0.75f,
    val speed: Float = 1.05f,
    val effectStrength: Float = 0.30f,
    val selectedVoiceNames: Map<String, String> = emptyMap(),
    val modelTier: GeminiModelTier = GeminiModelTier.FAST,
    val customModelId: String? = null,
    val backgroundModeEnabled: Boolean = false,
    val wakeWordEnabled: Boolean = true,
    val weatherCity: String = "",
    val onboardingCompleted: Boolean = false,
    val hasApiKey: Boolean = false,
    val awaitingCityForBriefing: Boolean = false
) {
    val activeModelId: String
        get() = customModelId?.takeIf { it.isNotBlank() } ?: modelTier.defaultModelId
}

enum class AppScreen {
    MAIN,
    SETTINGS,
    HISTORY,
    NOTES
}

object LocalizedMessages {
    fun yesAck(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "చెప్పండి?"
        JarvisLanguage.HINDI -> "जी, बोलिए?"
        JarvisLanguage.ENGLISH -> "Yes?"
    }

    fun noApiKey(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "దయచేసి సెట్టింగ్స్‌లో మీ Gemini API కీని జోడించండి. ఫోన్ నియంత్రణలు ఇంటర్నెట్ లేకుండా కూడా పని చేస్తాయి."
        JarvisLanguage.HINDI -> "कृपया सेटिंग्स में अपनी Gemini API की जोड़ें। फोन कंट्रोल अभी भी ऑफलाइन काम करते हैं।"
        JarvisLanguage.ENGLISH -> "Please add your Gemini API key in Settings. Phone controls still work offline."
    }

    fun invalidApiKey(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "ఆ API కీ చెల్లదు. దయచేసి సెట్టింగ్స్‌లో దాన్ని తనిఖీ చేయండి."
        JarvisLanguage.HINDI -> "यह API की अमान्य है। कृपया सेटिंग्स में इसे जांचें।"
        JarvisLanguage.ENGLISH -> "That API key was rejected. Please check or replace it in Settings."
    }

    fun rateLimited(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "అభ్యర్థన పరిమితి పూర్తయింది. కొంచెం ఆగి మళ్ళీ ప్రయత్నించండి."
        JarvisLanguage.HINDI -> "अभी बहुत ज़्यादा अनुरोध हो गए हैं। कृपया एक पल रुककर फिर कोशिश करें।"
        JarvisLanguage.ENGLISH -> "Rate limit reached. Please wait a moment and try again."
    }

    fun noInternet(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "ఇంటర్నెట్ కనెక్షన్ లేదు. ఫోన్ నియంత్రణలు మాత్రం పని చేస్తాయి."
        JarvisLanguage.HINDI -> "इंटरनेट कनेक्शन नहीं है। फोन कंट्रोल अभी भी काम करेंगे।"
        JarvisLanguage.ENGLISH -> "No internet connection right now. Local phone controls still work."
    }

    fun micDenied(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "మైక్రోఫోన్ అనుమతి నిరాకరించబడింది. మీరు టైప్ చేసి మాట్లాడవచ్చు."
        JarvisLanguage.HINDI -> "माइक्रोफ़ोन की अनुमति नहीं मिली। आप टाइप करके भी पूछ सकते हैं।"
        JarvisLanguage.ENGLISH -> "Microphone permission is denied. You can still type commands using the keyboard button."
    }

    fun notUnderstood(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "నాకు సరిగ్గా అర్థం కాలేదు. మళ్ళీ చెప్పండి."
        JarvisLanguage.HINDI -> "मैं ठीक से सुन नहीं पाया। कृपया फिर से बोलिए।"
        JarvisLanguage.ENGLISH -> "I didn't catch that. Please try again."
    }

    fun languageSwitched(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "సరే, ఇక నుండి తెలుగులో మాట్లాడుతాను."
        JarvisLanguage.HINDI -> "ठीक है, अब मैं हिंदी में बोलूँगा।"
        JarvisLanguage.ENGLISH -> "Okay, switching to English."
    }

    fun networkTimeout(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "సమాధానం రావడానికి చాలా సమయం పట్టింది. మళ్ళీ ప్రయత్నించండి."
        JarvisLanguage.HINDI -> "जवाब आने में बहुत समय लग गया। कृपया फिर कोशिश करें।"
        JarvisLanguage.ENGLISH -> "The request timed out. Please try again."
    }

    fun cannotToggleSetting(lang: JarvisLanguage, setting: String): String = when (lang) {
        JarvisLanguage.TELUGU -> "$setting నేరుగా మార్చలేను. సెట్టింగ్స్ పేజీ తెరుస్తున్నాను."
        JarvisLanguage.HINDI -> "मैं $setting सीधे नहीं बदल सकता। सेटिंग्स पेज खोल रहा हूँ।"
        JarvisLanguage.ENGLISH -> "Android does not allow me to toggle $setting directly. Opening settings."
    }

    fun askCityForWeather(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "మీ నగరం పేరు ఏమిటి? ఒక్కసారి చెబితే గుర్తుంచుకుంటాను."
        JarvisLanguage.HINDI -> "आपका शहर कौन सा है? एक बार बता दीजिए, मैं याद रखूँगा।"
        JarvisLanguage.ENGLISH -> "Which city should I check weather for? Tell me once and I will remember it."
    }

    fun multipleAppsMatch(lang: JarvisLanguage, names: String): String = when (lang) {
        JarvisLanguage.TELUGU -> "కొన్ని యాప్‌లు దొరికాయి: $names. ఏది తెరవాలి?"
        JarvisLanguage.HINDI -> "कई ऐप मिले: $names। कौन सा खोलूँ?"
        JarvisLanguage.ENGLISH -> "I found multiple apps: $names. Which one should I open?"
    }

    fun appNotFound(lang: JarvisLanguage, name: String): String = when (lang) {
        JarvisLanguage.TELUGU -> "$name యాప్ మీ ఫోన్‌లో కనిపించలేదు."
        JarvisLanguage.HINDI -> "$name ऐप आपके फोन में नहीं मिला।"
        JarvisLanguage.ENGLISH -> "I couldn't find $name installed on this device."
    }

    fun writeSettingsNeeded(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "బ్రైట్‌నెస్ మార్చడానికి సిస్టమ్ సెట్టింగ్స్ మార్చే అనుమతి కావాలి. సెట్టింగ్స్ తెరుస్తున్నాను."
        JarvisLanguage.HINDI -> "ब्राइटनेस बदलने के लिए सिस्टम सेटिंग्स की अनुमति चाहिए। सेटिंग्स खोल रहा हूँ।"
        JarvisLanguage.ENGLISH -> "I need permission to modify system settings to change brightness. Opening settings."
    }

    fun contactsNeeded(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "కాంటాక్ట్ నంబర్ వెతకడానికి కాంటాక్ట్స్ అనుమతి కావాలి."
        JarvisLanguage.HINDI -> "कॉन्टेक्ट खोजने के लिए कॉन्टैक्ट्स की अनुमति चाहिए।"
        JarvisLanguage.ENGLISH -> "I need Contacts permission to look up that number. You can grant it in Settings."
    }

    fun noteSaved(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "నోట్ సేవ్ చేసాను."
        JarvisLanguage.HINDI -> "नोट सेव कर दिया है।"
        JarvisLanguage.ENGLISH -> "Voice note saved."
    }

    fun idlePrompt(lang: JarvisLanguage): String = when (lang) {
        JarvisLanguage.TELUGU -> "జార్విస్ అని పిలవండి లేదా ఆర్బ్‌ను ట్యాప్ చేయండి"
        JarvisLanguage.HINDI -> "जार्विस बोलिए या ऑर्ब पर टैप करें"
        JarvisLanguage.ENGLISH -> "Say Jarvis or tap the orb"
    }
}
