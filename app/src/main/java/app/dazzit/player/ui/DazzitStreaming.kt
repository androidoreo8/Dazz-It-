package app.dazzit.player.ui

import app.dazzit.player.stream.dacit.*
import app.dazzit.player.stream.*
import android.app.Application
import android.app.PendingIntent
import android.hardware.usb.UsbManager
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PlaybackState
import android.content.Intent
import app.dazzit.player.hardware.LocalAudioEngine
import app.dazzit.player.hardware.PcmReceiverOutput
import app.dazzit.player.hardware.PlaybackSessionBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun DazzitViewModel.stopStreamSender(lost: Boolean) {
    val session = outgoing.getAndSet(null) ?: return
    if (!lost) reconnect.cancel()
    senderRoute = null
    senderReady = false
    streamJob?.cancel()
    dacItTx = null
    session.close()
    if (_uiState.value.widditPlayback == WidditPlayback.OFFLINE_HOST) {
        listening.flush()
        setWidditPlayback(WidditPlayback.SOLO)
    } else persistPlaybackCheckpoint(force = true)
    _uiState.update { it.copy(sendingTrack = null, offlineRoom = null, guestControl = false, muteHost = false, dacItSending = false, wireFormat = null, dacItRtt = null, senderPaused = false, senderIdle = false,
        senderHasNext = false, isPlaying = false, playbackState = PlaybackState.Stopped) }
    PlaybackSessionBridge.stopService(getApplication())
}

internal fun DazzitViewModel.routeToDac(track: LibraryTrack, position: Long = 0L, reader: ReadAhead? = null): Boolean {
    val session = outgoing.get() ?: return false
    if (session.closed || !session.persistent || (if (session.playerRoute) track.uri == null else !DacSession.supports(track))) {
        reader?.close()
        setTransientStatus(if (session.closed) "Disconnect the offline DAC first"
            else "Disconnect to play this source locally")
        return true
    }
    if (_uiState.value.widditPlayback == WidditPlayback.OFFLINE_HOST) {
        widditPlays.prepare(track.id, continuation = !session.idle || session.selection == null)
        listening.begin(track, position)
    }
    session.select(track, position, reader)
    recordPlayHistoryTrack(track)
    showOutgoing(track, position, true)
    return true
}

private fun DazzitViewModel.showOutgoing(track: LibraryTrack, position: Long, persistent: Boolean) {
    _uiState.update { it.copy(
        activeTrack = track, durationMs = track.durationMs, positionMs = position,
        sendingTrack = track.title, senderPaused = false, senderIdle = false,
        senderHasNext = persistent, isPlaying = true, isMiniplayerVisible = true,
        playbackState = PlaybackState.Playing(position, track.durationMs),
        outputStatus = OutputStatus.IDLE, outputFacts = null,
    ) }
    syncMediaSession(force = true)
    persistPlaybackCheckpoint(force = true)
}

internal fun DazzitViewModel.toggleSenderPauseImpl() {
    val session = outgoing.get() ?: return
    if (session.closed) return
    if (session.idle) {
        val track = session.selection?.track ?: _uiState.value.activeTrack ?: _uiState.value.queue.firstOrNull()
        if (track != null && !track.id.startsWith("peer:")) {
            val resume = if (session.selection == null) _uiState.value.positionMs else 0L
            choose(track, false, false, remotePosition = resume)
        }
        return
    }
    val paused = !session.sender.paused
    session.sender.paused = paused
    _uiState.update { it.copy(senderPaused = paused, isPlaying = !paused,
        playbackState = if (paused) PlaybackState.Paused(it.positionMs)
            else PlaybackState.Playing(it.positionMs, it.durationMs)) }
    syncMediaSession(force = true)
    if (paused) persistPlaybackCheckpoint(force = true)
}

internal fun DazzitViewModel.sendLocalTrackImpl(track: LibraryTrack, pairingUri: String, queue: Boolean): Boolean {
    val endpoint = runCatching { Bpa1Protocol.parsePairingUri(pairingUri.trim()) }.getOrNull() ?: return false
    return sendFiles(track, queue) { sender, item ->
        sender.sendLan(endpoint, requireNotNull(item).start, item.packet)
    }
}

