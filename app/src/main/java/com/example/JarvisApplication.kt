package com.example

import android.app.Application
import com.example.actions.PhoneController
import com.example.ai.GeminiClient
import com.example.data.ApiKeyStore
import com.example.data.JarvisPreferences
import com.example.data.db.JarvisDatabase
import com.example.data.db.JarvisRepository

/**
 * Manual dependency container for fast cold start (no Hilt/reflection overhead).
 * Heavy subsystems (TTS, SpeechRecognizer, OkHttp calls) initialize lazily off the main thread.
 */
class JarvisApplication : Application() {
    val preferences by lazy { JarvisPreferences(this) }
    val apiKeyStore by lazy { ApiKeyStore(this) }
    val database by lazy { JarvisDatabase.getInstance(this) }
    val repository by lazy { JarvisRepository(database.chatDao(), database.voiceNoteDao()) }
    val geminiClient by lazy { GeminiClient() }
    val phoneController by lazy { PhoneController(this) }
}
