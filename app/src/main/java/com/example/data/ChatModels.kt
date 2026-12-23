package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class ConversationType(val raw: String) {
    DIRECT("direct"),
    GROUP("group"),
    SAVED("saved");

    companion object {
        fun fromRaw(raw: String?): ConversationType =
            entries.firstOrNull { it.raw == raw } ?: DIRECT
    }
}

enum class PresenceStatus(val raw: String, val labelAr: String) {
    ONLINE("online", "متصل الآن"),
    AWAY("away", "مشغول"),
    OFFLINE("offline", "غير متصل");

    companion object {
        fun fromRaw(raw: String?): PresenceStatus =
            entries.firstOrNull { it.raw == raw } ?: ONLINE
    }
}

enum class ConversationFilter(val labelAr: String) {
    ALL("الكل"),
    UNREAD("غير مقروءة"),
    GROUPS("المجموعات")
}

@Keep
@IgnoreExtraProperties
data class PublicProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val handle: String = "",
    val bio: String = "",
    val photoUrl: String? = null,
    val avatarColorIndex: Long = 0L,
    val status: String = PresenceStatus.ONLINE.raw,
    val discoverable: Boolean = true,
    @ServerTimestamp val lastSeenAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val resolvedStatus: PresenceStatus
        get() = PresenceStatus.fromRaw(status)

    val safeColorIndex: Int
        get() = avatarColorIndex.toInt().coerceIn(0, 7)
}

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val type: String = ConversationType.DIRECT.raw,
    val title: String = "",
    val description: String = "",
    val directKey: String? = null,
    val createdBy: String = "",
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val memberColors: Map<String, Long> = emptyMap(),
    val memberPhotos: Map<String, String> = emptyMap(),
    val lastMessageText: String = "",
    val lastMessageSenderId: String = "",
    val lastMessageSenderName: String = "",
    @ServerTimestamp val lastMessageAt: Timestamp? = null,
    val unreadCounts: Map<String, Long> = emptyMap(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val conversationType: ConversationType
        get() = ConversationType.fromRaw(type)

    fun displayTitleFor(currentUserId: String): String {
        return when (conversationType) {
            ConversationType.SAVED -> title.ifBlank { "رسائلي المحفوظة" }
            ConversationType.GROUP -> title.ifBlank { "مجموعة" }
            ConversationType.DIRECT -> {
                val otherUid = memberUids.firstOrNull { it != currentUserId }
                if (otherUid != null) {
                    memberNames[otherUid]?.takeIf { it.isNotBlank() } ?: "مستخدم وصال"
                } else {
                    title.ifBlank { "محادثة" }
                }
            }
        }
    }

    fun otherMemberUid(currentUserId: String): String? =
        memberUids.firstOrNull { it != currentUserId }

    fun avatarColorIndexFor(currentUserId: String): Int {
        return when (conversationType) {
            ConversationType.SAVED -> 0
            ConversationType.GROUP -> (title.hashCode() and 0x7FFFFFFF) % 8
            ConversationType.DIRECT -> {
                val otherUid = otherMemberUid(currentUserId)
                ((memberColors[otherUid] as? Number)?.toInt() ?: 0).coerceIn(0, 7)
            }
        }
    }

    fun avatarPhotoFor(currentUserId: String): String? {
        return if (conversationType == ConversationType.DIRECT) {
            val otherUid = otherMemberUid(currentUserId)
            otherUid?.let { memberPhotos[it] }?.takeIf { it.isNotBlank() }
        } else {
            null
        }
    }

    fun unreadCountFor(userId: String): Int {
        val raw = unreadCounts[userId] ?: return 0
        return raw.toInt().coerceAtLeast(0)
    }
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val text: String = "",
    val messageType: String = "text",
    val replyToMessageId: String? = null,
    val replyToText: String? = null,
    val replyToSenderName: String? = null,
    val memberUids: List<String> = emptyList(),
    val edited: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
