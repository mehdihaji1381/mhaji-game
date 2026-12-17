package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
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
import kotlin.random.Random

class RoomRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun sanitizeName(raw: String, fallback: String): String {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ")
        return if (cleaned.isBlank()) fallback else cleaned.take(40)
    }

    private fun generateRoomCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return buildString(6) {
            repeat(6) { append(alphabet[Random.nextInt(alphabet.length)]) }
        }
    }

    fun observeRoom(roomCode: String): Flow<Room?> = flow {
        requireUserId()
        val normalized = roomCode.trim().uppercase()
        if (!normalized.matches(Regex("^[A-Z0-9]{6}$"))) {
            emit(null)
            return@flow
        }
        val path = "rooms/$normalized"
        emitAll(
            db.collection("rooms").document(normalized)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(Room::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser != null) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeMyActiveRooms(userId: String): Flow<List<Room>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "rooms"
        emitAll(
            db.collection("rooms")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(Room::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeMatchHistory(userId: String): Flow<List<MatchRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid/matches"
        emitAll(
            db.collection("users").document(uid).collection("matches")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(MatchRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                        .take(10)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createRoom(hostName: String): Result<String> {
        var docPath = "rooms"
        return try {
            val uid = requireUserId()
            val safeName = "مروارید"
            var createdCode: String? = null
            for (attempt in 0 until 5) {
                val candidate = generateRoomCode()
                val docRef = db.collection("rooms").document(candidate)
                docPath = docRef.path
                val existing = docRef.get().await()
                if (!existing.exists()) {
                    val initialState = PlayerState(x = -1.6, ts = System.currentTimeMillis()).toMap()
                    val payload = mapOf(
                        "roomCode" to candidate,
                        "hostUid" to uid,
                        "hostName" to safeName,
                        "memberUids" to listOf(uid),
                        "status" to "waiting",
                        "courseSeed" to Random.nextInt(1000, 2147483647).toLong(),
                        "teamLives" to 6L,
                        "hostReady" to false,
                        "guestReady" to false,
                        "hostFinished" to false,
                        "guestFinished" to false,
                        "hostState" to initialState,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    docRef.set(payload).await()
                    createdCode = candidate
                    break
                }
            }
            if (createdCode == null) {
                Result.failure(IllegalStateException("Could not allocate a unique room code. Please try again."))
            } else {
                Result.success(createdCode)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun joinRoom(rawCode: String, guestName: String): Result<String> {
        val code = rawCode.trim().uppercase()
        if (!code.matches(Regex("^[A-Z0-9]{6}$"))) {
            return Result.failure(IllegalArgumentException("Please enter a valid 6-character room code."))
        }
        val docPath = "rooms/$code"
        return try {
            val uid = requireUserId()
            val safeName = "مهدی"
            val docRef = db.collection("rooms").document(code)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                return Result.failure(IllegalStateException("Room $code not found. Double-check the code!"))
            }
            val room = snapshot.toObject(Room::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalStateException("Unable to read room data."))

            // Reconnect cleanly if already a member
            if (room.hostUid == uid || room.guestUid == uid) {
                return Result.success(code)
            }
            if (room.guestUid != null) {
                return Result.failure(IllegalStateException("Room $code already has two players."))
            }
            if (room.status != "waiting") {
                return Result.failure(IllegalStateException("This run has already started."))
            }

            val guestInitial = PlayerState(x = 1.6, ts = System.currentTimeMillis()).toMap()
            docRef.update(
                mapOf(
                    "guestUid" to uid,
                    "guestName" to safeName,
                    "memberUids" to listOf(room.hostUid, uid),
                    "guestReady" to false,
                    "guestFinished" to false,
                    "guestState" to guestInitial,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(code)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setReady(roomCode: String, isHost: Boolean, ready: Boolean): Result<Unit> {
        val code = roomCode.trim().uppercase()
        val docPath = "rooms/$code"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("rooms").document(code)
            db.runTransaction { tx ->
                val snap = tx.get(docRef)
                val room = snap.toObject(Room::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: throw IllegalStateException("Room no longer exists.")
                if (room.status != "waiting") return@runTransaction null
                if (isHost && room.hostUid != uid) throw IllegalStateException("Host mismatch")
                if (!isHost && room.guestUid != uid) throw IllegalStateException("Guest mismatch")

                val updates = mutableMapOf<String, Any>(
                    (if (isHost) "hostReady" else "guestReady") to ready,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val otherReady = if (isHost) room.guestReady else room.hostReady
                val hasTwoPlayers = room.guestUid != null
                if (ready && otherReady && hasTwoPlayers) {
                    updates["status"] = "playing"
                    updates["startedAt"] = FieldValue.serverTimestamp()
                }
                tx.update(docRef, updates)
                null
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun syncPlayerState(
        roomCode: String,
        isHost: Boolean,
        playerState: PlayerState,
        finished: Boolean,
        lifeLost: Boolean,
        timeExpired: Boolean = false
    ): Result<Unit> {
        val code = roomCode.trim().uppercase()
        val docPath = "rooms/$code"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("rooms").document(code)
            val stateKey = if (isHost) "hostState" else "guestState"
            val finishedKey = if (isHost) "hostFinished" else "guestFinished"

            if (!lifeLost && !finished && !timeExpired) {
                // Fast non-transactional partial update on this player's own field only
                docRef.update(
                    mapOf(
                        stateKey to playerState.toMap(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                db.runTransaction { tx ->
                    val snap = tx.get(docRef)
                    val room = snap.toObject(Room::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?: return@runTransaction null
                    if (room.status != "playing") return@runTransaction null
                    if (isHost && room.hostUid != uid) return@runTransaction null
                    if (!isHost && room.guestUid != uid) return@runTransaction null

                    val updates = mutableMapOf<String, Any>(
                        stateKey to playerState.toMap(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    var nextLives = room.teamLives
                    if (lifeLost) {
                        nextLives = (room.teamLives - 1L).coerceAtLeast(0L)
                        updates["teamLives"] = nextLives
                    }
                    if (finished) {
                        updates[finishedKey] = true
                    }
                    val hostFinNow = if (isHost) (room.hostFinished || finished) else room.hostFinished
                    val guestFinNow = if (!isHost) (room.guestFinished || finished) else room.guestFinished
                    val bothFinished = hostFinNow && (room.guestUid == null || guestFinNow)
                    if (nextLives <= 0L || timeExpired) {
                        updates["status"] = "lost"
                    } else if (bothFinished) {
                        updates["status"] = "won"
                    }
                    tx.update(docRef, updates)
                    null
                }.await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun restartRoom(roomCode: String): Result<Unit> {
        val code = roomCode.trim().uppercase()
        val docPath = "rooms/$code"
        return try {
            requireUserId()
            val docRef = db.collection("rooms").document(code)
            val snap = docRef.get().await()
            val room = snap.toObject(Room::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalStateException("Room not found."))
            val nowTs = System.currentTimeMillis()
            val updates = mutableMapOf<String, Any>(
                "status" to "waiting",
                "courseSeed" to Random.nextInt(1000, 2147483647).toLong(),
                "teamLives" to 6L,
                "hostReady" to false,
                "guestReady" to false,
                "hostFinished" to false,
                "guestFinished" to false,
                "hostState" to PlayerState(x = -1.6, ts = nowTs).toMap(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (room.guestUid != null) {
                updates["guestState"] = PlayerState(x = 1.6, ts = nowTs).toMap()
            }
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveMatchRecord(
        roomCode: String,
        partnerName: String,
        role: String,
        outcome: String,
        elapsedSeconds: Long,
        livesRemaining: Long
    ): Result<Unit> {
        var docPath = "users/unknown/matches"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("matches").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "roomCode" to roomCode.trim().uppercase(),
                "partnerName" to sanitizeName(partnerName, "Partner"),
                "role" to if (role == "boy") "boy" else "girl",
                "outcome" to if (outcome == "won") "won" else "lost",
                "elapsedSeconds" to elapsedSeconds.coerceIn(0L, 3600L),
                "livesRemaining" to livesRemaining.coerceIn(0L, 6L),
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }
}
