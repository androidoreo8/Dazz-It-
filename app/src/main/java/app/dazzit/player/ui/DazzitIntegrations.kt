package app.dazzit.player.ui

import androidx.lifecycle.viewModelScope
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.AddonSourcesConfig
import app.dazzit.player.integrations.DiscordPresenceConfig
import app.dazzit.player.integrations.ScrobbleConfig
import app.dazzit.player.integrations.ScrobbleServiceType
import app.dazzit.player.hardware.AddonSourceManager
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun DazzitViewModel.setAddonSourcesImpl(config: AddonSourcesConfig) {
    val norm = config.normalized()
    val previous = _uiState.value.settings.addonSources.sources
    _uiState.update { it.copy(settings = it.settings.copy(addonSources = norm)) }
    previous.filter { it.id.startsWith("catalog_") && !norm.isSourceEnabled(it.id) }
        .forEach { dropCatalog(it.id) }
    norm.sources.forEach { src -> moduleSecurityRepo.ensureModuleRegistered(src.id, src.url) }
    viewModelScope.launch { settingsStore.setAddonSources(norm) }
}

internal fun DazzitViewModel.moveAddonSourceImpl(id: String, delta: Int) {
    setAddonSources(_uiState.value.settings.addonSources.moveSource(id, delta))
}

internal fun DazzitViewModel.toggleAddonSourceImpl(id: String, enabled: Boolean) {
    setAddonSources(_uiState.value.settings.addonSources.setSourceEnabled(id, enabled))
}

internal fun DazzitViewModel.setAllowLocalHttpForModulesImpl(enabled: Boolean) {
    moduleSecurityRepo.allowLocalHttp = enabled
    _uiState.update { it.copy(settings = it.settings.copy(allowLocalHttpForModules = enabled)) }
    viewModelScope.launch { settingsStore.setAllowLocalHttpForModules(enabled) }
}

internal fun DazzitViewModel.addAddonSourceByUrlImpl(rawUrl: String): AddonSourceEntry? {
    val allowLocal = _uiState.value.settings.allowLocalHttpForModules
    val entry = AddonSourceManager.parseAndDescribeAddonUrl(rawUrl, allowLocalHttp = allowLocal)
        ?: return null
    val next = _uiState.value.settings.addonSources.addOrUpdateSource(entry)
    setAddonSources(next)
    setTransientStatus("Added module: ${entry.name}")
    return entry
}

internal fun DazzitViewModel.installWebModuleByUrlImpl(
    rawUrl: String,
    permissionConfirmed: Boolean,
    onResult: (Result<AddonSourceEntry>) -> Unit,
) {
    if (_uiState.value.localOnly) return onResult(Result.failure(IllegalStateException("Switch to Mixed first")))
    if (!_uiState.value.settings.webModulesEnabled) {
        val err = IllegalStateException("Enable Web Modules in Settings before installing")
        setTransientStatus(err.message ?: "Web Modules are disabled")
        onResult(Result.failure(err))
        return
    }
    if (!permissionConfirmed) {
        val err = IllegalStateException("Explicit user permission is required before installing a Web Module")
        setTransientStatus(err.message ?: "Permission required")
        onResult(Result.failure(err))
        return
    }
    val allowLocal = _uiState.value.settings.allowLocalHttpForModules
    onlineScope.launch {
        val res = AddonSourceManager.fetchAndInstallWebModule(
            rawUrl = rawUrl,
            securityRepository = moduleSecurityRepo,
            allowLocalHttp = allowLocal,
        )
        res.onSuccess { entry ->
            val next = _uiState.value.settings.addonSources.addOrUpdateSource(entry)
            setAddonSources(next)
            if (entry.id.startsWith("catalog_")) {
                val message = runCatching { refreshCatalog(entry) }.getOrElse { it.message ?: "Catalog unavailable" }
                setTransientStatus(message)
            } else setTransientStatus("Installed Web Module: ${entry.name}")
        }.onFailure { err ->
            setTransientStatus(err.message ?: "Module blocked or unreachable")
        }
        onResult(res)
    }
}

internal fun DazzitViewModel.removeAddonSourceImpl(id: String) {
    setAddonSources(_uiState.value.settings.addonSources.removeSource(id))
    moduleSecurityRepo.removeModule(id)
}

internal fun DazzitViewModel.probeAddonSourceImpl(entry: AddonSourceEntry, onResult: (String) -> Unit) {
    if (_uiState.value.localOnly) return onResult("Switch to Mixed first")
    if (!_uiState.value.settings.webModulesEnabled) {
        val msg = "Web Modules are disabled in Settings"
        onResult(msg)
        setTransientStatus(msg)
        return
    }
    onlineScope.launch {
        val res = if (entry.id.startsWith("catalog_")) runCatching { refreshCatalog(entry) }
        else AddonSourceManager.probeAddonMetadata(
            entry = entry,
            securityRepository = moduleSecurityRepo,
        )
        val msg = res.fold(
            onSuccess = { "${entry.name}: $it" },
            onFailure = { "${entry.name}: ${it.message ?: "error"}" },
        )
        onResult(msg)
        setTransientStatus(msg)
    }
}

