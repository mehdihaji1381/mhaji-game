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

@Keep
@IgnoreExtraProperties
data class PlayerState(
    val x: Double = 0.0,
    val y: Double = 0.0,
    val z: Double = 0.0,
    val vx: Double = 0.0,
    val vy: Double = 0.0,
    val vz: Double = 0.0,
    val anim: String = "idle",
    val progress: Double = 0.0,
    val fallen: Boolean = false,
    val coop: String = "none",
    val ts: Long = 0L
) {
    fun toMap(): Map<String, Any> = mapOf(
        "x" to x,
        "y" to y,
        "z" to z,
        "vx" to vx,
        "vy" to vy,
        "vz" to vz,
        "anim" to anim.ifBlank { "idle" }.take(12),
        "progress" to progress.coerceIn(0.0, 1.0),
        "fallen" to fallen,
        "coop" to coop.ifBlank { "none" }.take(12),
        "ts" to ts.coerceAtLeast(0L)
    )
}

@Keep
@IgnoreExtraProperties
data class Room(
    @DocumentId val id: String = "",
    val roomCode: String = "",
    val hostUid: String = "",
    val hostName: String = "مروارید",
    val guestUid: String? = null,
    val guestName: String? = null,
    val memberUids: List<String> = emptyList(),
    val status: String = "waiting",
    val courseSeed: Long = 123456L,
    val teamLives: Long = 6L,
    val hostReady: Boolean = false,
    val guestReady: Boolean = false,
    val hostFinished: Boolean = false,
    val guestFinished: Boolean = false,
    val hostState: PlayerState = PlayerState(x = -1.6),
    val guestState: PlayerState? = null,
    @ServerTimestamp val startedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MatchRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val roomCode: String = "",
    val partnerName: String = "",
    val role: String = "girl",
    val outcome: String = "won",
    val elapsedSeconds: Long = 0L,
    val livesRemaining: Long = 6L,
    @ServerTimestamp val createdAt: Timestamp? = null
)
