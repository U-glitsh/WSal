package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("يجب تسجيل الدخول بحساب Google أولاً.")

    private fun sanitizeHandle(raw: String, fallbackUid: String): String {
        val cleaned = raw.lowercase()
            .replace(Regex("[^a-z0-9._-]"), "")
            .trim('.', '_', '-')
        return if (cleaned.length >= 2) {
            cleaned.take(32)
        } else {
            "wisal_${fallbackUid.take(6).lowercase()}"
        }
    }

    private fun deterministicColorIndex(uid: String): Int =
        (uid.hashCode() and 0x7FFFFFFF) % 8

    suspend fun ensureUserProfiles(user: FirebaseUser): Result<PublicProfile> {
        val uid = user.uid
        val privateRef = db.collection("users").document(uid)
        val publicRef = db.collection("public_profiles").document(uid)
        return try {
            val currentUid = requireUserId()
            check(currentUid == uid) { "تغيّر المستخدم المسجل." }

            val email = (user.email ?: "user@wisal.app").take(120)
            val defaultName = user.displayName?.takeIf { it.isNotBlank() }?.take(60)
                ?: email.substringBefore("@").ifBlank { "مستخدم وصال" }.take(60)
            val photoUrl = user.photoUrl?.toString()?.take(500)?.takeIf { it.isNotBlank() }
            val handle = sanitizeHandle(
                email.substringBefore("@") + "_" + uid.take(4),
                uid
            )
            val colorIndex = deterministicColorIndex(uid)

            val existingPrivate = privateRef.get().await()
            if (!existingPrivate.exists()) {
                val privatePayload = mutableMapOf<String, Any?>(
                    "uid" to uid,
                    "displayName" to defaultName,
                    "email" to email,
                    "photoUrl" to photoUrl,
                    "bio" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                privateRef.set(privatePayload).await()
            } else {
                val updates = mutableMapOf<String, Any?>(
                    "email" to email,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (photoUrl != null) updates["photoUrl"] = photoUrl
                privateRef.update(updates.filterValues { it != null }).await()
            }

            val existingPublic = publicRef.get().await()
            if (!existingPublic.exists()) {
                val publicPayload = mutableMapOf<String, Any?>(
                    "uid" to uid,
                    "displayName" to defaultName,
                    "handle" to handle,
                    "bio" to "متاح للدردشة عبر وصال",
                    "photoUrl" to photoUrl,
                    "avatarColorIndex" to colorIndex,
                    "status" to PresenceStatus.ONLINE.raw,
                    "discoverable" to true,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                publicRef.set(publicPayload).await()
            } else {
                val updates = mutableMapOf<String, Any?>(
                    "status" to PresenceStatus.ONLINE.raw,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (photoUrl != null) updates["photoUrl"] = photoUrl
                publicRef.update(updates.filterValues { it != null }).await()
            }

            val profileSnap = publicRef.get().await()
            val profile = profileSnap.toObject(
                PublicProfile::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: PublicProfile(
                id = uid,
                uid = uid,
                displayName = defaultName,
                handle = handle,
                avatarColorIndex = colorIndex.toLong(),
                photoUrl = photoUrl
            )
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "public_profiles/$uid")
            Result.failure(e)
        }
    }

    fun observePublicProfile(userId: String): Flow<PublicProfile?> = flow {
        if (userId.isBlank()) {
            emit(null)
            return@flow
        }
        val path = "public_profiles/$userId"
        emitAll(
            db.collection("public_profiles").document(userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        PublicProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == userId && firestoreError != null) {
                        handleFirestoreError(firestoreError, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeDiscoverableProfiles(currentUserId: String): Flow<List<PublicProfile>> = flow {
        if (currentUserId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "public_profiles"
        emitAll(
            db.collection(path)
                .whereEqualTo("discoverable", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        PublicProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                        .filter { it.uid.isNotBlank() && it.uid != currentUserId }
                        .sortedBy { it.displayName.lowercase() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == currentUserId && firestoreError != null) {
                        handleFirestoreError(firestoreError, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun findPublicProfileByIdOrHandle(query: String): Result<PublicProfile?> {
        val cleaned = query.trim()
        if (cleaned.isBlank()) return Result.success(null)
        return try {
            requireUserId()
            // Try direct UID get first when it looks like a valid ID
            if (cleaned.matches(Regex("^[a-zA-Z0-9_\\-]+$")) && cleaned.length <= 128) {
                val directDoc = db.collection("public_profiles").document(cleaned).get().await()
                if (directDoc.exists()) {
                    return Result.success(
                        directDoc.toObject(
                            PublicProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    )
                }
            }
            val handleLower = cleaned.lowercase().removePrefix("@")
            val querySnap = db.collection("public_profiles")
                .whereEqualTo("discoverable", true)
                .get()
                .await()
            val match = querySnap.toObjects(
                PublicProfile::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).firstOrNull {
                it.handle.equals(handleLower, ignoreCase = true) ||
                    it.uid == cleaned
            }
            Result.success(match)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "public_profiles/$cleaned")
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        displayName: String,
        handle: String,
        bio: String,
        status: PresenceStatus,
        discoverable: Boolean
    ): Result<Unit> {
        val trimmedName = displayName.trim()
        val trimmedBio = bio.trim().take(200)
        if (trimmedName.isEmpty() || trimmedName.length > 60) {
            return Result.failure(IllegalArgumentException("الاسم يجب أن يكون بين 1 و60 حرفاً."))
        }
        return try {
            val uid = requireUserId()
            val cleanHandle = sanitizeHandle(handle, uid)
            if (cleanHandle.length !in 2..40) {
                return Result.failure(IllegalArgumentException("المعرّف يجب أن يكون حرفين على الأقل."))
            }
            val batch = db.batch()
            val publicRef = db.collection("public_profiles").document(uid)
            val privateRef = db.collection("users").document(uid)

            batch.update(
                publicRef,
                mapOf(
                    "displayName" to trimmedName,
                    "handle" to cleanHandle,
                    "bio" to trimmedBio,
                    "status" to status.raw,
                    "discoverable" to discoverable,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                privateRef,
                mapOf(
                    "displayName" to trimmedName,
                    "bio" to trimmedBio,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "public_profiles/${auth.currentUser?.uid}")
            Result.failure(e)
        }
    }

    fun observeConversations(userId: String): Flow<List<Conversation>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "conversations"
        emitAll(
            db.collection(path)
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Conversation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == userId && firestoreError != null) {
                        handleFirestoreError(firestoreError, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeMessages(conversationId: String, currentUserId: String): Flow<List<ChatMessage>> = flow {
        if (conversationId.isBlank() || currentUserId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "conversations/$conversationId/messages"
        emitAll(
            db.collection("conversations")
                .document(conversationId)
                .collection("messages")
                .whereArrayContains("memberUids", currentUserId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == currentUserId && firestoreError != null) {
                        handleFirestoreError(firestoreError, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun openOrCreateSavedConversation(myProfile: PublicProfile): Result<String> {
        return try {
            val uid = requireUserId()
            val conversationId = "saved_$uid"
            val docRef = db.collection("conversations").document(conversationId)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val memberPhotos = myProfile.photoUrl?.takeIf { it.isNotBlank() }
                    ?.let { mapOf(uid to it) }
                val payload = mutableMapOf<String, Any?>(
                    "type" to ConversationType.SAVED.raw,
                    "title" to "رسائلي المحفوظة",
                    "description" to "مساحتك الخاصة للملاحظات والرسائل المهمة",
                    "createdBy" to uid,
                    "memberUids" to listOf(uid),
                    "memberNames" to mapOf(uid to myProfile.displayName.ifBlank { "أنا" }.take(60)),
                    "memberColors" to mapOf(uid to myProfile.safeColorIndex),
                    "memberPhotos" to memberPhotos,
                    "lastMessageText" to "اكتب ملاحظة أو احتفظ بروابطك هنا",
                    "lastMessageSenderId" to uid,
                    "lastMessageSenderName" to myProfile.displayName.ifBlank { "أنا" }.take(60),
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "unreadCounts" to mapOf(uid to 0),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            Result.success(conversationId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "conversations/saved")
            Result.failure(e)
        }
    }

    suspend fun openOrCreateDirectConversation(
        myProfile: PublicProfile,
        otherProfile: PublicProfile
    ): Result<String> {
        return try {
            val uid = requireUserId()
            if (otherProfile.uid.isBlank() || otherProfile.uid == uid) {
                return openOrCreateSavedConversation(myProfile)
            }
            val sortedUids = listOf(uid, otherProfile.uid).sorted()
            val directKey = "${sortedUids[0]}_${sortedUids[1]}"
            val conversationId = "dm_$directKey"
            val docRef = db.collection("conversations").document(conversationId)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val memberPhotosMap = mutableMapOf<String, String>()
                myProfile.photoUrl?.takeIf { it.isNotBlank() }?.let { memberPhotosMap[uid] = it }
                otherProfile.photoUrl?.takeIf { it.isNotBlank() }?.let { memberPhotosMap[otherProfile.uid] = it }

                val payload = mutableMapOf<String, Any?>(
                    "type" to ConversationType.DIRECT.raw,
                    "title" to "",
                    "directKey" to directKey,
                    "createdBy" to uid,
                    "memberUids" to sortedUids,
                    "memberNames" to mapOf(
                        uid to myProfile.displayName.ifBlank { "مستخدم وصال" }.take(60),
                        otherProfile.uid to otherProfile.displayName.ifBlank { "مستخدم وصال" }.take(60)
                    ),
                    "memberColors" to mapOf(
                        uid to myProfile.safeColorIndex,
                        otherProfile.uid to otherProfile.safeColorIndex
                    ),
                    "memberPhotos" to memberPhotosMap.takeIf { it.isNotEmpty() },
                    "lastMessageText" to "",
                    "lastMessageSenderId" to "",
                    "lastMessageSenderName" to "",
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "unreadCounts" to mapOf(
                        uid to 0,
                        otherProfile.uid to 0
                    ),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            Result.success(conversationId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "conversations/dm")
            Result.failure(e)
        }
    }

    suspend fun createGroupConversation(
        title: String,
        description: String,
        myProfile: PublicProfile,
        selectedMembers: List<PublicProfile>
    ): Result<String> {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty() || trimmedTitle.length > 80) {
            return Result.failure(IllegalArgumentException("اسم المجموعة يجب أن يكون بين 1 و80 حرفاً."))
        }
        return try {
            val uid = requireUserId()
            val allMembers = (listOf(myProfile) + selectedMembers)
                .distinctBy { it.uid }
                .take(20)
            val memberUids = allMembers.map { it.uid }
            val memberNames = allMembers.associate {
                it.uid to it.displayName.ifBlank { "مستخدم وصال" }.take(60)
            }
            val memberColors = allMembers.associate {
                it.uid to it.safeColorIndex
            }
            val memberPhotos = allMembers.mapNotNull { member ->
                member.photoUrl?.takeIf { it.isNotBlank() }?.let { member.uid to it }
            }.toMap()
            val unreadCounts = memberUids.associateWith { 0 }

            val docRef = db.collection("conversations").document()
            val payload = mutableMapOf<String, Any?>(
                "type" to ConversationType.GROUP.raw,
                "title" to trimmedTitle,
                "description" to description.trim().take(200),
                "createdBy" to uid,
                "memberUids" to memberUids,
                "memberNames" to memberNames,
                "memberColors" to memberColors,
                "memberPhotos" to memberPhotos.takeIf { it.isNotEmpty() },
                "lastMessageText" to "تم إنشاء مجموعة $trimmedTitle".take(500),
                "lastMessageSenderId" to uid,
                "lastMessageSenderName" to myProfile.displayName.ifBlank { "مستخدم وصال" }.take(60),
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "unreadCounts" to unreadCounts,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "conversations")
            Result.failure(e)
        }
    }

    suspend fun sendMessage(
        conversation: Conversation,
        senderProfile: PublicProfile,
        text: String,
        replyTo: ChatMessage? = null
    ): Result<Unit> {
        val trimmedText = text.trim()
        if (trimmedText.isEmpty()) {
            return Result.failure(IllegalArgumentException("الرسالة لا يمكن أن تكون فارغة."))
        }
        if (trimmedText.length > 2000) {
            return Result.failure(IllegalArgumentException("الحد الأقصى لطول الرسالة 2000 حرف."))
        }
        val conversationId = conversation.id
        return try {
            val uid = requireUserId()
            val senderName = senderProfile.displayName.ifBlank { "مستخدم وصال" }.take(60)
            val convRef = db.collection("conversations").document(conversationId)
            val msgRef = convRef.collection("messages").document()

            val msgPayload = mutableMapOf<String, Any?>(
                "conversationId" to conversationId,
                "senderId" to uid,
                "senderName" to senderName,
                "text" to trimmedText,
                "messageType" to "text",
                "replyToMessageId" to replyTo?.id?.takeIf { it.isNotBlank() }?.take(128),
                "replyToText" to replyTo?.text?.take(160)?.takeIf { it.isNotBlank() },
                "replyToSenderName" to replyTo?.senderName?.take(60)?.takeIf { it.isNotBlank() },
                "memberUids" to conversation.memberUids,
                "edited" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            val updatedUnreads = conversation.memberUids.associateWith { memberUid ->
                if (memberUid == uid) 0
                else (conversation.unreadCountFor(memberUid) + 1).coerceAtMost(999)
            }

            val batch = db.batch()
            batch.set(msgRef, msgPayload)
            batch.update(
                convRef,
                mapOf(
                    "lastMessageText" to trimmedText.take(500),
                    "lastMessageSenderId" to uid,
                    "lastMessageSenderName" to senderName,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "unreadCounts" to updatedUnreads,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "conversations/$conversationId/messages")
            Result.failure(e)
        }
    }

    suspend fun markConversationRead(conversation: Conversation): Result<Unit> {
        val conversationId = conversation.id
        return try {
            val uid = requireUserId()
            if (conversation.unreadCountFor(uid) == 0) return Result.success(Unit)
            val updatedUnreads = conversation.memberUids.associateWith { memberUid ->
                if (memberUid == uid) 0 else conversation.unreadCountFor(memberUid)
            }
            db.collection("conversations").document(conversationId)
                .update(
                    mapOf(
                        "unreadCounts" to updatedUnreads,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "conversations/$conversationId")
            Result.failure(e)
        }
    }

    suspend fun editMessage(
        conversationId: String,
        messageId: String,
        newText: String
    ): Result<Unit> {
        val trimmed = newText.trim()
        if (trimmed.isEmpty() || trimmed.length > 2000) {
            return Result.failure(IllegalArgumentException("نص الرسالة يجب أن يكون بين 1 و2000 حرف."))
        }
        return try {
            requireUserId()
            db.collection("conversations")
                .document(conversationId)
                .collection("messages")
                .document(messageId)
                .update(
                    mapOf(
                        "text" to trimmed,
                        "edited" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                OperationType.UPDATE,
                "conversations/$conversationId/messages/$messageId"
            )
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(conversationId: String, messageId: String): Result<Unit> {
        return try {
            requireUserId()
            db.collection("conversations")
                .document(conversationId)
                .collection("messages")
                .document(messageId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                OperationType.DELETE,
                "conversations/$conversationId/messages/$messageId"
            )
            Result.failure(e)
        }
    }

    suspend fun deleteConversation(conversationId: String): Result<Unit> {
        return try {
            requireUserId()
            db.collection("conversations").document(conversationId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "conversations/$conversationId")
            Result.failure(e)
        }
    }
}
