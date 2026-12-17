package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.MatchRecord
import com.example.data.PlayerState
import com.example.data.Room
import com.example.data.RoomRepository
import com.example.data.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class GameViewModel(
    private val repository: RoomRepository,
    val currentUserId: String,
    val currentUserName: String
) : ViewModel() {

    private val _activeRoomCode = MutableStateFlow<String?>(null)
    val activeRoomCode: StateFlow<String?> = _activeRoomCode.asStateFlow()

    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _remainingSeconds = MutableStateFlow(TOTAL_RUN_SECONDS)
    val remainingSeconds: StateFlow<Int> = _remainingSeconds.asStateFlow()

    private var lastRecordedOutcomeKey: String? = null

    val roomState: StateFlow<UiState<Room?>> = _activeRoomCode
        .flatMapLatest { code ->
            if (code.isNullOrBlank()) {
                flowOf<UiState<Room?>>(UiState.Success(null))
            } else {
                repository.observeRoom(code)
                    .map<Room?, UiState<Room?>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing room", rootError)
                        emit(UiState.Error(rootError.message ?: "Connection lost while syncing room"))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Success(null)
        )

    val myActiveRooms: StateFlow<UiState<List<Room>>> = repository.observeMyActiveRooms(currentUserId)
        .map<List<Room>, UiState<List<Room>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing active rooms", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load rooms"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val matchHistory: StateFlow<UiState<List<MatchRecord>>> = repository.observeMatchHistory(currentUserId)
        .map<List<MatchRecord>, UiState<List<MatchRecord>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing match history", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load match history"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    init {
        // Track cooperative run countdown timer & persist match history when run finishes
        viewModelScope.launch {
            while (true) {
                delay(1000L)
                val room = (roomState.value as? UiState.Success)?.data
                if (room != null && room.status == "playing") {
                    val startMillis = room.startedAt?.toDate()?.time
                    val elapsed = if (startMillis != null) {
                        ((System.currentTimeMillis() - startMillis) / 1000L).toInt().coerceAtLeast(0)
                    } else {
                        (TOTAL_RUN_SECONDS - _remainingSeconds.value + 1).coerceAtLeast(0)
                    }
                    val left = (TOTAL_RUN_SECONDS - elapsed).coerceAtLeast(0)
                    _remainingSeconds.value = left
                    if (left == 0 && room.hostUid == currentUserId) {
                        val isHost = true
                        repository.syncPlayerState(
                            roomCode = room.roomCode,
                            isHost = isHost,
                            playerState = room.hostState,
                            finished = room.hostFinished,
                            lifeLost = false,
                            timeExpired = true
                        )
                    }
                } else {
                    _remainingSeconds.value = TOTAL_RUN_SECONDS
                }

                if (room != null && (room.status == "won" || room.status == "lost")) {
                    val key = "${room.roomCode}_${room.courseSeed}_${room.status}"
                    if (lastRecordedOutcomeKey != key) {
                        lastRecordedOutcomeKey = key
                        val isHost = room.hostUid == currentUserId
                        val partner = if (isHost) (room.guestName ?: "Partner") else room.hostName
                        val role = if (isHost) "girl" else "boy"
                        val startMillis = room.startedAt?.toDate()?.time
                        val elapsed = if (startMillis != null) {
                            ((System.currentTimeMillis() - startMillis) / 1000L).coerceIn(1L, 3600L)
                        } else {
                            (TOTAL_RUN_SECONDS - _remainingSeconds.value).toLong().coerceAtLeast(1L)
                        }
                        repository.saveMatchRecord(
                            roomCode = room.roomCode,
                            partnerName = partner,
                            role = role,
                            outcome = room.status,
                            elapsedSeconds = elapsed,
                            livesRemaining = room.teamLives
                        )
                    }
                }
            }
        }
    }

    fun clearError() {
        _actionError.value = null
    }

    fun toggleMute() {
        _isMuted.value = !_isMuted.value
    }

    fun createRoom() {
        if (_isBusy.value) return
        _isBusy.value = true
        _actionError.value = null
        viewModelScope.launch {
            val result = repository.createRoom(currentUserName)
            _isBusy.value = false
            result.onSuccess { code ->
                _activeRoomCode.value = code
            }.onFailure { err ->
                _actionError.value = err.localizedMessage ?: "Failed to create room"
            }
        }
    }

    fun joinRoom(code: String) {
        if (_isBusy.value) return
        _isBusy.value = true
        _actionError.value = null
        viewModelScope.launch {
            val result = repository.joinRoom(code, currentUserName)
            _isBusy.value = false
            result.onSuccess { joinedCode ->
                _activeRoomCode.value = joinedCode
            }.onFailure { err ->
                _actionError.value = err.localizedMessage ?: "Failed to join room"
            }
        }
    }

    fun enterRoom(code: String) {
        _actionError.value = null
        _activeRoomCode.value = code.trim().uppercase()
    }

    fun leaveRoom() {
        _activeRoomCode.value = null
        _actionError.value = null
    }

    fun toggleReady(room: Room) {
        val isHost = room.hostUid == currentUserId
        val currentlyReady = if (isHost) room.hostReady else room.guestReady
        viewModelScope.launch {
            val result = repository.setReady(room.roomCode, isHost, !currentlyReady)
            result.onFailure { err ->
                _actionError.value = err.localizedMessage ?: "Could not update ready state"
            }
        }
    }

    fun restartRoom(room: Room) {
        viewModelScope.launch {
            val result = repository.restartRoom(room.roomCode)
            result.onFailure { err ->
                _actionError.value = err.localizedMessage ?: "Could not restart run"
            }
        }
    }

    fun pushLocalPlayerState(
        room: Room,
        playerState: PlayerState,
        finished: Boolean,
        lifeLost: Boolean
    ) {
        if (room.status != "playing") return
        val isHost = room.hostUid == currentUserId
        viewModelScope.launch {
            repository.syncPlayerState(
                roomCode = room.roomCode,
                isHost = isHost,
                playerState = playerState,
                finished = finished,
                lifeLost = lifeLost
            )
        }
    }

    private companion object {
        const val TAG = "GameViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
        const val TOTAL_RUN_SECONDS = 150
    }
}