internal fun DazzitViewModel.sendDacItImpl(track: LibraryTrack?, options: DacItOptions): Boolean =
    sendFiles(track, options.queue, persistent = options.network || options.session, playerRoute = options.session || options.pc, route = RouteChoice(options, true)) { sender, item ->
        _uiState.update { if (outgoing.get()?.sender === sender) it.copy(dacItSending = true, offlineRoom = options.room, muteHost = options.muteHost, guestControl = options.guestControl) else it }
        val tx = DacItSender(sender, { code ->
            mainHandler.post {
                if (outgoing.get()?.sender === sender && !sender.cancelled) {
                    when (code) {
                        CMD_PLAY, CMD_RESUME_STREAM -> if (sender.paused || outgoing.get()?.idle == true) toggleSenderPause()
                        CMD_PAUSE, CMD_PAUSE_STREAM -> if (!sender.paused && outgoing.get()?.idle != true) toggleSenderPause()
                        CMD_NEXT -> if (options.network || options.session) skipNext()
                        CMD_PREV -> if (options.network || options.session) skipPrevious()
                        CMD_SHUTDOWN -> senderLost("Receiver disconnected")
                        else -> if (options.network || options.session) {
                            val step = when (code) {
                                CMD_SEEK_FWD -> true to 5
                                CMD_SEEK_BACK -> false to 5
                                else -> decodeSeekStepCmd(code)
                            }
                            step?.let { (forward, seconds) ->
                                seekTo(_uiState.value.positionMs + seconds * (if (forward) 1000L else -1000L))
                            }
                        }
                    }
                }
            }
        }, { rtt ->
            _uiState.update { if (outgoing.get()?.sender === sender) it.copy(dacItRtt = rtt) else it }
        }, { position ->
            mainHandler.post {
                if (outgoing.get()?.sender === sender && options.session && !sender.cancelled) seekTo(position)
            }
        }, {
            mainHandler.post {
                if (outgoing.get()?.sender === sender) {
                senderReady = true
                reconnect.confirmed(RouteChoice(options, true))
            }
            if (outgoing.get()?.sender === sender && outgoing.get()?.selection == null) {
                    _uiState.update { it.copy(sendingTrack = "Connected") }
                    syncMediaSession(force = true)
                }
            }
        })
        tx.context = getApplication<Application>()
    tx.artworkUri = { outgoing.get()?.selection?.track?.uri }
        tx.options = options
        if (options.room != null) {
            tx.roster = roster
        tx.videoId = { outgoing.get()?.selection?.track?.videoId }
        tx.changeMute = { value -> mainHandler.post {
            if (dacItTx === tx && _uiState.value.guestControl) setOfflineControls(value, true)
        } }
        tx.allowCommands = { _uiState.value.guestControl }
            tx.monitor = OfflineMonitor(PcmReceiverOutput(getApplication(), audioManager, audioProbe, usbProbe))
                .also { it.mute(options.muteHost) }
        }
        tx.formatLabel = { label ->
        if (!options.session) mainHandler.post {
            if (outgoing.get()?.sender === sender) {
                senderReady = true
                reconnect.confirmed(RouteChoice(options, true))
            }
        }
        _uiState.update { if (outgoing.get()?.sender === sender) it.copy(wireFormat = label) else it } }
        if (options.session && outgoing.get()?.sender === sender) dacItTx = tx
        DacItPlatform.send(getApplication<Application>(), options, sender, tx, item)
    }