internal fun DazzitViewModel.setModuleHostAllowedImpl(moduleId: String, hostname: String, allowed: Boolean): Boolean {
    val updated = moduleSecurityRepo.setHostAllowed(moduleId, hostname, allowed)
    if (!updated) {
        setTransientStatus("Declared manifest hosts cannot be modified at runtime")
    }
    return updated
}

internal fun DazzitViewModel.clearModuleAuditLogImpl(moduleId: String) {
    moduleSecurityRepo.clearAuditLog(moduleId)
    setTransientStatus("Module network log cleared")
}

internal fun DazzitViewModel.setScrobbleConfigImpl(config: ScrobbleConfig) {
    val clamped = config.clamped()
    if (!_uiState.value.localOnly) scrobbleManager.updateConfig(clamped)
    _uiState.update { it.copy(settings = it.settings.copy(scrobbleConfig = clamped)) }
    viewModelScope.launch { settingsStore.setScrobbleConfig(clamped) }
}

internal fun DazzitViewModel.connectAudioscrobblerImpl(
    service: ScrobbleServiceType,
    username: String,
    password: String,
    apiKey: String,
    apiSecret: String,
    onResult: (Result<String>) -> Unit,
) {
    if (_uiState.value.localOnly) return onResult(Result.failure(IllegalStateException("Switch to Mixed first")))
    onlineScope.launch {
        val res = scrobbleManager.connectAudioscrobblerWithCredentials(
            service = service,
            username = username,
            password = password,
            apiKey = apiKey,
            apiSecret = apiSecret,
        )
        res.onSuccess { user ->
            val cur = _uiState.value.settings.scrobbleConfig
            val next = when (service) {
                ScrobbleServiceType.LAST_FM -> cur.copy(lastFmEnabled = true)
                ScrobbleServiceType.LIBRE_FM -> cur.copy(libreFmEnabled = true)
                ScrobbleServiceType.LISTENBRAINZ -> cur
            }
            setScrobbleConfig(next)
            setTransientStatus("Connected ${service.displayName} as $user")
        }.onFailure { err ->
            setTransientStatus(err.message ?: "${service.displayName} sign-in failed")
        }
        onResult(res)
    }
}

internal fun DazzitViewModel.connectListenBrainzImpl(token: String, onResult: (Result<String>) -> Unit) {
    if (_uiState.value.localOnly) return onResult(Result.failure(IllegalStateException("Switch to Mixed first")))
    onlineScope.launch {
        val res = scrobbleManager.connectListenBrainzToken(token)
        res.onSuccess { user ->
            setScrobbleConfig(_uiState.value.settings.scrobbleConfig.copy(listenBrainzEnabled = true))
            setTransientStatus("Connected ListenBrainz as $user")
        }.onFailure { err ->
            setTransientStatus(err.message ?: "ListenBrainz token validation failed")
        }
        onResult(res)
    }
}

internal fun DazzitViewModel.disconnectScrobbleServiceImpl(service: ScrobbleServiceType) {
    scrobbleManager.disconnectService(service)
    val cur = _uiState.value.settings.scrobbleConfig
    val next = when (service) {
        ScrobbleServiceType.LAST_FM -> cur.copy(lastFmEnabled = false)
        ScrobbleServiceType.LIBRE_FM -> cur.copy(libreFmEnabled = false)
        ScrobbleServiceType.LISTENBRAINZ -> cur.copy(listenBrainzEnabled = false)
    }
    setScrobbleConfig(next)
    setTransientStatus("Disconnected ${service.displayName}")
}

internal fun DazzitViewModel.flushScrobbleQueueImpl() {
    onlineScope.launch {
        val flushed = scrobbleManager.flushOfflineQueue()
        setTransientStatus(
            if (flushed > 0) "Synced $flushed queued scrobble(s)"
            else "Scrobble queue checked (${_uiState.value.scrobbleStatus.queuedCount} pending)",
        )
    }
}

internal fun DazzitViewModel.setDiscordPresenceConfigImpl(config: DiscordPresenceConfig) {
    if (!_uiState.value.localOnly) {
        discordClient.updateConfig(config)
        appliedDiscordConfig = config
    }
    _uiState.update { it.copy(settings = it.settings.copy(discordPresenceConfig = config)) }
    viewModelScope.launch { settingsStore.setDiscordPresenceConfig(config) }
}

internal fun DazzitViewModel.setDiscordGatewayTokenImpl(token: String) {
    if (_uiState.value.localOnly) return
    discordClient.setToken(token)
    val current = _uiState.value.settings.discordPresenceConfig
    if (token.isNotBlank() && !current.enabled) {
        setDiscordPresenceConfig(current.copy(enabled = true))
    }
    setTransientStatus(if (token.isNotBlank()) "Discord Gateway token saved securely" else "Discord token cleared")
}

internal fun DazzitViewModel.disconnectDiscordImpl() {
    discordClient.clearToken()
    setDiscordPresenceConfig(_uiState.value.settings.discordPresenceConfig.copy(enabled = false))
    setTransientStatus("Discord Rich Presence disconnected")
}
