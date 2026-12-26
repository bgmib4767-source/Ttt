package com.example.data.db

import kotlinx.coroutines.flow.Flow

class JarvisRepository(
    private val chatDao: ChatDao,
    private val voiceNoteDao: VoiceNoteDao
) {
    fun observeMessages(query: String): Flow<List<ChatMessageEntity>> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) chatDao.observeAll() else chatDao.search(trimmed)
    }

    suspend fun addMessage(role: String, text: String, languageCode: String, source: String) {
        if (text.isBlank()) return
        chatDao.insert(
            ChatMessageEntity(
                role = role,
                text = text.trim(),
                languageCode = languageCode,
                source = source
            )
        )
    }

    suspend fun deleteMessage(id: Long) = chatDao.deleteById(id)

    suspend fun deleteAllMessages() = chatDao.deleteAll()

    val voiceNotes: Flow<List<VoiceNoteEntity>> = voiceNoteDao.observeAll()

    suspend fun addNote(title: String, content: String, languageCode: String) {
        if (content.isBlank()) return
        voiceNoteDao.insert(
            VoiceNoteEntity(
                title = title.ifBlank { content.take(36) },
                content = content.trim(),
                languageCode = languageCode
            )
        )
    }

    suspend fun deleteNote(id: Long) = voiceNoteDao.deleteById(id)
}
