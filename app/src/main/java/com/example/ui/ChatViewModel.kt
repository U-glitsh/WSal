package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ChatMessage
import com.example.data.ChatRepository
import com.example.data.Conversation
import com.example.data.ConversationFilter
import com.example.data.ConversationType
import com.example.data.PresenceStatus
import com.example.data.PublicProfile
import com.example.data.UiState
import com.example.data.friendlyErrorMessage
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class MainTab {
    CHATS,
    CONTACTS,
    PROFILE
}

data class ComposerState(
    val draft: String = "",
    val replyTo: ChatMessage? = null,
    val editingMessage: ChatMessage? = null,
    val isSending: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val repository: ChatRepository,
    val currentUserId: String,
    currentUser: FirebaseUser
) : ViewModel() {

    private val _selectedTab = MutableStateFlow(MainTab.CHATS)
    val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()

    private val _chatSearchQuery = MutableStateFlow("")
    val chatSearchQuery: StateFlow<String> = _chatSearchQuery.asStateFlow()

    private val _contactsSearchQuery = MutableStateFlow("")
    val contactsSearchQuery: StateFlow<String> = _contactsSearchQuery.asStateFlow()

    private val _selectedFilter = MutableStateFlow(ConversationFilter.ALL)
    val selectedFilter: StateFlow<ConversationFilter> = _selectedFilter.asStateFlow()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _composerState = MutableStateFlow(ComposerState())
    val composerState: StateFlow<ComposerState> = _composerState.asStateFlow()

    private val _isSavingProfile = MutableStateFlow(false)
    val isSavingProfile: StateFlow<Boolean> = _isSavingProfile.asStateFlow()

    private val _showNewChatSheet = MutableStateFlow(false)
    val showNewChatSheet: StateFlow<Boolean> = _showNewChatSheet.asStateFlow()

    private val _showCreateGroupDialog = MutableStateFlow(false)
    val showCreateGroupDialog: StateFlow<Boolean> = _showCreateGroupDialog.asStateFlow()

    private val _fallbackProfile = MutableStateFlow(
        PublicProfile(
            id = currentUserId,
            uid = currentUserId,
            displayName = currentUser.displayName?.takeIf { it.isNotBlank() } ?: "مستخدم وصال",
            handle = "wisal_${currentUserId.take(6).lowercase()}",
            photoUrl = currentUser.photoUrl?.toString(),
            avatarColorIndex = ((currentUserId.hashCode() and 0x7FFFFFFF) % 8).toLong()
        )
    )

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            repository.ensureUserProfiles(currentUser)
                .onSuccess { profile -> _fallbackProfile.value = profile }
                .onFailure { error ->
                    Log.w(TAG, "Profile bootstrap failed", error)
                    _snackbarEvents.tryEmit(friendlyErrorMessage(error))
                }
        }
    }

    val myProfile: StateFlow<PublicProfile> = repository.observePublicProfile(currentUserId)
        .map { it ?: _fallbackProfile.value }
        .catch { error ->
            val firestoreError = unwrapFirestoreError(error)
            if (firestoreError == null && error is CancellationException) throw error
            emit(_fallbackProfile.value)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = _fallbackProfile.value
        )

    val allConversationsState: StateFlow<UiState<List<Conversation>>> =
        repository.observeConversations(currentUserId)
            .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = unwrapFirestoreError(error)
                if (firestoreError == null && error is CancellationException) throw error
                emit(UiState.Error(friendlyErrorMessage(firestoreError ?: error)))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val filteredConversationsState: StateFlow<UiState<List<Conversation>>> = combine(
        allConversationsState,
        _chatSearchQuery,
        _selectedFilter
    ) { state, query, filter ->
        when (state) {
            is UiState.Loading -> UiState.Loading
            is UiState.Error -> state
            is UiState.Success -> {
                val trimmed = query.trim().lowercase()
                val filtered = state.data.filter { conv ->
                    val matchesFilter = when (filter) {
                        ConversationFilter.ALL -> true
                        ConversationFilter.UNREAD -> conv.unreadCountFor(currentUserId) > 0
                        ConversationFilter.GROUPS -> conv.conversationType == ConversationType.GROUP
                    }
                    val matchesQuery = trimmed.isEmpty() ||
                        conv.displayTitleFor(currentUserId).lowercase().contains(trimmed) ||
                        conv.lastMessageText.lowercase().contains(trimmed)
                    matchesFilter && matchesQuery
                }
                UiState.Success(filtered)
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = UiState.Loading
    )

    val totalUnreadCount: StateFlow<Int> = allConversationsState
        .map { state ->
            if (state is UiState.Success) {
                state.data.sumOf { it.unreadCountFor(currentUserId) }
            } else 0
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = 0
        )

    val directoryState: StateFlow<UiState<List<PublicProfile>>> =
        repository.observeDiscoverableProfiles(currentUserId)
            .map<List<PublicProfile>, UiState<List<PublicProfile>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = unwrapFirestoreError(error)
                if (firestoreError == null && error is CancellationException) throw error
                emit(UiState.Error(friendlyErrorMessage(firestoreError ?: error)))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val filteredContactsState: StateFlow<UiState<List<PublicProfile>>> = combine(
        directoryState,
        _contactsSearchQuery
    ) { state, query ->
        when (state) {
            is UiState.Loading -> UiState.Loading
            is UiState.Error -> state
            is UiState.Success -> {
                val trimmed = query.trim().lowercase().removePrefix("@")
                if (trimmed.isEmpty()) state
                else UiState.Success(
                    state.data.filter {
                        it.displayName.lowercase().contains(trimmed) ||
                            it.handle.lowercase().contains(trimmed) ||
                            it.uid.equals(trimmed, ignoreCase = true)
                    }
                )
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = UiState.Loading
    )

    val activeConversation: StateFlow<Conversation?> = combine(
        allConversationsState,
        _activeConversationId
    ) { state, activeId ->
        if (activeId == null || state !is UiState.Success) null
        else state.data.firstOrNull { it.id == activeId }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = null
    )

    val activeMessagesState: StateFlow<UiState<List<ChatMessage>>> = _activeConversationId
        .flatMapLatest { convId ->
            if (convId == null) flowOf(UiState.Success(emptyList()))
            else repository.observeMessages(convId, currentUserId)
                .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                .catch { error ->
                    val firestoreError = unwrapFirestoreError(error)
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(UiState.Error(friendlyErrorMessage(firestoreError ?: error)))
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    fun selectTab(tab: MainTab) {
        _selectedTab.value = tab
    }

    fun updateChatSearch(query: String) {
        _chatSearchQuery.value = query
    }

    fun updateContactsSearch(query: String) {
        _contactsSearchQuery.value = query
    }

    fun selectFilter(filter: ConversationFilter) {
        _selectedFilter.value = filter
    }

    fun setShowNewChatSheet(show: Boolean) {
        _showNewChatSheet.value = show
    }

    fun setShowCreateGroupDialog(show: Boolean) {
        _showCreateGroupDialog.value = show
    }

    fun openConversation(conversation: Conversation) {
        _activeConversationId.value = conversation.id
        _composerState.value = ComposerState()
        if (conversation.unreadCountFor(currentUserId) > 0) {
            viewModelScope.launch {
                repository.markConversationRead(conversation)
            }
        }
    }

    fun markActiveReadIfNeeded(conversation: Conversation) {
        if (conversation.unreadCountFor(currentUserId) > 0) {
            viewModelScope.launch {
                repository.markConversationRead(conversation)
            }
        }
    }

    fun closeActiveConversation() {
        _activeConversationId.value = null
        _composerState.value = ComposerState()
    }

    fun openSavedMessages() {
        viewModelScope.launch {
            repository.openOrCreateSavedConversation(myProfile.value)
                .onSuccess { id ->
                    _showNewChatSheet.value = false
                    _activeConversationId.value = id
                    _selectedTab.value = MainTab.CHATS
                }
                .onFailure { _snackbarEvents.tryEmit(friendlyErrorMessage(it)) }
        }
    }

    fun startDirectChat(otherProfile: PublicProfile) {
        viewModelScope.launch {
            repository.openOrCreateDirectConversation(myProfile.value, otherProfile)
                .onSuccess { id ->
                    _showNewChatSheet.value = false
                    _activeConversationId.value = id
                    _selectedTab.value = MainTab.CHATS
                }
                .onFailure { _snackbarEvents.tryEmit(friendlyErrorMessage(it)) }
        }
    }

    fun startDirectChatByLookup(input: String) {
        if (input.isBlank()) return
        viewModelScope.launch {
            repository.findPublicProfileByIdOrHandle(input)
                .onSuccess { found ->
                    if (found == null) {
                        _snackbarEvents.tryEmit("لم يتم العثور على مستخدم بهذا المعرّف.")
                    } else if (found.uid == currentUserId) {
                        openSavedMessages()
                    } else {
                        startDirectChat(found)
                    }
                }
                .onFailure { _snackbarEvents.tryEmit(friendlyErrorMessage(it)) }
        }
    }

    fun createGroup(title: String, description: String, members: List<PublicProfile>) {
        viewModelScope.launch {
            repository.createGroupConversation(title, description, myProfile.value, members)
                .onSuccess { id ->
                    _showCreateGroupDialog.value = false
                    _showNewChatSheet.value = false
                    _activeConversationId.value = id
                    _selectedTab.value = MainTab.CHATS
                }
                .onFailure { _snackbarEvents.tryEmit(friendlyErrorMessage(it)) }
        }
    }

    fun updateDraft(text: String) {
        _composerState.value = _composerState.value.copy(draft = text)
    }

    fun setReplyTo(message: ChatMessage?) {
        _composerState.value = _composerState.value.copy(replyTo = message, editingMessage = null)
    }

    fun startEditingMessage(message: ChatMessage) {
        _composerState.value = ComposerState(
            draft = message.text,
            editingMessage = message,
            replyTo = null
        )
    }

    fun cancelComposerMode() {
        _composerState.value = ComposerState()
    }

    fun submitMessage() {
        val conv = activeConversation.value ?: return
        val state = _composerState.value
        val text = state.draft.trim()
        if (text.isEmpty() || state.isSending) return

        viewModelScope.launch {
            _composerState.value = state.copy(isSending = true)
            val editing = state.editingMessage
            val result = if (editing != null) {
                repository.editMessage(conv.id, editing.id, text)
            } else {
                repository.sendMessage(conv, myProfile.value, text, state.replyTo)
            }
            result
                .onSuccess {
                    _composerState.value = ComposerState()
                }
                .onFailure { error ->
                    _composerState.value = state.copy(isSending = false)
                    _snackbarEvents.tryEmit(friendlyErrorMessage(error))
                }
        }
    }

    fun deleteMessage(message: ChatMessage) {
        val convId = _activeConversationId.value ?: return
        viewModelScope.launch {
            repository.deleteMessage(convId, message.id)
                .onFailure { _snackbarEvents.tryEmit(friendlyErrorMessage(it)) }
        }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            repository.deleteConversation(conversationId)
                .onSuccess {
                    if (_activeConversationId.value == conversationId) {
                        _activeConversationId.value = null
                    }
                }
                .onFailure { _snackbarEvents.tryEmit(friendlyErrorMessage(it)) }
        }
    }

    fun saveProfile(
        displayName: String,
        handle: String,
        bio: String,
        status: PresenceStatus,
        discoverable: Boolean
    ) {
        viewModelScope.launch {
            _isSavingProfile.value = true
            repository.updateProfile(displayName, handle, bio, status, discoverable)
                .onSuccess {
                    _snackbarEvents.tryEmit("تم حفظ ملفك الشخصي بنجاح")
                }
                .onFailure { error ->
                    val message = if (error is IllegalArgumentException) {
                        error.message ?: friendlyErrorMessage(error)
                    } else friendlyErrorMessage(error)
                    _snackbarEvents.tryEmit(message)
                }
            _isSavingProfile.value = false
        }
    }

    fun showMessage(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private companion object {
        const val TAG = "ChatViewModel"
        const val STOP_TIMEOUT_MS = 5000L
    }
}