internal fun DazzitViewModel.receiveDacItImpl(options: DacItOptions): Boolean {
    if (_uiState.value.widditPlayback.joined || castActive) return false
    if (dacItRx.get() != null || outgoing.get() != null || _uiState.value.receiverSnapshot.listening) return false
    if (options.room != null) setWidditPlayback(WidditPlayback.OFFLINE_GUEST)
    stopAndReset()
    lateinit var rx: DacItReceiver
    rx = DacItReceiver(receiverListener, { label ->
        if (rx.wasConnected) mainHandler.post {
            if (dacItRx.get() === rx) reconnect.confirmed(RouteChoice(options, false))
        }
        _uiState.update { if (dacItRx.get() === rx) it.copy(dacItStatus = dacStatus(label)) else it }
    }, { meta ->
        _uiState.update { state ->
            val track = state.activeTrack
            if (dacItRx.get() !== rx || track == null || !track.id.startsWith("peer:")) state
            else state.copy(activeTrack = track.copy(title = meta.title, artist = meta.artist,
                album = meta.album, durationMs = meta.durationMs.coerceAtLeast(0L)),
                durationMs = meta.durationMs.coerceAtLeast(0L))
        }
    }, onApprovalChanged = { request ->
        synchronized(pcApproval) {
            if (dacItRx.get() === rx) pcApproval.value = request
        }
    })
    rx.context = getApplication<Application>()
    rx.options = options
    if (options.room != null) {
        rx.roomState = { mute, allow ->
            _uiState.update {
                if (dacItRx.get() === rx) it.copy(offlineRoom = options.room, muteHost = mute, guestControl = allow) else it
            }
            mainHandler.post { if (dacItRx.get() === rx) syncMediaSession(force = true) }
        }
        rx.replica = { epoch, meta, video ->
            WidditReplica(epoch, meta.positionMs) { at, current -> openGuestSong(meta, video, at, current) }
        }
    }
    rx.volume = { code -> if (dacItRx.get() === rx) receiverVolume(code) }
    rx.exclusive = options.exclusive && options.link in listOf(DacLink.TCP, DacLink.USB)
    dacItRx.set(rx)
    reconnect.begin(RouteChoice(options, false))
    _uiState.update { it.copy(offlineRoom = null, guestControl = false, muteHost = false, dacItStatus = if (options.room != null) "Looking for room…" else "Listening on ${options.link}") }
    syncMediaSession(force = true)
    viewModelScope.launch(Dispatchers.IO) {
        val error = runCatching { DacItPlatform.receive(getApplication<Application>(), options, rx) }.exceptionOrNull()
        mainHandler.post {
            if (dacItRx.get() === rx) {
                if (options.room != null) {
                    stopDacIt()
                    setTransientStatus(when { rx.removed -> "Removed from room"; rx.wasConnected -> "Room ended"; else -> "Could not join room" })
                } else if (rx.wasConnected) {
                    if (error != null) appendProbeLog("DAC It! disconnected")
                    receiverLost(rx, "Sender disconnected")
                }
                else receiverLost(rx, if (rx.wasConnected) "Sender disconnected" else "Could not connect to sender")
            }
        }
    }
    return true
}

internal fun DazzitViewModel.guestMuteImpl(muted: Boolean) {
    val rx = dacItRx.get() ?: return
    if (_uiState.value.guestControl && rx.options?.room != null)
        transmit(rx, ControlEnvelope.buildFrame(ROOM_MUTE, byteArrayOf(if (muted) 1 else 0)))
}

