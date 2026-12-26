package com.example.data

import android.content.Context
import android.content.SharedPreferences

class JarvisPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(hasApiKey: Boolean): JarvisSettings {
        val voiceMap = mutableMapOf<String, String>()
        JarvisLanguage.entries.forEach { lang ->
            prefs.getString(keyVoice(lang), null)?.let { name ->
                if (name.isNotBlank()) voiceMap[lang.code] = name
            }
        }
        val tierName = prefs.getString(KEY_MODEL_TIER, GeminiModelTier.FAST.name)
        val tier = GeminiModelTier.entries.firstOrNull { it.name == tierName }
            ?: GeminiModelTier.FAST

        return JarvisSettings(
            language = JarvisLanguage.fromCode(prefs.getString(KEY_LANGUAGE, JarvisLanguage.ENGLISH.code)),
            roboticEffectEnabled = prefs.getBoolean(KEY_ROBOTIC_ENABLED, true),
            pitch = prefs.getFloat(KEY_PITCH, 0.75f).coerceIn(0.4f, 1.6f),
            speed = prefs.getFloat(KEY_SPEED, 1.05f).coerceIn(0.5f, 1.8f),
            effectStrength = prefs.getFloat(KEY_EFFECT_STRENGTH, 0.30f).coerceIn(0f, 1f),
            selectedVoiceNames = voiceMap,
            modelTier = tier,
            customModelId = prefs.getString(KEY_CUSTOM_MODEL_ID, null),
            backgroundModeEnabled = prefs.getBoolean(KEY_BACKGROUND_MODE, false),
            wakeWordEnabled = prefs.getBoolean(KEY_WAKE_WORD_ENABLED, true),
            weatherCity = prefs.getString(KEY_WEATHER_CITY, "") ?: "",
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_DONE, false),
            hasApiKey = hasApiKey
        )
    }

    fun setLanguage(language: JarvisLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
    }

    fun setRoboticEffectEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ROBOTIC_ENABLED, enabled).apply()
    }

    fun setPitch(pitch: Float) {
        prefs.edit().putFloat(KEY_PITCH, pitch.coerceIn(0.4f, 1.6f)).apply()
    }

    fun setSpeed(speed: Float) {
        prefs.edit().putFloat(KEY_SPEED, speed.coerceIn(0.5f, 1.8f)).apply()
    }

    fun setEffectStrength(strength: Float) {
        prefs.edit().putFloat(KEY_EFFECT_STRENGTH, strength.coerceIn(0f, 1f)).apply()
    }

    fun setVoiceForLanguage(language: JarvisLanguage, voiceName: String?) {
        prefs.edit().apply {
            if (voiceName.isNullOrBlank()) remove(keyVoice(language))
            else putString(keyVoice(language), voiceName)
        }.apply()
    }

    fun setModelTier(tier: GeminiModelTier) {
        prefs.edit()
            .putString(KEY_MODEL_TIER, tier.name)
            .putString(KEY_CUSTOM_MODEL_ID, tier.defaultModelId)
            .apply()
    }

    fun setCustomModelId(modelId: String?) {
        prefs.edit().putString(KEY_CUSTOM_MODEL_ID, modelId?.trim()).apply()
    }

    fun setBackgroundModeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BACKGROUND_MODE, enabled).apply()
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WAKE_WORD_ENABLED, enabled).apply()
    }

    fun setWeatherCity(city: String) {
        prefs.edit().putString(KEY_WEATHER_CITY, city.trim()).apply()
    }

    fun setOnboardingCompleted(done: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, done).apply()
    }

    private fun keyVoice(lang: JarvisLanguage) = "voice_${lang.code}"

    companion object {
        private const val PREFS_NAME = "jarvis_prefs"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_ROBOTIC_ENABLED = "robotic_enabled"
        private const val KEY_PITCH = "tts_pitch"
        private const val KEY_SPEED = "tts_speed"
        private const val KEY_EFFECT_STRENGTH = "effect_strength"
        private const val KEY_MODEL_TIER = "model_tier"
        private const val KEY_CUSTOM_MODEL_ID = "custom_model_id"
        private const val KEY_BACKGROUND_MODE = "background_mode"
        private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
        private const val KEY_WEATHER_CITY = "weather_city"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
    }
}
