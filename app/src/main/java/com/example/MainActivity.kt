package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.AuthScreen
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.data.RoomRepository
import com.example.ui.GameScreen
import com.example.ui.GameViewModel
import com.example.ui.MenuLobbyScreen
import com.example.ui.theme.DuoRunTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DuoRunTheme {
                AppContent()
            }
        }
    }
}

@Composable
fun AppContent() {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = { })
    } else {
        val uid = user.uid
        val displayName = user.displayName?.trim()?.takeIf { it.isNotEmpty() } ?: "Runner"
        key(uid) {
            DuoRunAuthenticatedFlow(
                currentUserId = uid,
                currentUserName = displayName
            )
        }
    }
}

@Composable
private fun DuoRunAuthenticatedFlow(
    currentUserId: String,
    currentUserName: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: GameViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                GameViewModel(
                    repository = RoomRepository(db, Firebase.auth),
                    currentUserId = currentUserId,
                    currentUserName = currentUserName
                )
            }
        }
    )

    val activeRoomCode by viewModel.activeRoomCode.collectAsStateWithLifecycle()
    val roomState by viewModel.roomState.collectAsStateWithLifecycle()
    val activeRoomsState by viewModel.myActiveRooms.collectAsStateWithLifecycle()
    val matchHistoryState by viewModel.matchHistory.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val isMuted by viewModel.isMuted.collectAsStateWithLifecycle()
    val actionError by viewModel.actionError.collectAsStateWithLifecycle()
    val remainingSeconds by viewModel.remainingSeconds.collectAsStateWithLifecycle()

    if (activeRoomCode == null) {
        MenuLobbyScreen(
            playerName = currentUserName,
            isBusy = isBusy,
            isMuted = isMuted,
            errorMessage = actionError,
            activeRoomsState = activeRoomsState,
            matchHistoryState = matchHistoryState,
            onCreateRoom = { viewModel.createRoom() },
            onJoinRoom = { code -> viewModel.joinRoom(code) },
            onReconnectRoom = { code -> viewModel.enterRoom(code) },
            onToggleMute = { viewModel.toggleMute() },
            onSignOut = {
                viewModel.leaveRoom()
                signOut(credentialManager, scope)
            },
            onDismissError = { viewModel.clearError() }
        )
    } else {
        GameScreen(
            currentUserId = currentUserId,
            roomState = roomState,
            remainingSeconds = remainingSeconds,
            isMuted = isMuted,
            actionError = actionError,
            onToggleMute = { viewModel.toggleMute() },
            onToggleReady = { room -> viewModel.toggleReady(room) },
            onRestartRoom = { room -> viewModel.restartRoom(room) },
            onLeaveRoom = { viewModel.leaveRoom() },
            onPushLocalState = { room, playerState, finished, lifeLost ->
                viewModel.pushLocalPlayerState(room, playerState, finished, lifeLost)
            }
        )
    }
}
