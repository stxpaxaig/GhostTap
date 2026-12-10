package com.ghosttap.core.intel

import android.content.Context
import android.media.AudioAttributes
import com.ghosttap.core.connection.ConnectionEngine
import com.ghosttap.core.connection.ConnectionState
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.net.InetAddress
import java.net.Inet4Address
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class KiwiSdrSessionStatus(
    val state: String = "DISCONNECTED",
    val receiverId: String? = null,
    val receiverName: String? = null,
    val endpoint: String? = null,
    val frequencyKhz: Double? = null,
    val frequencyLowKhz: Double? = null,
    val frequencyHighKhz: Double? = null,
    val mode: String? = null,
    val smeterDbm: Double? = null,
    val framesReceived: Long = 0L,
    val audioBytesReceived: Long = 0L,
    val error: String? = null,
    val reconnectAttempts: Int = 0
)

/** Live public KiwiSDR client; remote audio is not phone-local RF evidence. */
object KiwiSdrSessionManager {
    private const val AUDIO_RATE = 44_100
    private const val CONNECT_TIMEOUT_MS = 15_000L
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectMutex = Mutex()
    private val audioExecutor = Executors.newSingleThreadExecutor()
    private val mutableStatus = MutableStateFlow(KiwiSdrSessionStatus())
    val status: StateFlow<KiwiSdrSessionStatus> = mutableStatus.asStateFlow()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var audioTrack: AudioTrack? = null
    @Volatile private var keepAliveJob: Job? = null
    @Volatile private var pendingConnection: CompletableDeferred<Boolean>? = null
    @Volatile private var activeConnectionEngine: ConnectionEngine? = null
    @Volatile private var activeConnectionId: String? = null
    @Volatile private var reconnectJob: Job? = null
    @Volatile private var userRequestedDisconnect: Boolean = false
    @Volatile private var reconnectSuppressed: Boolean = false

    suspend fun connect(context: Context, receiver: KiwiSdrReceiver, frequencyKhz: Double, mode: String): Boolean {
        userRequestedDisconnect = false
        reconnectSuppressed = false
        reconnectJob?.cancel()
        reconnectJob = null
        return connectInternal(context.applicationContext, receiver, frequencyKhz, mode, reconnecting = false)
    }