private suspend fun DazzitViewModel.openGuestSong(meta: ParsedMetaPayload, video: String, start: Long,
                                  current: () -> Boolean): WidditReplica.Source? {
    if (meta.title.isBlank() || meta.artist.isBlank() || meta.durationMs <= 0) return null
    val attempt = musicLogin.capture(songs)
    val state = _uiState.value
    val target = Recording(meta.title, meta.artist, meta.album, meta.durationMs)
    val candidates = (state.queue + state.savedTracks + state.youtubeLikedTracks).filter {
        !it.id.startsWith("peer:") && !it.isReferenceTone && it.durationMs > 0 &&
            kotlin.math.abs(it.durationMs - meta.durationMs) <= 1500 && target.matches(it.recording())
    }
    val local = candidates.filter { (state.localOnly || it.videoId == null) && it.canPlayOffline() }
        .maxByOrNull { it.bitrateKbps }
    if (state.localOnly && local == null) return null
    val addon = state.queue.firstOrNull { it.id.startsWith("byos:") &&
        it.title.trim().equals(meta.title.trim(), true) && it.artist.trim().equals(meta.artist.trim(), true) }
    var reader: ReadAhead? = null
    var producer: PlayerPcmFeed? = null
    var success = false
    try {
        val preparedAddon = if (local == null && addon != null) runCatching { catalogs.prepare(addon) }.getOrNull() else null
        val chosen = when {
            local != null -> local
            preparedAddon != null && preparedAddon.first.durationMs > 0 &&
                kotlin.math.abs(preparedAddon.first.durationMs - meta.durationMs) <= 1500 -> {
                reader = preparedAddon.second
                preparedAddon.first
            }
            else -> {
                preparedAddon?.second?.close()
                if (_uiState.value.localOnly || !video.matches(Regex("[A-Za-z0-9_-]{11}"))) return null
                val track = candidates.firstOrNull { it.videoId == video } ?:
                    LibraryTrack("yt:$video", meta.title, meta.artist, meta.album, LocalCodec.MP3,
                        app.dazzit.player.core.AudioFormat(0, 0, 0), meta.durationMs, 0, videoId = video)
                songs.prepare(track, state.streaming, kotlin.coroutines.coroutineContext, attempt) { reader = it }
                    .also { attempt.checkCache() }
            }
        }
        if (!current() || !_uiState.value.allowsPlayback(chosen) || chosen.uri == null || (chosen.durationMs > 0 && kotlin.math.abs(chosen.durationMs - meta.durationMs) > 1500)) return null
        val feed = PlayerPcmFeed(LocalAudioEngine(getApplication(), audioManager), current)
        producer = feed
        val item = feed.open(DacSession.Selection(chosen, start, reader)) ?: return null
        success = true
        return WidditReplica.Source(item, if (local != null) "Widdit, Local" else "Widdit, Online") {
            feed.close()
            reader?.close()
        }
    } finally {
        if (!success) { producer?.close(); reader?.close() }
    }
}

internal fun DazzitViewModel.stopDacIt(lost: Boolean = false) {
    val rx = dacItRx.getAndSet(null) ?: return
    if (!lost) reconnect.cancel()
    rx.close()
    synchronized(pcApproval) { pcApproval.value = null }
    pcmReceiverOutput.resetVolume()
    if (_uiState.value.activeTrack?.id?.startsWith("peer:") == true) receiverListener.onStop()
    if (_uiState.value.widditPlayback == WidditPlayback.OFFLINE_GUEST) setWidditPlayback(WidditPlayback.SOLO)
    _uiState.update { it.copy(offlineRoom = null, dacItStatus = null, muteHost = false, guestControl = false) }
    syncMediaSession(force = true)
}

private fun DazzitViewModel.receiverVolume(code: Int) {
    val value = pcmReceiverOutput.stepVolume(code == CMD_VOL_UP)
    mainHandler.post {
        setTransientStatus(if (value == null) "Use DAC volume on direct output" else "Receiver volume $value%")
    }
}

internal fun DazzitViewModel.setOfflineControlsImpl(muted: Boolean, allow: Boolean) {
    val tx = dacItTx ?: return
    val monitor = tx.monitor ?: return
    monitor.mute(muted)
    tx.hub?.controls(muted, allow)
    _uiState.update { if (dacItTx === tx) it.copy(muteHost = muted, guestControl = allow) else it }
}

internal fun DazzitViewModel.controlDacItImpl(code: Int) {
    if (code == 0) reconnect.cancel()
    if (code == CMD_VOL_UP || code == CMD_VOL_DOWN) {
        val tx = dacItTx
        if (tx != null) viewModelScope.launch(remoteWriter) { tx.adjustVolume(code) }
        else if (dacItRx.get() != null) receiverVolume(code)
        return
    }
    if (_uiState.value.dacItSending) {
        when (code) {
            0 -> stopStreamSender()
            CMD_PREV -> skipPrevious()
            CMD_NEXT -> skipNext()
            CMD_PLAY, CMD_PAUSE -> toggleSenderPause()
            CMD_SEEK_BACK -> seekTo(_uiState.value.positionMs - 5000)
            CMD_SEEK_FWD -> seekTo(_uiState.value.positionMs + 5000)
        }
        return
    }
    val rx = dacItRx.get() ?: return
    if (code == 0) return stopDacIt()
    if (_uiState.value.transportLocked) return
    transmit(rx, byteArrayOf(code.toByte()))
}

