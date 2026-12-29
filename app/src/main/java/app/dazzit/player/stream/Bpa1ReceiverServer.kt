package app.dazzit.player.stream

import android.content.Context
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.ParcelFileDescriptor
import app.dazzit.player.core.AudioFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

enum class Bpa1TransportMode(val label: String) {
    IDLE("Idle"),
    DACIT_TCP("DACIt TCP"), DACIT_UDP("DACIt UDP"), DACIT_BT("DACIt Bluetooth"),
    LAN_TCP("Wi-Fi / LAN (BPA1)"),
    USB_AOA("USB AOA"),
}

enum class Bpa1ConnectionState(val label: String) {
    STOPPED("Off"),
    LISTENING("Listening"),
    AUTHENTICATING("Authenticating"),
    CONNECTED("Peer Connected"),
    RECEIVING("Receiving PCM"),
    PAUSED("Paused"),
    ERROR("Error"),
}

data class Bpa1IncomingTrack(
    val title: String,
    val artist: String,
    val album: String,
    val format: AudioFormat,
    val durationMs: Long,
    val startingSequence: UInt,
)

data class Bpa1ReceiverSnapshot(
    val listening: Boolean = false,
    val controlPort: Int = 0,
    val audioPort: Int = 0,
    val pairingToken: String = "",
    val deviceName: String = "Dazz It!",
    val localAddresses: List<String> = emptyList(),
    val pairingUri: String = "",
    val connectedPeerName: String? = null,
    val transportMode: Bpa1TransportMode = Bpa1TransportMode.IDLE,
    val connectionState: Bpa1ConnectionState = Bpa1ConnectionState.STOPPED,
    val incomingTrack: Bpa1IncomingTrack? = null,
    val framesReceived: Long = 0L,
    val bytesReceived: Long = 0L,
    val mdnsRegistered: Boolean = false,
    val usbAccessoryAttached: Boolean = false,
    val usbAccessoryLabel: String? = null,
    val lastError: String? = null,
)

/**
 * Receiver server for BPA1 v1 (`BRIEF.md` section 7):
 * - Control TCP channel (`Hello`/`HelloAck` token auth, `TrackStart`, `TrackEnd`,
 *   `Pause`, `Resume`, `Flush`, `Stop`, `BufferReport` backpressure, `Error`)
 * - Audio TCP channel (16-byte BPA1 header + native LE PCM payload)
 * - mDNS (`_dazzit-bpa1._tcp.`) discovery advertisement while listening
 * - USB Accessory (AOA) `ParcelFileDescriptor` endpoint reader
 */