    private suspend fun connectInternal(
        context: Context,
        receiver: KiwiSdrReceiver,
        frequencyKhz: Double,
        mode: String,
        reconnecting: Boolean
    ): Boolean = connectMutex.withLock {
        if (reconnecting) closeSocketForReconnect() else closeCurrent()
        require(receiver.available) { "The selected KiwiSDR was listed as full at the last directory refresh." }
        require(frequencyKhz in receiver.frequencyLowKhz..receiver.frequencyHighKhz) {
            "Frequency is outside the selected receiver's advertised range."
        }
        KiwiSdrProtocol.tuneCommand(frequencyKhz, mode)
        val endpointHost = URI(receiver.endpoint).host?.takeIf { it.isNotBlank() } ?: receiver.host
        val validatedAddresses = withContext(Dispatchers.IO) { resolvePublicHost(endpointHost) }
        val url = KiwiSdrProtocol.websocketUrl(receiver, System.currentTimeMillis().toString())
        val engine = ConnectionEngine.shared(context.applicationContext)
        val sessionId = "remote-kiwisdr:" + receiver.id
        engine.begin(
            sessionId,
            "REMOTE_KIWISDR_WEBSOCKET",
            (if (reconnecting) "Reconnecting to public KiwiSDR receiver " else "Opening public KiwiSDR receiver ") + receiver.name
        )
        activeConnectionEngine = engine
        activeConnectionId = sessionId
        val deferred = CompletableDeferred<Boolean>()
        pendingConnection = deferred
        mutableStatus.value = KiwiSdrSessionStatus(
            state = "CONNECTING", receiverId = receiver.id, receiverName = receiver.name,
            endpoint = url, frequencyKhz = frequencyKhz,
            frequencyLowKhz = receiver.frequencyLowKhz, frequencyHighKhz = receiver.frequencyHighKhz,
            mode = mode.lowercase(),
            reconnectAttempts = engine.get(sessionId)?.reconnectAttempts ?: 0
        )
        val request = Request.Builder().url(url).header("User-Agent", "GhostTap-Android/1.0 KiwiSDR client").build()
        val pinnedDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                if (!hostname.equals(endpointHost, ignoreCase = true)) {
                    throw UnknownHostException("Unexpected KiwiSDR host lookup.")
                }
                return validatedAddresses
            }
        }
        val pinnedDnsClient = client.newBuilder().dns(pinnedDns).build()
        socket = try {
            pinnedDnsClient.newWebSocket(
                request,
                listener(context.applicationContext, receiver, frequencyKhz, mode, deferred, engine, sessionId)
            )
        } catch (cancelled: CancellationException) {
            endConnection(engine, sessionId, "KiwiSDR connection attempt cancelled.")
            throw cancelled
        } catch (error: Exception) {
            endConnection(engine, sessionId, "Could not create KiwiSDR WebSocket: " + (error.message ?: "unknown error"))
            mutableStatus.update { it.copy(state = "ERROR", error = error.message ?: "Could not create KiwiSDR WebSocket.") }
            pendingConnection = null
            return@withLock false
        }
        val connected = try {
            withTimeoutOrNull(CONNECT_TIMEOUT_MS) { deferred.await() } ?: false
        } catch (cancelled: CancellationException) {
            socket?.cancel()
            socket = null
            pendingConnection = null
            releaseAudio()
            endConnection(engine, sessionId, "KiwiSDR connection attempt cancelled.")
            throw cancelled
        }
        if (!connected) {
            socket?.cancel()
            socket = null
            pendingConnection = null
            releaseAudio()
            endConnection(engine, sessionId, "KiwiSDR connection timed out before the session became live.")
            mutableStatus.update { it.copy(state = "ERROR", error = it.error ?: "KiwiSDR connection timed out.") }
        }
        connected
    }

    fun tune(frequencyKhz: Double, mode: String): Boolean {
        val current = mutableStatus.value
        if (current.state != "CONNECTED") return false
        if (frequencyKhz !in (current.frequencyLowKhz ?: return false)..(current.frequencyHighKhz ?: return false)) return false
        val ws = socket ?: return false
        val command = runCatching { KiwiSdrProtocol.tuneCommand(frequencyKhz, mode) }.getOrNull() ?: return false
        val sent = ws.send(command)
        if (sent) {
            activeConnectionId?.let { id -> activeConnectionEngine?.outbound(id) }
            mutableStatus.update { it.copy(frequencyKhz = frequencyKhz, mode = mode.lowercase(), error = null) }
        }
        return sent
    }

    suspend fun disconnect() {
        userRequestedDisconnect = true
        reconnectSuppressed = true
        reconnectJob?.cancel()
        reconnectJob = null
        connectMutex.withLock {
            closeCurrent()
            mutableStatus.value = KiwiSdrSessionStatus()
        }
    }

    private fun listener(
        context: Context,
        receiver: KiwiSdrReceiver,
        frequencyKhz: Double,
        mode: String,
        deferred: CompletableDeferred<Boolean>,
        engine: ConnectionEngine,
        sessionId: String
    ) = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (socket !== webSocket) { webSocket.close(1000, "Superseded session"); return }
            scope.launch {
                try {
                    if (socket !== webSocket) { webSocket.close(1000, "Superseded session"); return@launch }
                    val commands = KiwiSdrProtocol.initialCommands(frequencyKhz, mode)
                    if (!webSocket.send(commands.first())) throw IllegalStateException("KiwiSDR rejected the authentication handshake.")
                    delay(200)
                    if (socket !== webSocket) { webSocket.close(1000, "Superseded session"); return@launch }
                    commands.subList(1, commands.lastIndex).forEach { command ->
                        if (!webSocket.send(command)) throw IllegalStateException("KiwiSDR command send failed.")
                    }
                    val track = createAudioTrack()
                    audioTrack = track
                    track.play()
                    if (!webSocket.send(commands.last())) throw IllegalStateException("KiwiSDR audio stream request failed.")
                    engine.attachHandle(sessionId, webSocket)
                    engine.setCapabilities(sessionId, setOf("remote.audio.receive", "remote.receiver.tune", "session.disconnect"))
                    engine.connected(sessionId, "Public KiwiSDR WebSocket handshake and audio stream request completed.")
                    mutableStatus.update { it.copy(state = "CONNECTED", error = null) }
                    deferred.complete(true)
                    if (pendingConnection === deferred) pendingConnection = null
                    if (socket === webSocket) startKeepAlive(webSocket, engine, sessionId, context, receiver, frequencyKhz, mode)
                } catch (error: Throwable) {
                    endConnection(engine, sessionId, "KiwiSDR initialization failed: " + (error.message ?: "unknown error"))
                    mutableStatus.update { it.copy(state = "ERROR", error = error.message ?: "KiwiSDR initialization failed.") }
                    deferred.complete(false)
                    webSocket.close(1011, "Audio initialization failed")
                    releaseAudio()
                }
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (socket !== webSocket || bytes.size > 64 * 1024) return
            val frame = KiwiSdrProtocol.parseSndFrame(bytes.toByteArray()) ?: return
            engine.inbound(sessionId)
            val pcm = frame.pcm
            val track = audioTrack
            if (track != null && pcm.isNotEmpty()) {
                audioExecutor.execute {
                    runCatching { track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING) }
                        .onFailure { error ->
                            mutableStatus.update { it.copy(error = "KiwiSDR audio playback error: " + (error.message ?: "unknown")) }
                        }
                }
            }
            mutableStatus.update {
                it.copy(
                    smeterDbm = frame.smeterDbm,
                    framesReceived = it.framesReceived + 1,
                    audioBytesReceived = it.audioBytesReceived + pcm.size
                )
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (socket !== webSocket) return
            val lower = text.lowercase()
            if (lower.contains("too many users") || lower.contains("server full") || lower.contains("badp")) {
                reconnectSuppressed = true
                engine.healthCheck(sessionId, false, "Remote KiwiSDR rejected the session: " + text.take(180))
                engine.releaseHandle(sessionId)
                mutableStatus.update { it.copy(state = "ERROR", error = text.take(240)) }
                deferred.complete(false)
                webSocket.close(1013, "Receiver unavailable")
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            if (socket !== webSocket) return
            webSocket.close(code, reason)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (socket !== webSocket) return
            finishSocket(
                context, receiver, frequencyKhz, mode, webSocket, deferred, engine, sessionId,
                reason.ifBlank { "Remote KiwiSDR closed the WebSocket session." }, failed = false
            )
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (socket !== webSocket) return
            finishSocket(
                context, receiver, frequencyKhz, mode, webSocket, deferred, engine, sessionId,
                "KiwiSDR WebSocket failed: " + (t.message ?: "unknown error"), failed = true
            )
        }
    }

    private fun finishSocket(
        context: Context,
        receiver: KiwiSdrReceiver,
        frequencyKhz: Double,
        mode: String,
        webSocket: WebSocket,
        deferred: CompletableDeferred<Boolean>,
        engine: ConnectionEngine,
        sessionId: String,
        reason: String,
        failed: Boolean
    ) {
        if (socket === webSocket) socket = null
        releaseAudio()
        keepAliveJob?.cancel()
        val previousState = engine.get(sessionId)?.state
        val wasEstablished = previousState == ConnectionState.CONNECTED || previousState == ConnectionState.DEGRADED
        if (wasEstablished && !userRequestedDisconnect && !reconnectSuppressed) {
            scheduleReconnect(context, receiver, frequencyKhz, mode, engine, sessionId, reason)
        } else {
            endConnection(engine, sessionId, reason)
            mutableStatus.update {
                it.copy(
                    state = if (userRequestedDisconnect) "DISCONNECTED" else if (failed || reconnectSuppressed) "ERROR" else "DISCONNECTED",
                    error = reason.takeIf { message -> message.isNotBlank() && (failed || reconnectSuppressed) },
                    reconnectAttempts = engine.get(sessionId)?.reconnectAttempts ?: it.reconnectAttempts
                )
            }
        }
        deferred.complete(false)
        if (pendingConnection === deferred) pendingConnection = null
    }

    private fun scheduleReconnect(
        context: Context,
        receiver: KiwiSdrReceiver,
        frequencyKhz: Double,
        mode: String,
        engine: ConnectionEngine,
        sessionId: String,
        reason: String
    ) {
        keepAliveJob?.cancel()
        keepAliveJob = null
        val brokenSocket = socket
        socket = null
        brokenSocket?.cancel()
        releaseAudio()

        if (userRequestedDisconnect || reconnectSuppressed) {
            endConnection(engine, sessionId, reason)
            mutableStatus.update {
                it.copy(
                    state = if (userRequestedDisconnect) "DISCONNECTED" else "ERROR",
                    error = reason.takeIf { message -> message.isNotBlank() && reconnectSuppressed }
                )
            }
            return
        }
        if (reconnectJob?.isCompleted == false) return

        engine.reconnecting(sessionId, "Remote KiwiSDR connection lost: " + reason.take(160))
        engine.releaseHandle(sessionId)
        val attempts = engine.get(sessionId)?.reconnectAttempts ?: 1
        mutableStatus.update {
            it.copy(state = "RECONNECTING", error = reason.take(180), reconnectAttempts = attempts)
        }
        val appContext = context.applicationContext
        val reconnectTask = scope.launch(start = CoroutineStart.LAZY) {
            val thisJob = currentCoroutineContext()[Job]
            try {
                for (attempt in 1..KiwiSdrReconnectPolicy.MAX_ATTEMPTS) {
                    if (userRequestedDisconnect || reconnectSuppressed) break
                    delay(KiwiSdrReconnectPolicy.delayForAttempt(attempt) ?: break)
                    if (userRequestedDisconnect || reconnectSuppressed) break
                    val connected = try {
                        connectInternal(appContext, receiver, frequencyKhz, mode, reconnecting = true)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        false
                    }
                    if (connected) return@launch
                    if (attempt < KiwiSdrReconnectPolicy.MAX_ATTEMPTS &&
                        !userRequestedDisconnect && !reconnectSuppressed
                    ) {
                        engine.reconnecting(sessionId, "Reconnect attempt $attempt failed; retrying.")
                        val count = engine.get(sessionId)?.reconnectAttempts ?: attempt
                        mutableStatus.update {
                            it.copy(
                                state = "RECONNECTING",
                                error = "Reconnect attempt $attempt failed; retrying.",
                                reconnectAttempts = count
                            )
                        }
                    }
                }
                if (!userRequestedDisconnect && !reconnectSuppressed) {
                    val detail = "Automatic reconnect exhausted after ${KiwiSdrReconnectPolicy.MAX_ATTEMPTS} attempts."
                    endConnection(engine, sessionId, detail)
                    mutableStatus.update {
                        it.copy(
                            state = "ERROR",
                            error = detail,
                            reconnectAttempts = engine.get(sessionId)?.reconnectAttempts ?: it.reconnectAttempts
                        )
                    }
                } else if (userRequestedDisconnect) {
                    endConnection(engine, sessionId, "User disconnected during reconnect.")
                    mutableStatus.update { it.copy(state = "DISCONNECTED", error = null) }
                } else {
                    endConnection(engine, sessionId, "Remote KiwiSDR rejected reconnect.")
                    mutableStatus.update { it.copy(state = "ERROR", error = "Remote KiwiSDR rejected reconnect.") }
                }
            } finally {
                if (reconnectJob === thisJob) reconnectJob = null
            }
        }
        reconnectJob = reconnectTask
        reconnectTask.start()
    }

    private fun closeSocketForReconnect() {
        keepAliveJob?.cancel()
        keepAliveJob = null
        val current = socket
        socket = null
        current?.cancel()
        releaseAudio()
        pendingConnection?.complete(false)
        pendingConnection = null
    }

    private fun startKeepAlive(
        webSocket: WebSocket,
        engine: ConnectionEngine,
        sessionId: String,
        context: Context,
        receiver: KiwiSdrReceiver,
        frequencyKhz: Double,
        mode: String
    ) {
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (true) {
                delay(5_000)
                if (socket !== webSocket) break
                if (!webSocket.send("SET keepalive")) {
                    engine.healthCheck(sessionId, false, "Remote KiwiSDR keepalive send failed.")
                    scheduleReconnect(context, receiver, frequencyKhz, mode, engine, sessionId, "KiwiSDR keepalive send failed.")
                    break
                }
                engine.outbound(sessionId)
            }
        }
    }

    private fun createAudioTrack(): AudioTrack {
        val minimum = AudioTrack.getMinBufferSize(
            AUDIO_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        require(minimum > 0) { "Android could not initialize 44.1 kHz PCM audio output." }
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(AUDIO_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setBufferSizeInBytes(maxOf(minimum * 2, 8192))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun closeCurrent() {
        reconnectJob?.cancel()
        reconnectJob = null
        keepAliveJob?.cancel()
        keepAliveJob = null
        activeConnectionId?.let { id ->
            activeConnectionEngine?.let { engine ->
                endConnection(engine, id, "Remote KiwiSDR session closed by Ghost Tap.")
            }
        }
        socket?.close(1000, "Ghost Tap disconnect")
        socket = null
        releaseAudio()
        pendingConnection?.complete(false)
        pendingConnection = null
    }

    private fun endConnection(engine: ConnectionEngine, sessionId: String, detail: String) {
        engine.disconnected(sessionId, detail)
        if (activeConnectionId == sessionId) {
            activeConnectionEngine = null
            activeConnectionId = null
        }
    }

    private fun releaseAudio() {
        val track = audioTrack
        audioTrack = null
        if (track != null) {
            audioExecutor.execute {
                runCatching { if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause() }
                runCatching { track.flush() }
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
    }

    private fun resolvePublicHost(host: String): List<InetAddress> {
        require(host.isNotBlank() && !host.equals("localhost", true)) { "KiwiSDR host is invalid." }
        val addresses = InetAddress.getAllByName(host).toList()
        require(addresses.isNotEmpty() && addresses.all(::isPublicAddress)) {
            "KiwiSDR directory entry resolved to a private, local or reserved network address."
        }
        return addresses
    }

    private fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress
        ) return false
        val bytes = address.address.map { it.toInt() and 0xff }
        if (address is Inet4Address) {
            val a = bytes[0]
            val b = bytes[1]
            if (a == 0 || a == 10 || a == 127 || a >= 224) return false
            if (a == 169 && b == 254) return false
            if (a == 172 && b in 16..31) return false
            if (a == 192 && (b == 0 || b == 2 || b == 168)) return false
            if (a == 100 && b in 64..127) return false
            if (a == 198 && (b in 18..19 || b == 51 && bytes[2] == 100)) return false
            if (a == 203 && b == 0 && bytes[2] == 113) return false
        } else if (bytes.size == 16) {
            if ((bytes[0] and 0xfe) == 0xfc) return false
            if (bytes[0] == 0xfe && (bytes[1] and 0xc0) == 0x80) return false
            if (bytes[0] == 0x20 && bytes[1] == 0x01 && bytes[2] == 0x0d && bytes[3] == 0xb8) return false
        }
        return true
    }
}