internal fun DazzitViewModel.transmit(rx: DacItReceiver, bytes: ByteArray) {
    viewModelScope.launch(remoteWriter) {
        if (!rx.send(bytes) && dacItRx.get() === rx) {
            mainHandler.post { if (dacItRx.get() === rx) setTransientStatus("No command connection") }
        }
    }
}

internal fun DazzitViewModel.sendLocalTrackUsbImpl(track: LibraryTrack, device: android.hardware.usb.UsbDevice, token: String, queue: Boolean): Boolean =
    sendFiles(track, queue) { sender, item ->
        val manager = requireNotNull(getApplication<Application>().getSystemService(UsbManager::class.java))
        Bpa1UsbHost.send(sender, manager, device, token, requireNotNull(item).start, item.packet)
    }

private fun DazzitViewModel.sendFiles(
    track: LibraryTrack?,
    includeQueue: Boolean,
    persistent: Boolean = true,
    playerRoute: Boolean = false,
    route: RouteChoice? = null,
    transfer: (Bpa1Sender, Bpa1Sender.Item?) -> Long,
): Boolean {
    val state = _uiState.value
    if (state.widditPlayback.joined || castActive) return false
    if (dacItRx.get() != null || state.receiverSnapshot.listening || outgoing.get() != null) return false
    if (!playerRoute && (track == null || !DacSession.supports(track))) return false
    val position = if (persistent && (state.isPlaying || state.playbackState is PlaybackState.Paused))
        state.positionMs.coerceAtLeast(0L) else 0L
    if (route?.options?.room != null) setWidditPlayback(WidditPlayback.OFFLINE_HOST)
    stopAndReset()
    val session = DacSession(persistent, includeQueue, playerRoute)
    outgoing.set(session)
    senderRoute = route
    senderReady = false
    if (route != null) reconnect.begin(route) else reconnect.cancel()
    if (playerRoute) {
        _uiState.update { it.copy(sendingTrack = "Connecting…", senderIdle = true, dacItSending = true,
            senderHasNext = true, positionMs = position, outputStatus = OutputStatus.IDLE, outputFacts = null) }
        syncMediaSession(force = true)
        if (state.isPlaying && track != null && !track.id.startsWith("peer:")) {
            choose(track, false, false, remotePosition = position)
        }
    } else {
        session.select(requireNotNull(track), position)
        showOutgoing(track, position, persistent)
    }
    viewModelScope.launch(Dispatchers.IO) {
        try {
            session.run(getApplication<Application>().contentResolver,
                engine = { LocalAudioEngine(getApplication<Application>(), audioManager) },
                onProgress = progress@{ request, ms ->
                    val current = _uiState.value
                    if (outgoing.get() !== session || session.selection !== request) return@progress
                    if (current.widditPlayback == WidditPlayback.OFFLINE_HOST && ms > request.position) {
                        if (widditPlays.heard(request.track.id)) countPlay(request.track)
                        listening.advance(request.track.id, ms)
                    }
                    if (skipHiddenPosition(current, ms, current.durationMs)) return@progress
                    _uiState.update { cur ->
                        if (outgoing.get() !== session || session.selection !== request || !cur.isPlaying) cur
                        else cur.copy(positionMs = ms, playbackState = PlaybackState.Playing(ms, cur.durationMs))
                    }
                    mainHandler.post {
                        syncMediaSession(force = false)
                        persistPlaybackCheckpoint(force = false)
                    }
                },
                onFinished = { request ->
                    mainHandler.post {
                        if (outgoing.get() === session && session.selection === request && !session.closed) {
                            _uiState.update { it.copy(isPlaying = false, senderIdle = true,
                                senderPaused = false, positionMs = it.durationMs, playbackState = PlaybackState.Stopped) }
                            if (session.autoAdvance) onTrackFinished()
                            if (session.idle && session.playerRoute) {
                                _uiState.update { it.copy(sendingTrack = "Connected") }
                                syncMediaSession(force = true)
                            } else if (session.idle) PlaybackSessionBridge.stopService(getApplication())
                        }
                    }
                },
                transfer = transfer,
            )
            mainHandler.post { if (outgoing.get() === session) stopStreamSender() }
        } catch (e: Exception) {
            session.close()
            mainHandler.post {
                if (outgoing.get() === session) {
                    appendProbeLog("DAC It! send failed")
                    senderLost(if (senderReady) "Receiver disconnected" else "Connection failed")
                }
            }
        }
    }
    return true
}