class Bpa1ReceiverServer(
    private val context: Context?,
    private val listener: Listener,
    private val deviceDisplayName: String = defaultDeviceName(),
    private val bindAddress: InetAddress? = null,
) {
    interface Listener {
        fun onTrackStart(track: Bpa1IncomingTrack, peerName: String, transport: Bpa1TransportMode)
        fun onPacket(bytes: ByteArray, header: Bpa1Protocol.Bpa1Header) {
            onAudioFrame(bytes, Bpa1Protocol.decodeAudioFrame(bytes))
        }
        fun onAudioFrame(rawFrameBytes: ByteArray, decoded: Bpa1Protocol.DecodedAudioFrame) = Unit
        fun onTrackEnd()
        fun awaitDrain(): Boolean = true
        fun onPause()
        fun onResume()
        fun onFlush()
        fun onStop()
        fun onPeerDisconnected(reason: String?)
        fun queryBufferReport(): Bpa1Protocol.ControlMessage.BufferReport?
    }

    private val _snapshot = MutableStateFlow(
        Bpa1ReceiverSnapshot(
            pairingToken = Bpa1Protocol.generatePairingToken(),
            deviceName = deviceDisplayName,
        ),
    )
    val snapshot: StateFlow<Bpa1ReceiverSnapshot> = _snapshot.asStateFlow()

    private val running = AtomicBoolean(false)
    private val peerAuthenticated = AtomicBoolean(false)
    private val activePeerAddress = AtomicReference<InetAddress?>(null)
    @Volatile private var packetCredit = false
    private val controlWriteLock = Any()
    private val sessionLock = Any()
    private var activeSessionId = 0L
    private val unauthControlSlots = Semaphore(MAX_CONCURRENT_UNAUTH_CONTROL)
    private val trackedSockets = CopyOnWriteArraySet<Socket>()
    private val authLockout = AuthLockoutTracker(
        maxFailures = MAX_FAILED_AUTH_ATTEMPTS,
        cooldownNanos = AUTH_COOLDOWN_NANOS,
    )

    @Volatile private var controlServer: ServerSocket? = null
    @Volatile private var audioServer: ServerSocket? = null
    @Volatile private var activeControlSocket: Socket? = null
    @Volatile private var activeControlOut: OutputStream? = null
    @Volatile private var activeAudioSocket: Socket? = null
    @Volatile private var aoaPfd: ParcelFileDescriptor? = null

    private var controlAcceptThread: Thread? = null
    private var audioAcceptThread: Thread? = null
    private var telemetryThread: Thread? = null
    private var aoaThread: Thread? = null

    @Volatile private var nsdRegistrationListener: NsdManager.RegistrationListener? = null
    @Volatile private var multicastLock: WifiManager.MulticastLock? = null

    fun start(requestedControlPort: Int = 0, requestedAudioPort: Int = 0): Boolean {
        if (running.get()) return true
        val token = _snapshot.value.pairingToken.ifBlank { Bpa1Protocol.generatePairingToken() }
        return try {
            // Wildcard bind (bindAddress == null) is intentional so USB tethering, hotspot, and Ethernet peers stay reachable.
            val ctrl = ServerSocket(requestedControlPort, 4, bindAddress)
            val aud = try {
                ServerSocket(requestedAudioPort, 4, bindAddress)
            } catch (e: Exception) {
                runCatching { ctrl.close() }
                throw e
            }
            controlServer = ctrl
            audioServer = aud
            running.set(true)

            val addresses = discoverLocalIpv4Addresses()
            val primaryHost = addresses.firstOrNull() ?: "127.0.0.1"
            val cPort = ctrl.localPort
            val aPort = aud.localPort
            val uri = Bpa1Protocol.buildPairingUri(primaryHost, cPort, token, deviceDisplayName)

            _snapshot.update {
                it.copy(
                    listening = true,
                    controlPort = cPort,
                    audioPort = aPort,
                    pairingToken = token,
                    localAddresses = addresses,
                    pairingUri = uri,
                    connectionState = Bpa1ConnectionState.LISTENING,
                    lastError = null,
                )
            }

            acquireMulticastAndRegisterMdns(cPort, aPort)
            refreshAttachedUsbAccessory()

            controlAcceptThread = Thread({ acceptControlLoop(ctrl) }, "Bpa1ControlAccept").apply {
                isDaemon = true
                start()
            }
            audioAcceptThread = Thread({ acceptAudioLoop(aud) }, "Bpa1AudioAccept").apply {
                isDaemon = true
                start()
            }
            telemetryThread = Thread({ telemetryLoop() }, "Bpa1Telemetry").apply {
                isDaemon = true
                start()
            }
            true
        } catch (e: Exception) {
            running.set(false)
            _snapshot.update {
                it.copy(
                    listening = false,
                    connectionState = Bpa1ConnectionState.ERROR,
                    lastError = e.message ?: "Unable to start BPA1 listener",
                )
            }
            false
        }
    }

    fun stop() {
        if (!running.getAndSet(false) && controlServer == null && audioServer == null) {
            return
        }
        unregisterMdnsAndReleaseLock()
        disconnectActivePeerInternal(notifyListener = false, reason = null)
        trackedSockets.forEach { runCatching { it.close() } }
        trackedSockets.clear()
        authLockout.clear()
        detachUsbAccessory()
        runCatching { controlServer?.close() }
        runCatching { audioServer?.close() }
        controlServer = null
        audioServer = null
        controlAcceptThread?.join(350)
        audioAcceptThread?.join(350)
        telemetryThread?.join(350)
        controlAcceptThread = null
        audioAcceptThread = null
        telemetryThread = null
        _snapshot.update {
            it.copy(
                listening = false,
                controlPort = 0,
                audioPort = 0,
                pairingUri = "",
                connectedPeerName = null,
                transportMode = Bpa1TransportMode.IDLE,
                connectionState = Bpa1ConnectionState.STOPPED,
                incomingTrack = null,
                mdnsRegistered = false,
            )
        }
    }

    fun rotatePairingToken(): String {
        val next = Bpa1Protocol.generatePairingToken()
        authLockout.clear()
        _snapshot.update { cur ->
            val host = cur.localAddresses.firstOrNull() ?: "127.0.0.1"
            val nextUri = if (cur.listening && cur.controlPort > 0) {
                Bpa1Protocol.buildPairingUri(host, cur.controlPort, next, cur.deviceName)
            } else {
                ""
            }
            cur.copy(pairingToken = next, pairingUri = nextUri)
        }
        return next
    }

    fun setPairingTokenForTesting(token: String) {
        _snapshot.update { cur ->
            val host = cur.localAddresses.firstOrNull() ?: "127.0.0.1"
            val nextUri = if (cur.listening && cur.controlPort > 0) {
                Bpa1Protocol.buildPairingUri(host, cur.controlPort, token, cur.deviceName)
            } else {
                ""
            }
            cur.copy(pairingToken = token, pairingUri = nextUri)
        }
    }

    fun disconnectPeer(reason: String = "Disconnected by user") {
        disconnectActivePeerInternal(notifyListener = true, reason = reason)
    }

    fun refreshNetworkAndAccessories(): Bpa1ReceiverSnapshot {
        val addresses = discoverLocalIpv4Addresses()
        _snapshot.update { cur ->
            val host = addresses.firstOrNull() ?: "127.0.0.1"
            val nextUri = if (cur.listening && cur.controlPort > 0) {
                Bpa1Protocol.buildPairingUri(host, cur.controlPort, cur.pairingToken, cur.deviceName)
            } else {
                ""
            }
            cur.copy(localAddresses = addresses, pairingUri = nextUri)
        }
        refreshAttachedUsbAccessory()
        return _snapshot.value
    }

    fun refreshAttachedUsbAccessory(): UsbAccessory? {
        val ctx = context ?: return null
        val manager = runCatching { ctx.getSystemService(UsbManager::class.java) }.getOrNull() ?: return null
        val list = runCatching { manager.accessoryList }.getOrNull()
        val accessory = list?.firstOrNull()
        val label = accessory?.let { acc ->
            listOfNotNull(acc.manufacturer?.takeIf { it.isNotBlank() }, acc.model?.takeIf { it.isNotBlank() })
                .joinToString(" ")
                .ifBlank { "USB Audio Peer" }
        }
        _snapshot.update {
            it.copy(
                usbAccessoryAttached = accessory != null,
                usbAccessoryLabel = label,
            )
        }
        return accessory
    }

    fun attachUsbAccessoryIfPermitted(): Boolean {
        val ctx = context ?: return false
        val manager = runCatching { ctx.getSystemService(UsbManager::class.java) }.getOrNull() ?: return false
        val accessory = refreshAttachedUsbAccessory() ?: return false
        if (!runCatching { manager.hasPermission(accessory) }.getOrDefault(false)) {
            _snapshot.update { it.copy(lastError = "USB Accessory permission not granted") }
            return false
        }
        val pfd = runCatching { manager.openAccessory(accessory) }.getOrNull()
        if (pfd == null) {
            _snapshot.update { it.copy(lastError = "Could not open USB Accessory stream") }
            return false
        }
        val label = _snapshot.value.usbAccessoryLabel ?: "USB AOA Peer"
        return attachUsbAccessoryParcelFd(pfd, label)
    }

    fun attachUsbAccessoryParcelFd(pfd: ParcelFileDescriptor, accessoryLabel: String): Boolean {
        detachUsbAccessory()
        aoaPfd = pfd
        aoaThread = Thread({
            handleMultiplexedAoaStream(pfd, accessoryLabel)
        }, "Bpa1AoaReader").apply {
            isDaemon = true
            start()
        }
        return true
    }

    fun detachUsbAccessory() {
        runCatching { aoaPfd?.close() }
        aoaPfd = null
        aoaThread?.join(250)
        aoaThread = null
    }

    fun sendBufferReportNow(): Boolean {
        if (packetCredit) return false
        val out = activeControlOut ?: return false
        val report = listener.queryBufferReport() ?: return false
        return writeControlMessage(out, report)
    }

    private fun acceptControlLoop(server: ServerSocket) {
        while (running.get() && !server.isClosed) {
            val socket = try {
                server.accept()
            } catch (_: IOException) {
                break
            }
            if (!running.get() || !unauthControlSlots.tryAcquire()) {
                runCatching { socket.close() }
                continue
            }
            trackedSockets.add(socket)
            Thread({ handleControlConnection(socket) }, "Bpa1ControlConn").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun handleControlConnection(socket: Socket) {
        var slotHeld = true
        fun releaseSlot() {
            if (slotHeld) {
                slotHeld = false
                unauthControlSlots.release()
            }
        }
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            val addrKey = socket.inetAddress?.hostAddress.orEmpty()
            val isActivePeer = synchronized(sessionLock) {
                peerAuthenticated.get() && activePeerAddress.get() == socket.inetAddress
            }
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val first = Bpa1Protocol.ControlMessage.readFramed(input)
            if (first !is Bpa1Protocol.ControlMessage.Hello) {
                writeControlMessage(
                    output,
                    Bpa1Protocol.ControlMessage.HelloAck(
                        accepted = false,
                        deviceName = deviceDisplayName,
                        audioPort = 0,
                        reason = "Expected Hello handshake",
                    ),
                )
                socket.close()
                return
            }

            if (!isActivePeer && authLockout.isLockedOut(addrKey, System.nanoTime())) {
                writeControlMessage(
                    output,
                    Bpa1Protocol.ControlMessage.HelloAck(
                        accepted = false,
                        deviceName = deviceDisplayName,
                        audioPort = 0,
                        reason = "Too many failed attempts",
                    ),
                )
                socket.close()
                return
            }

            val expectedToken = _snapshot.value.pairingToken
            if (first.version != Bpa1Protocol.PROTOCOL_VERSION) {
                writeControlMessage(
                    output,
                    Bpa1Protocol.ControlMessage.HelloAck(
                        accepted = false,
                        deviceName = deviceDisplayName,
                        audioPort = 0,
                        reason = "Unsupported BPA1 version ${first.version}",
                    ),
                )
                socket.close()
                return
            }
            if (expectedToken.isEmpty() || !constantTimeEquals(first.pairingToken, expectedToken)) {
                if (!isActivePeer) {
                    authLockout.recordFailure(addrKey, System.nanoTime())
                }
                writeControlMessage(
                    output,
                    Bpa1Protocol.ControlMessage.HelloAck(
                        accepted = false,
                        deviceName = deviceDisplayName,
                        audioPort = 0,
                        reason = "Invalid pairing token",
                    ),
                )
                _snapshot.update { it.copy(lastError = "Rejected peer ${first.peerName}: bad pairing token") }
                socket.close()
                return
            }

            authLockout.recordSuccess(addrKey)
            socket.soTimeout = 0
            val peerName = first.peerName.ifBlank { socket.inetAddress?.hostAddress ?: "LAN Peer" }
            synchronized(sessionLock) {
                detachUsbAccessory()
                disconnectActivePeerInternal(notifyListener = false, reason = null, detachAoa = false)
                activeSessionId++
                activeControlSocket = socket
                packetCredit = first.capabilities and Bpa1Protocol.CAPABILITY_PACKET_CREDIT != 0
                activeControlOut = output
                activePeerAddress.set(socket.inetAddress)
                peerAuthenticated.set(true)
            }
            releaseSlot()

            val audioPortNow = audioServer?.localPort ?: 0
            writeControlMessage(
                output,
                Bpa1Protocol.ControlMessage.HelloAck(
                    version = Bpa1Protocol.PROTOCOL_VERSION,
                    accepted = true,
                    deviceName = deviceDisplayName,
                    audioPort = audioPortNow,
                    capabilities = negotiatedCapabilities() or
                        (first.capabilities and Bpa1Protocol.CAPABILITY_WINDOW),
                    reason = "",
                ),
            )

            _snapshot.update {
                it.copy(
                    connectedPeerName = peerName,
                    transportMode = Bpa1TransportMode.LAN_TCP,
                    connectionState = Bpa1ConnectionState.CONNECTED,
                    lastError = null,
                )
            }

            while (running.get() && !socket.isClosed) {
                val msg = try {
                    Bpa1Protocol.ControlMessage.readFramed(input)
                } catch (_: EOFException) {
                    null
                }
                if (msg == null) break
                dispatchControlMessage(
                    msg = msg,
                    peerName = peerName,
                    transport = Bpa1TransportMode.LAN_TCP,
                    replyOut = output,
                )
            }
        } catch (e: Exception) {
            if (running.get()) {
                _snapshot.update { it.copy(lastError = e.message ?: "Control link closed") }
            }
        } finally {
            releaseSlot()
            trackedSockets.remove(socket)
            synchronized(sessionLock) {
                if (activeControlSocket === socket) {
                    disconnectActivePeerInternal(notifyListener = true, reason = "Peer control closed", detachAoa = false)
                } else {
                    runCatching { socket.close() }
                }
            }
        }
    }

    private fun acceptAudioLoop(server: ServerSocket) {
        while (running.get() && !server.isClosed) {
            val socket = try {
                server.accept()
            } catch (_: IOException) {
                break
            }
            val session = synchronized(sessionLock) {
                val expectedAddr = activePeerAddress.get()
                val sessionControl = activeControlSocket
                val ok = running.get() &&
                    peerAuthenticated.get() &&
                    _snapshot.value.transportMode == Bpa1TransportMode.LAN_TCP &&
                    expectedAddr != null &&
                    sessionControl != null &&
                    socket.inetAddress == expectedAddr
                if (!ok) {
                    null
                } else {
                    runCatching { activeAudioSocket?.close() }
                    activeAudioSocket = socket
                    trackedSockets.add(socket)
                    sessionControl to activeSessionId
                }
            }
            if (session == null) {
                runCatching { socket.close() }
                continue
            }
            val (sessionControl, sessionId) = session
            Thread({ readAudioSocket(socket, sessionControl, sessionId) }, "Bpa1AudioReader").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun readAudioSocket(socket: Socket, sessionControl: Socket, sessionId: Long) {
        try {
            val control = synchronized(sessionLock) {
                if (activeSessionId != sessionId || activeControlSocket !== sessionControl) return
                activeControlOut
            } ?: return
            socket.tcpNoDelay = true
            val dataIn = DataInputStream(BufferedInputStream(socket.getInputStream(), 32 * 1024))
            val hdrBuf = ByteArray(Bpa1Protocol.HEADER_BYTES)
            while (running.get() && !socket.isClosed && peerAuthenticated.get()) {
                try {
                    dataIn.readFully(hdrBuf)
                } catch (_: EOFException) {
                    break
                }
                val hdr = Bpa1Protocol.Bpa1Header.decode(hdrBuf, 0)
                val fullFrame = ByteArray(Bpa1Protocol.HEADER_BYTES + hdr.payloadBytes)
                System.arraycopy(hdrBuf, 0, fullFrame, 0, Bpa1Protocol.HEADER_BYTES)
                if (hdr.payloadBytes > 0) {
                    dataIn.readFully(fullFrame, Bpa1Protocol.HEADER_BYTES, hdr.payloadBytes)
                }

                val sameSession = synchronized(sessionLock) {
                    activeSessionId == sessionId &&
                        activeControlSocket === sessionControl &&
                        activeControlOut === control &&
                        activeAudioSocket === socket
                }
                if (!sameSession) break
                listener.onPacket(fullFrame, hdr)
                acknowledgePacket(control)
                _snapshot.update {
                    it.copy(
                        framesReceived = it.framesReceived + 1L,
                        bytesReceived = it.bytesReceived + fullFrame.size.toLong(),
                        connectionState = if (it.connectionState == Bpa1ConnectionState.PAUSED) {
                            Bpa1ConnectionState.PAUSED
                        } else {
                            Bpa1ConnectionState.RECEIVING
                        },
                    )
                }
            }
        } catch (e: Exception) {
            if (running.get() && peerAuthenticated.get()) {
                _snapshot.update { it.copy(lastError = e.message ?: "Audio stream interrupted") }
            }
        } finally {
            trackedSockets.remove(socket)
            runCatching { socket.close() }
            synchronized(sessionLock) {
                if (activeAudioSocket === socket) {
                    activeAudioSocket = null
                }
            }
        }
    }

    private fun handleMultiplexedAoaStream(pfd: ParcelFileDescriptor, accessoryLabel: String) {
        try {
            val input = BufferedInputStream(FileInputStream(pfd.fileDescriptor), 32 * 1024)
            val output = FileOutputStream(pfd.fileDescriptor)
            processMultiplexedStream(
                input = input,
                output = output,
                accessoryLabel = accessoryLabel,
                isActive = { aoaPfd === pfd },
                cleanupOnExit = false,
            )
        } catch (e: Exception) {
            if (aoaPfd === pfd) {
                _snapshot.update { it.copy(lastError = e.message ?: "USB AOA disconnected") }
            }
        } finally {
            synchronized(sessionLock) {
                if (aoaPfd === pfd) {
                    disconnectActivePeerInternal(notifyListener = true, reason = "USB AOA closed", detachAoa = true)
                }
            }
            runCatching { pfd.close() }
        }
    }

    internal fun processMultiplexedStream(
        input: InputStream,
        output: OutputStream,
        accessoryLabel: String,
        isActive: () -> Boolean = { true },
        cleanupOnExit: Boolean = true,
    ) {
        synchronized(sessionLock) {
            disconnectActivePeerInternal(notifyListener = false, reason = null, detachAoa = false)
            peerAuthenticated.set(false)
        }
        var aoaAuthenticated = false
        var peerName = accessoryLabel
        _snapshot.update {
            it.copy(
                connectedPeerName = peerName,
                transportMode = Bpa1TransportMode.USB_AOA,
                connectionState = Bpa1ConnectionState.AUTHENTICATING,
                lastError = null,
            )
        }
        val buffered = if (input is BufferedInputStream) input else BufferedInputStream(input, 32 * 1024)
        val dataIn = DataInputStream(buffered)
        try {
            while (isActive()) {
                val b0 = buffered.read()
                if (b0 < 0) break
                val b1 = buffered.read()
                if (b1 < 0) throw EOFException("Truncated AOA frame header")
                val b2 = buffered.read()
                if (b2 < 0) throw EOFException("Truncated AOA frame header")

                // Audio frames start with 4-byte "BPA1" (`0x42 0x50 0x41 0x31`), whereas valid
                // control frames start with [lenLo, lenHi, typeId in 0x01..0x0A] (never 0x41 'A').
                if (b0 == 'B'.code && b1 == 'P'.code && b2 == 'A'.code) {
                    val b3 = buffered.read()
                    if (b3 < 0) throw EOFException("Truncated AOA BPA1 magic")
                    if (b3 != '1'.code) {
                        throw IOException("Invalid AOA BPA1 magic byte: $b3")
                    }
                    val hdrRest = ByteArray(Bpa1Protocol.HEADER_BYTES - 4)
                    dataIn.readFully(hdrRest)
                    val hdrBuf = ByteArray(Bpa1Protocol.HEADER_BYTES)
                    hdrBuf[0] = b0.toByte()
                    hdrBuf[1] = b1.toByte()
                    hdrBuf[2] = b2.toByte()
                    hdrBuf[3] = b3.toByte()
                    System.arraycopy(hdrRest, 0, hdrBuf, 4, hdrRest.size)
                    val hdr = Bpa1Protocol.Bpa1Header.decode(hdrBuf, 0)
                    val fullFrame = ByteArray(Bpa1Protocol.HEADER_BYTES + hdr.payloadBytes)
                    System.arraycopy(hdrBuf, 0, fullFrame, 0, Bpa1Protocol.HEADER_BYTES)
                    if (hdr.payloadBytes > 0) {
                        dataIn.readFully(fullFrame, Bpa1Protocol.HEADER_BYTES, hdr.payloadBytes)
                    }
                    if (!aoaAuthenticated) {
                        writeControlMessage(
                            output,
                            Bpa1Protocol.ControlMessage.Error("Expected Hello handshake before audio"),
                        )
                        break
                    }

                    listener.onPacket(fullFrame, hdr)
                    acknowledgePacket(output)
                    _snapshot.update {
                        it.copy(
                            framesReceived = it.framesReceived + 1L,
                            bytesReceived = it.bytesReceived + fullFrame.size.toLong(),
                            connectionState = if (it.connectionState == Bpa1ConnectionState.PAUSED) {
                                Bpa1ConnectionState.PAUSED
                            } else {
                                Bpa1ConnectionState.RECEIVING
                            },
                        )
                    }
                } else {
                    val declared = (b0 and 0xFF) or ((b1 and 0xFF) shl 8)
                    if (declared !in 1..Bpa1Protocol.MAX_CONTROL_FRAME_BYTES) {
                        throw IOException("Invalid AOA control frame size: $declared")
                    }
                    val body = ByteArray(declared)
                    body[0] = b2.toByte()
                    if (declared > 1) {
                        dataIn.readFully(body, 1, declared - 1)
                    }
                    val msg = Bpa1Protocol.ControlMessage.decodePayload(body, 0, body.size)
                    if (msg is Bpa1Protocol.ControlMessage.Hello) {
                        peerName = msg.peerName.ifBlank { accessoryLabel }
                        val versionOk = msg.version == Bpa1Protocol.PROTOCOL_VERSION
                        val tokenOk = msg.pairingToken.isEmpty() || constantTimeEquals(msg.pairingToken, _snapshot.value.pairingToken)
                        val ok = versionOk && tokenOk
                        val reason = when {
                            !versionOk -> "Unsupported BPA1 version ${msg.version}"
                            !tokenOk -> "Invalid pairing token"
                            else -> ""
                        }
                        if (ok) {
                            synchronized(sessionLock) {
                                packetCredit = msg.capabilities and Bpa1Protocol.CAPABILITY_PACKET_CREDIT != 0
                                activeControlOut = output
                                peerAuthenticated.set(true)
                            }
                            aoaAuthenticated = true
                            _snapshot.update {
                                it.copy(
                                    connectedPeerName = peerName,
                                    transportMode = Bpa1TransportMode.USB_AOA,
                                    connectionState = Bpa1ConnectionState.CONNECTED,
                                    lastError = null,
                                )
                            }
                        } else {
                            _snapshot.update { it.copy(lastError = "Rejected AOA peer $peerName: $reason") }
                        }
                        writeControlMessage(
                            output,
                            Bpa1Protocol.ControlMessage.HelloAck(
                                accepted = ok,
                                deviceName = deviceDisplayName,
                                audioPort = 0,
                                capabilities = negotiatedCapabilities(),
                                reason = reason,
                            ),
                        )
                        if (!ok) break
                    } else if (!aoaAuthenticated) {
                        writeControlMessage(
                            output,
                            Bpa1Protocol.ControlMessage.Error("Expected Hello handshake"),
                        )
                        break
                    } else {
                        dispatchControlMessage(
                            msg = msg,
                            peerName = peerName,
                            transport = Bpa1TransportMode.USB_AOA,
                            replyOut = output,
                        )
                    }
                }
            }
        } finally {
            if (cleanupOnExit) {
                synchronized(sessionLock) {
                    if (activeControlOut === output) {
                        disconnectActivePeerInternal(notifyListener = true, reason = "USB AOA closed", detachAoa = false)
                    }
                }
            }
        }
    }

    private fun dispatchControlMessage(
        msg: Bpa1Protocol.ControlMessage,
        peerName: String,
        transport: Bpa1TransportMode,
        replyOut: OutputStream,
    ) {
        when (msg) {
            is Bpa1Protocol.ControlMessage.TrackStart -> {
                val track = Bpa1IncomingTrack(
                    title = msg.title.ifBlank { "Peer PCM Stream" },
                    artist = msg.artist.ifBlank { peerName },
                    album = msg.album.ifBlank { "BPA1 Stream" },
                    format = msg.format,
                    durationMs = msg.durationMs,
                    startingSequence = msg.startingSequence,
                )
                _snapshot.update {
                    it.copy(
                        incomingTrack = track,
                        connectionState = Bpa1ConnectionState.RECEIVING,
                        framesReceived = 0L,
                        bytesReceived = 0L,
                        lastError = null,
                    )
                }
                listener.onTrackStart(track, peerName, transport)
                listener.queryBufferReport()?.let { writeControlMessage(replyOut, it) }
            }
            Bpa1Protocol.ControlMessage.TrackEnd -> {
                listener.onTrackEnd()
                if (packetCredit) {
                    val result = if (listener.awaitDrain()) Bpa1Protocol.ControlMessage.TrackEnd
                    else Bpa1Protocol.ControlMessage.Error("Receiver did not drain")
                    listener.onStop()
                    writeControlMessage(replyOut, result)
                }
                _snapshot.update {
                    it.copy(connectionState = Bpa1ConnectionState.CONNECTED)
                }
            }
            Bpa1Protocol.ControlMessage.Pause -> {
                listener.onPause()
                _snapshot.update { it.copy(connectionState = Bpa1ConnectionState.PAUSED) }
            }
            Bpa1Protocol.ControlMessage.Resume -> {
                listener.onResume()
                _snapshot.update { it.copy(connectionState = Bpa1ConnectionState.RECEIVING) }
            }
            Bpa1Protocol.ControlMessage.Flush -> {
                listener.onFlush()
                listener.queryBufferReport()?.let { writeControlMessage(replyOut, it) }
            }
            Bpa1Protocol.ControlMessage.Stop -> {
                listener.onStop()
                _snapshot.update {
                    it.copy(
                        incomingTrack = null,
                        connectionState = Bpa1ConnectionState.CONNECTED,
                    )
                }
            }
            is Bpa1Protocol.ControlMessage.Error -> {
                _snapshot.update { it.copy(lastError = msg.message) }
            }
            is Bpa1Protocol.ControlMessage.Hello,
            is Bpa1Protocol.ControlMessage.HelloAck,
            is Bpa1Protocol.ControlMessage.BufferReport -> Unit
        }
    }

    private fun negotiatedCapabilities(): Int =
        Bpa1Protocol.CAPABILITY_PCM_EXACT or Bpa1Protocol.CAPABILITY_FLOW_CONTROL or
            (if (packetCredit) Bpa1Protocol.CAPABILITY_PACKET_CREDIT else 0)

    // Withhold the next credit while above the target. No audio or control lock
    // is held while waiting for the hardware clock to consume samples.
    private fun acknowledgePacket(out: OutputStream) {
        if (!packetCredit) return
        val deadline = System.nanoTime() + 5_000_000_000L
        while (activeControlOut === out && peerAuthenticated.get()) {
            val report = listener.queryBufferReport() ?: throw IOException("No active PCM sink")
            if (report.bufferedMs <= report.targetMs && report.freeBytes > 0) {
                if (!writeControlMessage(out, report)) throw IOException("Credit write failed")
                return
            }
            if (System.nanoTime() >= deadline) throw IOException("Receiver stalled")
            Thread.sleep((report.bufferedMs - report.targetMs).coerceIn(2, 20).toLong())
        }
    }

    private fun telemetryLoop() {
        while (running.get()) {
            try {
                Thread.sleep(120)
            } catch (_: InterruptedException) {
                break
            }
            if (!running.get()) break
            if (peerAuthenticated.get() && !packetCredit) {
                val out = activeControlOut ?: continue
                val report = listener.queryBufferReport() ?: continue
                writeControlMessage(out, report)
            }
        }
    }

    private fun writeControlMessage(out: OutputStream, msg: Bpa1Protocol.ControlMessage): Boolean {
        return synchronized(controlWriteLock) {
            try {
                out.write(Bpa1Protocol.ControlMessage.encode(msg))
                out.flush()
                true
            } catch (_: IOException) {
                false
            }
        }
    }

    private fun disconnectActivePeerInternal(
        notifyListener: Boolean,
        reason: String?,
        detachAoa: Boolean = true,
    ) {
        synchronized(sessionLock) {
            activeSessionId++
            peerAuthenticated.set(false)
            activePeerAddress.set(null)
            runCatching { activeAudioSocket?.close() }
            runCatching { activeControlSocket?.close() }
            activeAudioSocket = null
            activeControlSocket = null
            activeControlOut = null
            packetCredit = false
            if (detachAoa) {
                runCatching { aoaPfd?.close() }
                aoaPfd = null
            }
        }
        if (notifyListener) {
            listener.onPeerDisconnected(reason)
        }
        _snapshot.update {
            it.copy(
                connectedPeerName = null,
                transportMode = Bpa1TransportMode.IDLE,
                incomingTrack = null,
                connectionState = if (running.get()) Bpa1ConnectionState.LISTENING else Bpa1ConnectionState.STOPPED,
            )
        }
    }

    private fun acquireMulticastAndRegisterMdns(controlPort: Int, audioPort: Int) {
        val ctx = context ?: return
        runCatching {
            val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wifi?.createMulticastLock("dazzit_bpa1_mdns")
            lock?.setReferenceCounted(false)
            lock?.acquire()
            multicastLock = lock
        }
        runCatching {
            val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            val info = NsdServiceInfo().apply {
                serviceName = "Dazzit-$deviceDisplayName"
                serviceType = Bpa1Protocol.MDNS_SERVICE_TYPE
                port = controlPort
                setAttribute("ver", "1")
                setAttribute("proto", "bpa1")
                setAttribute("audioPort", audioPort.toString())
                setAttribute("auth", "token")
            }
            val regListener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                    _snapshot.update { it.copy(mdnsRegistered = true) }
                }

                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    _snapshot.update { it.copy(mdnsRegistered = false) }
                }

                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                    _snapshot.update { it.copy(mdnsRegistered = false) }
                }

                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    _snapshot.update { it.copy(mdnsRegistered = false) }
                }
            }
            nsdRegistrationListener = regListener
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, regListener)
        }
    }

    private fun unregisterMdnsAndReleaseLock() {
        val ctx = context
        val listener = nsdRegistrationListener
        nsdRegistrationListener = null
        if (ctx != null && listener != null) {
            runCatching {
                val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager
                nsd?.unregisterService(listener)
            }
        }
        runCatching {
            multicastLock?.let { if (it.isHeld) it.release() }
        }
        multicastLock = null
    }

    companion object {
        private const val HANDSHAKE_TIMEOUT_MS = 5_000
        private const val MAX_CONCURRENT_UNAUTH_CONTROL = 8
        private const val MAX_FAILED_AUTH_ATTEMPTS = 5
        private const val AUTH_COOLDOWN_NANOS = 30_000_000_000L

        fun defaultDeviceName(): String {
            val model = runCatching { Build.MODEL }.getOrNull().orEmpty().trim()
            return model.ifBlank { "DazzitReceiver" }
        }

        fun discoverLocalIpv4Addresses(): List<String> {
            val results = mutableListOf<String>()
            runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
                for (ni in Collections.list(interfaces)) {
                    if (!ni.isUp || ni.isLoopback) continue
                    for (addr in Collections.list(ni.inetAddresses)) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            addr.hostAddress?.let { results.add(it) }
                        }
                    }
                }
            }
            return if (results.isEmpty()) listOf("127.0.0.1") else results.distinct()
        }
    }
}
