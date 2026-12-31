package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.local.ChatMessageEntity
import com.example.domain.AssistantMode
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val TAG = "UniversAiService"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class UniversAiService {
    private val primaryModels = mutableMapOf<AssistantMode, GenerativeModel>()
    private val fallbackModels = mutableMapOf<AssistantMode, GenerativeModel>()

    private fun getPrimaryModel(mode: AssistantMode): GenerativeModel =
        synchronized(primaryModels) {
            primaryModels.getOrPut(mode) {
                createModel(
                    modelName = PRIMARY_MODEL_NAME,
                    level = ThinkingLevel.LOW,
                    mode = mode,
                )
            }
        }

    private fun getFallbackModel(mode: AssistantMode): GenerativeModel =
        synchronized(fallbackModels) {
            fallbackModels.getOrPut(mode) {
                createModel(
                    modelName = FALLBACK_MODEL_NAME,
                    level = ThinkingLevel.MINIMAL,
                    mode = mode,
                )
            }
        }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        mode: AssistantMode,
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        systemInstruction = content {
            text(mode.systemPrompt)
        },
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
    )

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        mode: AssistantMode,
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(getPrimaryModel(mode)) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(getFallbackModel(mode)) }
    }

    suspend fun streamReply(
        mode: AssistantMode,
        historyMessages: List<ChatMessageEntity>,
        promptText: String,
        attachedBitmap: Bitmap?,
        onChunkAccumulated: (String) -> Unit,
    ): String {
        val history: List<Content> = historyMessages.mapNotNull { msg ->
            if (msg.content.isBlank()) return@mapNotNull null
            val roleName = if (msg.role == "user") "user" else "model"
            content(roleName) { text(msg.content) }
        }

        val outgoingContent: Content = content("user") {
            if (attachedBitmap != null) {
                image(attachedBitmap)
            }
            text(promptText)
        }

        return runWithFallback(mode) { model ->
            val chat = model.startChat(history = history)
            val accumulated = StringBuilder()
            chat.sendMessageStream(outgoingContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onChunkAccumulated(accumulated.toString())
                }
            }
            accumulated.toString()
        }
    }
}