internal fun DazzitViewModel.startStreamReceiverImpl(controlPort: Int, audioPort: Int): Boolean {
    if (_uiState.value.widditPlayback.joined || dacItRx.get() != null || outgoing.get() != null || castActive) return false
    val ok = receiverServer.start(controlPort, audioPort)
    if (ok) {
        abandonRecapPreview()
        val snap = receiverServer.snapshot.value
        _uiState.update {
            it.copy(
                receiverSnapshot = snap,
                statusEvent = statusMessage("Receiver listening"),
            )
        }
    }
    return ok
}

internal fun DazzitViewModel.stopStreamReceiverImpl() {
    if (dacItRx.get() != null) return
    pcmReceiverOutput.stop()
    receiverServer.stop()
    if (_uiState.value.activeTrack?.id?.startsWith("peer:") == true) {
        corePlayer.clearSource()
        _uiState.update {
            it.copy(
                isPlaying = false,
                playbackState = PlaybackState.Stopped,
                outputStatus = corePlayer.currentStatus(),
            )
        }
    }
    _uiState.update {
        it.copy(
            receiverSnapshot = receiverServer.snapshot.value,
            statusEvent = statusMessage("Stream receiver stopped"),
        )
    }
}

internal fun DazzitViewModel.rotateStreamPairingTokenImpl() {
    receiverServer.rotatePairingToken()
    _uiState.update {
        it.copy(
            receiverSnapshot = receiverServer.snapshot.value,
            statusEvent = statusMessage("Pairing code changed"),
        )
    }
}

internal fun DazzitViewModel.disconnectStreamPeerImpl() {
    pcmReceiverOutput.stop()
    receiverServer.disconnectPeer("Disconnected by receiver")
    _uiState.update { it.copy(receiverSnapshot = receiverServer.snapshot.value) }
}

internal fun DazzitViewModel.refreshStreamNetworkAndUsbImpl() {
    val snap = receiverServer.refreshNetworkAndAccessories()
    _uiState.update { it.copy(receiverSnapshot = snap) }
}

internal fun DazzitViewModel.attachUsbAccessoryForStreamImpl() {
    if (dacItRx.get() != null || outgoing.get() != null) return
    val accessory = receiverServer.refreshAttachedUsbAccessory()
    if (accessory == null) {
        _uiState.update { it.copy(statusEvent = statusMessage("No USB AOA accessory attached")) }
        return
    }
    abandonRecapPreview()
    val app = getApplication<Application>()
    val manager = app.getSystemService(UsbManager::class.java)
    if (manager == null) {
        _uiState.update { it.copy(statusEvent = statusMessage("USB service unavailable")) }
        return
    }
    if (manager.hasPermission(accessory)) {
        val ok = receiverServer.attachUsbAccessoryIfPermitted()
        _uiState.update {
            it.copy(
                receiverSnapshot = receiverServer.snapshot.value,
                statusEvent = statusMessage(if (ok) "USB AOA receiver attached" else "Could not open USB AOA"),
            )
        }
    } else {
        val pi = PendingIntent.getBroadcast(
            app,
            401,
            Intent("app.dazzit.player.USB_AOA_PERMISSION").setPackage(app.packageName),
            PendingIntent.FLAG_MUTABLE,
        )
        runCatching { manager.requestPermission(accessory, pi) }
        _uiState.update { it.copy(statusEvent = statusMessage("Approve USB Accessory prompt, then tap Attach again")) }
    }
}
