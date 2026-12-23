package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.signOutUser
import com.example.data.ChatRepository
import com.example.ui.ChatViewModel
import com.example.ui.MainTab
import com.example.ui.components.EmptyStateView
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatRoomScreen
import com.example.ui.screens.ChatsListScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.theme.WisalTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WisalTheme {
                WisalApp()
            }
        }
    }
}

private fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

@Composable
private fun WisalApp(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = { })
    } else {
        key(user.uid) {
            AuthenticatedWisalShell(currentUser = user)
        }
    }
}

@Composable
private fun AuthenticatedWisalShell(currentUser: FirebaseUser) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val viewModel: ChatViewModel = viewModel(
        key = currentUser.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                ChatViewModel(
                    repository = ChatRepository(db),
                    currentUserId = currentUser.uid,
                    currentUser = currentUser
                )
            }
        }
    )

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val filteredConversations by viewModel.filteredConversationsState.collectAsStateWithLifecycle()
    val directoryState by viewModel.directoryState.collectAsStateWithLifecycle()
    val filteredContacts by viewModel.filteredContactsState.collectAsStateWithLifecycle()
    val totalUnread by viewModel.totalUnreadCount.collectAsStateWithLifecycle()
    val activeConversation by viewModel.activeConversation.collectAsStateWithLifecycle()
    val activeMessages by viewModel.activeMessagesState.collectAsStateWithLifecycle()
    val composerState by viewModel.composerState.collectAsStateWithLifecycle()
    val myProfile by viewModel.myProfile.collectAsStateWithLifecycle()
    val chatSearch by viewModel.chatSearchQuery.collectAsStateWithLifecycle()
    val contactsSearch by viewModel.contactsSearchQuery.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val showNewChatSheet by viewModel.showNewChatSheet.collectAsStateWithLifecycle()
    val showCreateGroupDialog by viewModel.showCreateGroupDialog.collectAsStateWithLifecycle()
    val isSavingProfile by viewModel.isSavingProfile.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val copiedMsg = stringResource(R.string.msg_copied)
    val idCopiedMsg = stringResource(R.string.msg_id_copied)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedWidth = maxWidth >= 840.dp

        if (isExpandedWidth) {
            // Adaptive Tablet / Expanded Layout: NavigationRail + List-Detail Split Pane
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0)
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { TabIcon(tab, selected, totalUnread) },
                                label = { Text(tabLabel(tab)) }
                            )
                        }
                    }

                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    Box(
                        modifier = Modifier
                            .width(360.dp)
                            .fillMaxHeight()
                            .statusBarsPadding()
                    ) {
                        when (selectedTab) {
                            MainTab.CHATS -> ChatsListScreen(
                                currentUserId = currentUser.uid,
                                conversationsState = filteredConversations,
                                directoryState = directoryState,
                                searchQuery = chatSearch,
                                selectedFilter = selectedFilter,
                                selectedConversationId = activeConversation?.id,
                                totalUnreadCount = totalUnread,
                                showNewChatSheet = showNewChatSheet,
                                showCreateGroupDialog = showCreateGroupDialog,
                                onSearchChange = viewModel::updateChatSearch,
                                onFilterSelect = viewModel::selectFilter,
                                onConversationClick = viewModel::openConversation,
                                onOpenNewChatSheet = { viewModel.setShowNewChatSheet(true) },
                                onDismissNewChatSheet = { viewModel.setShowNewChatSheet(false) },
                                onOpenCreateGroupDialog = { viewModel.setShowCreateGroupDialog(true) },
                                onDismissCreateGroupDialog = { viewModel.setShowCreateGroupDialog(false) },
                                onStartSavedMessages = viewModel::openSavedMessages,
                                onStartDirectChat = viewModel::startDirectChat,
                                onLookupAndChat = viewModel::startDirectChatByLookup,
                                onCreateGroup = viewModel::createGroup
                            )
                            MainTab.CONTACTS -> ContactsScreen(
                                myProfile = myProfile,
                                contactsState = filteredContacts,
                                searchQuery = contactsSearch,
                                onSearchChange = viewModel::updateContactsSearch,
                                onStartDirectChat = viewModel::startDirectChat,
                                onLookupAndChat = viewModel::startDirectChatByLookup,
                                onStartSavedMessages = viewModel::openSavedMessages,
                                onOpenCreateGroup = {
                                    viewModel.selectTab(MainTab.CHATS)
                                    viewModel.setShowCreateGroupDialog(true)
                                },
                                onCodeCopied = { viewModel.showMessage(idCopiedMsg) }
                            )
                            MainTab.PROFILE -> ProfileScreen(
                                profile = myProfile,
                                userEmail = currentUser.email.orEmpty(),
                                isSaving = isSavingProfile,
                                onSave = viewModel::saveProfile,
                                onSignOut = {
                                    viewModel.closeActiveConversation()
                                    signOutUser(credentialManager, scope)
                                },
                                onIdCopied = { viewModel.showMessage(idCopiedMsg) }
                            )
                        }
                    }

                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        val conv = activeConversation
                        if (conv != null) {
                            ChatRoomScreen(
                                conversation = conv,
                                currentUserId = currentUser.uid,
                                messagesState = activeMessages,
                                composerState = composerState,
                                showBackButton = false,
                                onBack = viewModel::closeActiveConversation,
                                onDraftChange = viewModel::updateDraft,
                                onSend = viewModel::submitMessage,
                                onReply = viewModel::setReplyTo,
                                onEdit = viewModel::startEditingMessage,
                                onCancelComposerMode = viewModel::cancelComposerMode,
                                onDeleteMessage = viewModel::deleteMessage,
                                onDeleteConversation = { viewModel.deleteConversation(conv.id) },
                                onMessageCopied = { viewModel.showMessage(copiedMsg) },
                                onConversationVisible = { viewModel.markActiveReadIfNeeded(conv) }
                            )
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.background,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    EmptyStateView(
                                        icon = Icons.Rounded.ChatBubble,
                                        title = stringResource(R.string.tablet_select_chat),
                                        subtitle = stringResource(R.string.tablet_select_chat_hint)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Compact Phone Layout
            val openConv = activeConversation
            if (openConv != null) {
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    contentWindowInsets = WindowInsets(0, 0, 0, 0)
                ) { innerPadding ->
                    ChatRoomScreen(
                        conversation = openConv,
                        currentUserId = currentUser.uid,
                        messagesState = activeMessages,
                        composerState = composerState,
                        showBackButton = true,
                        onBack = viewModel::closeActiveConversation,
                        onDraftChange = viewModel::updateDraft,
                        onSend = viewModel::submitMessage,
                        onReply = viewModel::setReplyTo,
                        onEdit = viewModel::startEditingMessage,
                        onCancelComposerMode = viewModel::cancelComposerMode,
                        onDeleteMessage = viewModel::deleteMessage,
                        onDeleteConversation = { viewModel.deleteConversation(openConv.id) },
                        onMessageCopied = { viewModel.showMessage(copiedMsg) },
                        onConversationVisible = { viewModel.markActiveReadIfNeeded(openConv) },
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            } else {
                if (selectedTab != MainTab.CHATS) {
                    BackHandler { viewModel.selectTab(MainTab.CHATS) }
                }
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 4.dp
                        ) {
                            MainTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(tab) },
                                    icon = { TabIcon(tab, selected, totalUnread) },
                                    label = { Text(tabLabel(tab)) },
                                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when (selectedTab) {
                            MainTab.CHATS -> ChatsListScreen(
                                currentUserId = currentUser.uid,
                                conversationsState = filteredConversations,
                                directoryState = directoryState,
                                searchQuery = chatSearch,
                                selectedFilter = selectedFilter,
                                selectedConversationId = null,
                                totalUnreadCount = totalUnread,
                                showNewChatSheet = showNewChatSheet,
                                showCreateGroupDialog = showCreateGroupDialog,
                                onSearchChange = viewModel::updateChatSearch,
                                onFilterSelect = viewModel::selectFilter,
                                onConversationClick = viewModel::openConversation,
                                onOpenNewChatSheet = { viewModel.setShowNewChatSheet(true) },
                                onDismissNewChatSheet = { viewModel.setShowNewChatSheet(false) },
                                onOpenCreateGroupDialog = { viewModel.setShowCreateGroupDialog(true) },
                                onDismissCreateGroupDialog = { viewModel.setShowCreateGroupDialog(false) },
                                onStartSavedMessages = viewModel::openSavedMessages,
                                onStartDirectChat = viewModel::startDirectChat,
                                onLookupAndChat = viewModel::startDirectChatByLookup,
                                onCreateGroup = viewModel::createGroup
                            )
                            MainTab.CONTACTS -> ContactsScreen(
                                myProfile = myProfile,
                                contactsState = filteredContacts,
                                searchQuery = contactsSearch,
                                onSearchChange = viewModel::updateContactsSearch,
                                onStartDirectChat = viewModel::startDirectChat,
                                onLookupAndChat = viewModel::startDirectChatByLookup,
                                onStartSavedMessages = viewModel::openSavedMessages,
                                onOpenCreateGroup = {
                                    viewModel.selectTab(MainTab.CHATS)
                                    viewModel.setShowCreateGroupDialog(true)
                                },
                                onCodeCopied = { viewModel.showMessage(idCopiedMsg) }
                            )
                            MainTab.PROFILE -> ProfileScreen(
                                profile = myProfile,
                                userEmail = currentUser.email.orEmpty(),
                                isSaving = isSavingProfile,
                                onSave = viewModel::saveProfile,
                                onSignOut = {
                                    viewModel.closeActiveConversation()
                                    signOutUser(credentialManager, scope)
                                },
                                onIdCopied = { viewModel.showMessage(idCopiedMsg) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIcon(tab: MainTab, selected: Boolean, unreadCount: Int) {
    val icon = when (tab) {
        MainTab.CHATS -> if (selected) Icons.Rounded.ChatBubble else Icons.Outlined.ChatBubbleOutline
        MainTab.CONTACTS -> if (selected) Icons.Rounded.People else Icons.Outlined.PeopleOutline
        MainTab.PROFILE -> if (selected) Icons.Rounded.Person else Icons.Outlined.PersonOutline
    }
    if (tab == MainTab.CHATS && unreadCount > 0) {
        BadgedBox(
            badge = {
                Badge(containerColor = MaterialTheme.colorScheme.secondary) {
                    Text(if (unreadCount > 99) "99+" else unreadCount.toString())
                }
            }
        ) {
            Icon(imageVector = icon, contentDescription = tabLabel(tab))
        }
    } else {
        Icon(imageVector = icon, contentDescription = tabLabel(tab))
    }
}

@Composable
private fun tabLabel(tab: MainTab): String = when (tab) {
    MainTab.CHATS -> stringResource(R.string.tab_chats)
    MainTab.CONTACTS -> stringResource(R.string.tab_contacts)
    MainTab.PROFILE -> stringResource(R.string.tab_profile)
}
