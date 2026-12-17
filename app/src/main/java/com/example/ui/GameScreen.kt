package com.example.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SentimentDissatisfied
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.data.PlayerState
import com.example.data.Room
import com.example.data.UiState
import org.json.JSONObject

private class DuoRunJsBridge(
    private val onLocalStateJson: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onLocalState(json: String) {
        mainHandler.post { onLocalStateJson(json) }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GameScreen(
    currentUserId: String,
    roomState: UiState<Room?>,
    remainingSeconds: Int,
    isMuted: Boolean,
    actionError: String?,
    onToggleMute: () -> Unit,
    onToggleReady: (Room) -> Unit,
    onRestartRoom: (Room) -> Unit,
    onLeaveRoom: () -> Unit,
    onPushLocalState: (Room, PlayerState, Boolean, Boolean) -> Unit
) {
    BackHandler { onLeaveRoom() }

    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageLoaded by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }

    val currentRoom = (roomState as? UiState.Success)?.data
    val latestRoomRef = remember { mutableStateOf<Room?>(null) }
    latestRoomRef.value = currentRoom

    val jsBridge = remember {
        DuoRunJsBridge { jsonStr ->
            val room = latestRoomRef.value ?: return@DuoRunJsBridge
            try {
                val obj = JSONObject(jsonStr)
                val state = PlayerState(
                    x = obj.optDouble("x", 0.0),
                    y = obj.optDouble("y", 0.0),
                    z = obj.optDouble("z", 0.0),
                    vx = obj.optDouble("vx", 0.0),
                    vy = obj.optDouble("vy", 0.0),
                    vz = obj.optDouble("vz", 0.0),
                    anim = obj.optString("anim", "idle"),
                    progress = obj.optDouble("progress", 0.0),
                    fallen = obj.optBoolean("fallen", false),
                    coop = obj.optString("coop", "none"),
                    ts = obj.optLong("ts", System.currentTimeMillis())
                )
                val finished = obj.optBoolean("finished", false)
                val lifeLost = obj.optBoolean("lifeLost", false)
                onPushLocalState(room, state, finished, lifeLost)
            } catch (_: Exception) {
            }
        }
    }

    fun pushRoomToWebView(wv: WebView, room: Room) {
        val isHost = room.hostUid == currentUserId
        val json = JSONObject().apply {
            put("roomCode", room.roomCode)
            put("myRole", if (isHost) "girl" else "boy")
            put("status", room.status)
            put("courseSeed", room.courseSeed)
            put("teamLives", room.teamLives)
            put("hostName", room.hostName)
            put("guestName", room.guestName ?: "Waiting...")
            put("hasGuest", room.guestUid != null)
            put("hostFinished", room.hostFinished)
            put("guestFinished", room.guestFinished)
            put("hostState", JSONObject(room.hostState.toMap()))
            if (room.guestState != null) {
                put("guestState", JSONObject(room.guestState.toMap()))
            }
        }
        val escaped = JSONObject.quote(json.toString())
        wv.evaluateJavascript("window.onRoomStateFromAndroid($escaped);", null)
    }

    LaunchedEffect(currentRoom, pageLoaded) {
        val wv = webViewRef ?: return@LaunchedEffect
        val room = currentRoom ?: return@LaunchedEffect
        if (pageLoaded) {
            pushRoomToWebView(wv, room)
        }
    }

    LaunchedEffect(isMuted, pageLoaded) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (pageLoaded) {
            wv.evaluateJavascript("window.setAudioMuted($isMuted);", null)
        }
    }

    LaunchedEffect(copiedNotice) {
        if (copiedNotice) {
            kotlinx.coroutines.delay(2000L)
            copiedNotice = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    fun sendControl(action: String, pressed: Boolean) {
        webViewRef?.evaluateJavascript("window.setTouchInput('$action', $pressed);", null)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val pressed = event.type == KeyEventType.KeyDown
                val released = event.type == KeyEventType.KeyUp
                if (!pressed && !released) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.A, Key.DirectionLeft -> {
                        sendControl("left", pressed)
                        true
                    }
                    Key.D, Key.DirectionRight -> {
                        sendControl("right", pressed)
                        true
                    }
                    Key.Spacebar, Key.W, Key.DirectionUp -> {
                        if (pressed) sendControl("jump", true)
                        true
                    }
                    Key.H, Key.E -> {
                        if (pressed) webViewRef?.evaluateJavascript("window.toggleHoldHands();", null)
                        true
                    }
                    Key.F -> {
                        if (pressed) webViewRef?.evaluateJavascript("window.togglePiggyback();", null)
                        true
                    }
                    else -> false
                }
            }
    ) {
        // Full-Screen 3D Three.js World
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    settings.allowContentAccess = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    addJavascriptInterface(jsBridge, "DuoRunBridge")
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            pageLoaded = true
                            val r = latestRoomRef.value
                            if (view != null && r != null) {
                                pushRoomToWebView(view, r)
                            }
                            view?.evaluateJavascript("window.setAudioMuted($isMuted);", null)
                        }
                    }
                    loadUrl("file:///android_asset/game.html")
                    webViewRef = this
                }
            }
        )

        // Top HUD (Hearts, Both Players' Progress, Timer, Connection Status)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (currentRoom != null) {
                TopGameHud(
                    room = currentRoom,
                    currentUserId = currentUserId,
                    remainingSeconds = remainingSeconds,
                    isMuted = isMuted,
                    onToggleMute = onToggleMute,
                    onLeaveRoom = onLeaveRoom
                )
            }

            if (actionError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = actionError,
                        color = MaterialTheme.colorScheme.onError,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Loading / Error States
        when (roomState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Text("Connecting to 3D road...", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
            is UiState.Error -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Card(
                        modifier = Modifier
                            .widthIn(max = 420.dp)
                            .padding(24.dp),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Rounded.WifiOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(roomState.message, textAlign = TextAlign.Center)
                            Button(onClick = onLeaveRoom) {
                                Text(stringResource(R.string.back_to_menu))
                            }
                        }
                    }
                }
            }
            is UiState.Success -> {
                val room = roomState.data
                if (room == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Card(shape = RoundedCornerShape(24.dp), modifier = Modifier.padding(24.dp)) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text("Room closed.", style = MaterialTheme.typography.titleLarge)
                                Button(onClick = onLeaveRoom) {
                                    Text(stringResource(R.string.back_to_menu))
                                }
                            }
                        }
                    }
                } else {
                    when (room.status) {
                        "waiting" -> {
                            LobbyWaitingOverlay(
                                room = room,
                                currentUserId = currentUserId,
                                copiedNotice = copiedNotice,
                                onCopyCode = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Room Code", room.roomCode))
                                    copiedNotice = true
                                },
                                onToggleReady = { onToggleReady(room) },
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                        "playing" -> {
                            val isHost = room.hostUid == currentUserId
                            val iFinished = if (isHost) room.hostFinished else room.guestFinished
                            val partnerFinished = if (isHost) room.guestFinished else room.hostFinished
                            val myState = if (isHost) room.hostState else room.guestState
                            val activeCoop = myState?.coop ?: "none"

                            if (iFinished || partnerFinished) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .statusBarsPadding()
                                        .padding(top = 108.dp)
                                ) {
                                    Text(
                                        text = if (iFinished) {
                                            "At the finish arch! Cheering for your partner!"
                                        } else {
                                            "Your partner crossed the finish! Keep going!"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (room.guestUid != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Button(
                                            onClick = {
                                                webViewRef?.evaluateJavascript("window.toggleHoldHands();", null)
                                            },
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("hold_hands_button"),
                                            shape = RoundedCornerShape(50),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (activeCoop == "hands") {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
                                                },
                                                contentColor = if (activeCoop == "hands") {
                                                    Color.White
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                }
                                            )
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Favorite,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = if (activeCoop == "hands") "دست همو گرفتین 💕" else "دست همو بگیریم",
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }

                                        if (isHost) {
                                            Spacer(Modifier.width(10.dp))
                                            Button(
                                                onClick = {
                                                    webViewRef?.evaluateJavascript("window.togglePiggyback();", null)
                                                },
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("piggyback_button"),
                                                shape = RoundedCornerShape(50),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (activeCoop == "piggyback") {
                                                        MaterialTheme.colorScheme.secondary
                                                    } else {
                                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
                                                    },
                                                    contentColor = if (activeCoop == "piggyback") {
                                                        Color.White
                                                    } else {
                                                        MaterialTheme.colorScheme.secondary
                                                    }
                                                )
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ArrowUpward,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = if (activeCoop == "piggyback") "پرش پایین" else "کول مهدی",
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                            }
                                        }
                                    }
                                }

                                TouchGameControls(
                                    onLeft = { sendControl("left", it) },
                                    onRight = { sendControl("right", it) },
                                    onJump = { sendControl("jump", true) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        "won", "lost" -> {
                            EndResultOverlay(
                                room = room,
                                remainingSeconds = remainingSeconds,
                                onRestart = { onRestartRoom(room) },
                                onLeave = onLeaveRoom,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopGameHud(
    room: Room,
    currentUserId: String,
    remainingSeconds: Int,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    onLeaveRoom: () -> Unit
) {
    val isHost = room.hostUid == currentUserId
    val partnerOnline = room.guestUid != null
    val mins = remainingSeconds / 60
    val secs = remainingSeconds % 60
    val timerText = "%d:%02d".format(mins, secs)

    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        shape = RoundedCornerShape(22.dp),
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Hearts + Room Code
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    repeat(6) { idx ->
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = null,
                            tint = if (idx < room.teamLives) MaterialTheme.colorScheme.primary else Color.LightGray,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(50)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (partnerOnline) Icons.Rounded.Wifi else Icons.Rounded.HourglassTop,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "${room.roomCode} • $timerText",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggleMute) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = if (isMuted) "Unmute" else "Mute",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onLeaveRoom,
                        modifier = Modifier.testTag("leave_room_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Leave room",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Dual Player Progress Bar
            val p1Prog = room.hostState.progress.toFloat().coerceIn(0f, 1f)
            val p2Prog = (room.guestState?.progress ?: 0.0).toFloat().coerceIn(0f, 1f)

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
            ) {
                val trackWidth = maxWidth - 20.dp
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    MaterialTheme.colorScheme.secondaryContainer
                                )
                            )
                        )
                )
                Icon(
                    imageVector = Icons.Rounded.Flag,
                    contentDescription = "Finish line",
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(18.dp)
                )
                // Player 1 Marker (Pink)
                Box(
                    modifier = Modifier
                        .offset(x = trackWidth * p1Prog)
                        .align(Alignment.CenterStart)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isHost) "1" else "G",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
                // Player 2 Marker (Purple)
                if (room.guestUid != null) {
                    Box(
                        modifier = Modifier
                            .offset(x = trackWidth * p2Prog)
                            .align(Alignment.CenterStart)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondary),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (!isHost) "2" else "B",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LobbyWaitingOverlay(
    room: Room,
    currentUserId: String,
    copiedNotice: Boolean,
    onCopyCode: () -> Unit,
    onToggleReady: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isHost = room.hostUid == currentUserId
    val iAmReady = if (isHost) room.hostReady else room.guestReady
    val hasGuest = room.guestUid != null

    Card(
        modifier = modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(16.dp),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Room Code",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                    )
                    Text(
                        text = room.roomCode,
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                OutlinedButton(
                    onClick = onCopyCode,
                    modifier = Modifier.testTag("copy_room_code_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (copiedNotice) "Copied!" else stringResource(R.string.copy_code))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PlayerStatusChip(
                    modifier = Modifier.weight(1f),
                    name = "مروارید",
                    roleLabel = "P1 • دختر صورتی",
                    isConnected = true,
                    isReady = room.hostReady
                )
                PlayerStatusChip(
                    modifier = Modifier.weight(1f),
                    name = if (hasGuest) "مهدی" else "منتظر مهدی...",
                    roleLabel = "P2 • پسر موفرفری",
                    isConnected = hasGuest,
                    isReady = room.guestReady
                )
            }

            Button(
                onClick = onToggleReady,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("ready_button"),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (iAmReady) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (iAmReady) stringResource(R.string.cancel_ready) else stringResource(R.string.ready_up),
                    style = MaterialTheme.typography.titleMedium
                )
            }

            Text(
                text = when {
                    !hasGuest -> "Share code ${room.roomCode} so your partner can join!"
                    room.hostReady && !room.guestReady -> "Waiting for ${room.guestName ?: "Player 2"} to tap Ready..."
                    !room.hostReady && room.guestReady -> "Waiting for ${room.hostName} to tap Ready..."
                    else -> "Both players tap Ready to start running together!"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PlayerStatusChip(
    name: String,
    roleLabel: String,
    isConnected: Boolean,
    isReady: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = if (isReady) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = roleLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = when {
                    !isConnected -> "Not joined yet"
                    isReady -> "Ready!"
                    else -> "Connected"
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (isReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
            )
        }
    }
}

@Composable
private fun TouchGameControls(
    onLeft: (Boolean) -> Unit,
    onRight: (Boolean) -> Unit,
    onJump: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            HoldTouchButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Move Left",
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                contentColor = MaterialTheme.colorScheme.primary,
                onPressChange = onLeft,
                modifier = Modifier.testTag("touch_left_button")
            )
            HoldTouchButton(
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = "Move Right",
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                contentColor = MaterialTheme.colorScheme.primary,
                onPressChange = onRight,
                modifier = Modifier.testTag("touch_right_button")
            )
        }

        HoldTouchButton(
            icon = Icons.Rounded.ArrowUpward,
            contentDescription = "Jump",
            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
            contentColor = Color.White,
            sizeDp = 76,
            onPressChange = { pressed -> if (pressed) onJump() },
            modifier = Modifier.testTag("touch_jump_button")
        )
    }
}

@Composable
private fun HoldTouchButton(
    icon: ImageVector,
    contentDescription: String,
    containerColor: Color,
    contentColor: Color,
    onPressChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    sizeDp: Int = 66
) {
    Surface(
        modifier = modifier
            .size(sizeDp.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onPressChange(true)
                    waitForUpOrCancellation()
                    onPressChange(false)
                }
            },
        shape = CircleShape,
        color = containerColor,
        shadowElevation = 6.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = contentColor,
                modifier = Modifier.size((sizeDp * 0.48f).dp)
            )
        }
    }
}

@Composable
private fun EndResultOverlay(
    room: Room,
    remainingSeconds: Int,
    onRestart: () -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isWin = room.status == "won"
    Card(
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .padding(24.dp),
        shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
    ) {
        Column(
            modifier = Modifier.padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = if (isWin) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(68.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isWin) Icons.Rounded.EmojiEvents else Icons.Rounded.SentimentDissatisfied,
                        contentDescription = null,
                        tint = if (isWin) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(38.dp)
                    )
                }
            }

            Text(
                text = if (isWin) "You Did It Together!" else "So Close!",
                style = MaterialTheme.typography.headlineMedium,
                color = if (isWin) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                textAlign = TextAlign.Center
            )

            Text(
                text = if (isWin) {
                    "${room.hostName} & ${room.guestName ?: "Partner"} crossed the rainbow finish arch with ${room.teamLives} hearts left!"
                } else {
                    if (remainingSeconds <= 0) "Time ran out — ready for a rematch?" else "Out of team hearts — try the course again together!"
                },
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
            )

            Button(
                onClick = onRestart,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("restart_game_button"),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.restart_run), style = MaterialTheme.typography.titleMedium)
            }

            OutlinedButton(
                onClick = onLeave,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(18.dp)
            ) {
                Text(stringResource(R.string.back_to_menu))
            }
        }
    }
}
