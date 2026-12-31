package com.example.data

import com.example.core.ImageUtils
import com.example.data.local.ChatDao
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.domain.AssistantMode
import kotlinx.coroutines.flow.Flow

class ChatRepository(private val chatDao: ChatDao) {
    val sessions: Flow<List<ChatSessionEntity>> = chatDao.observeSessions()

    fun observeMessages(sessionId: Long): Flow<List<ChatMessageEntity>> =
        chatDao.observeMessages(sessionId)

    suspend fun getMessagesOnce(sessionId: Long): List<ChatMessageEntity> =
        chatDao.getMessagesOnce(sessionId)

    suspend fun createSession(title: String, mode: AssistantMode): Long {
        val now = System.currentTimeMillis()
        return chatDao.insertSession(
            ChatSessionEntity(
                title = title,
                modeKey = mode.name,
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    suspend fun updateSessionMode(sessionId: Long, mode: AssistantMode) {
        chatDao.updateSessionMode(sessionId, mode.name, System.currentTimeMillis())
    }

    suspend fun addMessage(
        sessionId: Long,
        role: String,
        content: String,
        imagePath: String? = null,
    ): Long {
        val now = System.currentTimeMillis()
        val id = chatDao.insertMessage(
            ChatMessageEntity(
                sessionId = sessionId,
                role = role,
                content = content,
                imagePath = imagePath,
                timestamp = now,
            ),
        )
        chatDao.touchSession(sessionId, now)
        return id
    }

    suspend fun renameSession(sessionId: Long, title: String) {
        chatDao.updateSessionTitle(sessionId, title, System.currentTimeMillis())
    }

    suspend fun deleteMessage(messageId: Long) {
        chatDao.deleteMessageById(messageId)
    }

    suspend fun deleteSession(sessionId: Long) {
        val images = chatDao.getSessionImagePaths(sessionId)
        chatDao.deleteSessionById(sessionId)
        images.forEach { ImageUtils.deleteLocalImage(it) }
    }

    suspend fun clearAllSessions() {
        val images = chatDao.getAllImagePaths()
        chatDao.clearAllSessions()
        images.forEach { ImageUtils.deleteLocalImage(it) }
    }
}
