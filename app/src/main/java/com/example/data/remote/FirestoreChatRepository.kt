package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.domain.AssistantMode
import com.example.ui.theme.ThemePreference
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

private const val MAX_TITLE_LENGTH = 120
private const val MAX_CONTENT_LENGTH = 60_000
private const val MAX_DISPLAY_NAME_LENGTH = 100

class FirestoreChatRepository(private val db: FirebaseFirestore) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id),
        ),
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun userDocRef(uid: String) = db.collection("users").document(uid)

    private fun sessionsCol(uid: String) = userDocRef(uid).collection("sessions")

    private fun messagesCol(uid: String, sessionId: String) =
        sessionsCol(uid).document(sessionId).collection("messages")

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val path = "users/$userId"
        emitAll(
            userDocRef(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                },
        )
    }

    suspend fun ensureUserProfile(
        displayName: String?,
        themePreference: ThemePreference,
        defaultMode: AssistantMode,
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val ref = userDocRef(uid)
            path = ref.path
            val snapshot = ref.get().await()
            if (!snapshot.exists()) {
                val safeName = displayName?.trim()?.take(MAX_DISPLAY_NAME_LENGTH)?.ifBlank { null }
                val payload = buildMap<String, Any> {
                    put("userId", uid)
                    if (safeName != null) put("displayName", safeName)
                    put("themePreference", themePreference.name)
                    put("defaultMode", defaultMode.name)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                ref.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateUserPreferences(
        themePreference: ThemePreference? = null,
        defaultMode: AssistantMode? = null,
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val ref = userDocRef(uid)
            path = ref.path
            val snapshot = ref.get().await()
            if (!snapshot.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "themePreference" to (themePreference ?: ThemePreference.DARK).name,
                    "defaultMode" to (defaultMode ?: AssistantMode.UNIVERSAL).name,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                ref.set(payload).await()
            } else {
                val updates = buildMap<String, Any> {
                    if (themePreference != null) put("themePreference", themePreference.name)
                    if (defaultMode != null) put("defaultMode", defaultMode.name)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                ref.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeSessions(userId: String): Flow<List<CloudChatSession>> = flow {
        val path = "users/$userId/sessions"
        emitAll(
            sessionsCol(userId)
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudChatSession::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    fun observeMessages(userId: String, sessionId: String): Flow<List<CloudChatMessage>> = flow {
        val path = "users/$userId/sessions/$sessionId/messages"
        emitAll(
            messagesCol(userId, sessionId)
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    suspend fun getMessagesOnce(userId: String, sessionId: String): Result<List<CloudChatMessage>> {
        val path = "users/$userId/sessions/$sessionId/messages"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            val snapshot = messagesCol(uid, sessionId)
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .get()
                .await()
            val list = snapshot.toObjects(
                CloudChatMessage::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
            )
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun createSession(title: String, mode: AssistantMode): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sessions"
        return try {
            val uid = requireUserId()
            val safeTitle = title.trim().ifBlank { "Новый диалог" }.take(MAX_TITLE_LENGTH)
            val docRef = sessionsCol(uid).document()
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "modeKey" to mode.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSessionMode(sessionId: String, mode: AssistantMode): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sessions/$sessionId"
        return try {
            val uid = requireUserId()
            require(sessionId.isNotBlank()) { "Session ID must not be blank." }
            val docRef = sessionsCol(uid).document(sessionId)
            path = docRef.path
            docRef.update(
                mapOf(
                    "modeKey" to mode.name,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addMessage(
        sessionId: String,
        role: String,
        content: String,
        hasImage: Boolean,
    ): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sessions/$sessionId/messages"
        return try {
            val uid = requireUserId()
            require(sessionId.isNotBlank()) { "Session ID must not be blank." }
            require(role == "user" || role == "model") { "Invalid message role: $role" }
            val safeContent = content.trim().take(MAX_CONTENT_LENGTH)
            require(safeContent.isNotEmpty()) { "Message content must not be empty." }

            val msgRef = messagesCol(uid, sessionId).document()
            val sessionRef = sessionsCol(uid).document(sessionId)
            path = msgRef.path

            val batch = db.batch()
            batch.set(
                msgRef,
                mapOf(
                    "userId" to uid,
                    "role" to role,
                    "content" to safeContent,
                    "hasImage" to hasImage,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            )
            batch.update(
                sessionRef,
                mapOf("updatedAt" to FieldValue.serverTimestamp()),
            )
            batch.commit().await()
            Result.success(msgRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(sessionId: String, messageId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sessions/$sessionId/messages/$messageId"
        return try {
            val uid = requireUserId()
            val msgRef = messagesCol(uid, sessionId).document(messageId)
            path = msgRef.path
            msgRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSession(sessionId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sessions/$sessionId"
        return try {
            val uid = requireUserId()
            val msgSnapshot = messagesCol(uid, sessionId).get().await()
            val chunks = msgSnapshot.documents.chunked(400)
            for (chunk in chunks) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            val sessionRef = sessionsCol(uid).document(sessionId)
            path = sessionRef.path
            sessionRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun clearAllSessions(): Result<Unit> {
        val path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sessions"
        return try {
            val uid = requireUserId()
            val sessionSnapshot = sessionsCol(uid).get().await()
            for (sessionDoc in sessionSnapshot.documents) {
                deleteSession(sessionDoc.id).getOrThrow()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
