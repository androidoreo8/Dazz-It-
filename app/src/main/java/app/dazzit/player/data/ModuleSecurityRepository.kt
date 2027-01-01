package app.dazzit.player.data

import android.content.Context
import app.dazzit.player.sandbox.AuditVerdict
import app.dazzit.player.sandbox.ModuleAuditLogEntry
import app.dazzit.player.sandbox.ModuleAuditRecorder
import app.dazzit.player.sandbox.ModuleUrlGuard
import app.dazzit.player.sandbox.SandboxPolicy
import app.dazzit.player.sandbox.WebModuleManifest
import app.dazzit.player.sandbox.WebModuleSecurityState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicLong

@Serializable
data class ModuleSecuritySnapshot(
    val modules: Map<String, WebModuleSecurityState> = emptyMap(),
    val auditLogs: Map<String, List<ModuleAuditLogEntry>> = emptyMap(),
)

/**
 * Thread-safe, persisted store for per-module security manifests, user-approved fallback
 * hosts ("Allowed Websites" when `manifest.domains` is undeclared), and bounded
 * `Recent Network Activity` audit logs.
 */
class ModuleSecurityRepository(context: Context) : ModuleAuditRecorder {

    private val prefs = context.applicationContext.getSharedPreferences(
        "dazzit_module_security",
        Context.MODE_PRIVATE,
    )
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = Any()
    private val nextAuditId = AtomicLong(1L)

    @Volatile
    var allowLocalHttp: Boolean = false

    private val _snapshot = MutableStateFlow(loadInitial())
    val snapshot: StateFlow<ModuleSecuritySnapshot> = _snapshot.asStateFlow()

    private fun loadInitial(): ModuleSecuritySnapshot {
        val raw = prefs.getString(KEY_SNAPSHOT_JSON, null)
        val loaded = if (!raw.isNullOrBlank()) {
            runCatching { json.decodeFromString<ModuleSecuritySnapshot>(raw) }
                .getOrElse { ModuleSecuritySnapshot() }
                // Older versions kept request paths, which can carry keys. Clear them on disk too.
                .let { snap ->
                    val clean = snap.copy(auditLogs = snap.auditLogs.mapValues { (_, logs) -> logs.map { it.copy(path = "/") } })
                    if (clean != snap) persistLocked(clean)
                    clean
                }
        } else {
            ModuleSecuritySnapshot()
        }
        val maxId = loaded.auditLogs.values.flatten().maxOfOrNull { it.id } ?: 0L
        nextAuditId.set(maxId + 1L)
        return loaded
    }

    private fun persistLocked(snap: ModuleSecuritySnapshot) {
        val encoded = runCatching { json.encodeToString(snap) }.getOrNull() ?: return
        prefs.edit().putString(KEY_SNAPSHOT_JSON, encoded).apply()
    }

    fun policyFor(
        moduleId: String,
        originUrl: String,
        declaredDomainsOverride: List<String>? = null,
    ): SandboxPolicy {
        val state = _snapshot.value.modules[moduleId]
        val originHost = state?.originHost?.takeIf { it.isNotBlank() }
            ?: ModuleUrlGuard.extractHostFromUrl(originUrl).orEmpty()
        val declared = state?.manifest?.domains ?: declaredDomainsOverride
        return SandboxPolicy(
            moduleId = moduleId,
            originHost = ModuleUrlGuard.normalizeHost(originHost),
            declaredDomains = declared,
            userApprovedHosts = if (declared == null) state?.userApprovedHosts.orEmpty() else emptySet(),
            allowLocalHttp = allowLocalHttp,
        )
    }

    fun registerManifest(
        moduleId: String,
        originHost: String,
        manifest: WebModuleManifest?,
    ) {
        synchronized(lock) {
            val cleanOrigin = ModuleUrlGuard.normalizeHost(originHost)
            val snap = _snapshot.value
            val prev = snap.modules[moduleId]
            val nextRecord = if (prev != null) {
                prev.copy(
                    originHost = cleanOrigin.ifBlank { prev.originHost },
                    manifest = manifest ?: prev.manifest,
                )
            } else {
                WebModuleSecurityState(
                    moduleId = moduleId,
                    originHost = cleanOrigin,
                    manifest = manifest,
                )
            }
            val updated = snap.copy(modules = snap.modules + (moduleId to nextRecord))
            _snapshot.value = updated
            persistLocked(updated)
        }
    }

    fun ensureModuleRegistered(moduleId: String, originUrl: String) {
        val existing = _snapshot.value.modules[moduleId]
        val host = ModuleUrlGuard.extractHostFromUrl(originUrl) ?: return
        if (existing == null || existing.originHost.isBlank()) {
            registerManifest(moduleId, host, existing?.manifest)
        }
    }

    /**
     * Toggles user consent for [hostname] under a module's "Allowed Websites" list.
     *
     * Refuses modification (`returns false`) when the module explicitly declares `domains`
     * in its `manifest.json` — declared allowlists cannot be overridden at runtime.
     */
    fun setHostAllowed(moduleId: String, hostname: String, allowed: Boolean): Boolean {
        val normalized = ModuleUrlGuard.normalizeHost(hostname)
        if (normalized.isBlank()) return false
        synchronized(lock) {
            val snap = _snapshot.value
            val state = snap.modules[moduleId] ?: return false
            if (state.hasDeclaredDomains) {
                return false
            }
            val nextApproved = if (allowed) {
                state.userApprovedHosts + normalized
            } else {
                state.userApprovedHosts - normalized
            }
            val nextObserved = state.observedBlockedHosts + normalized
            val updated = snap.copy(
                modules = snap.modules + (
                    moduleId to state.copy(
                        userApprovedHosts = nextApproved,
                        observedBlockedHosts = nextObserved,
                    )
                ),
            )
            _snapshot.value = updated
            persistLocked(updated)
            return true
        }
    }

    override fun record(
        moduleId: String,
        hostname: String,
        path: String,
        httpStatus: Int?,
        verdict: AuditVerdict,
        reason: String,
    ) {
        val normalizedHost = ModuleUrlGuard.normalizeHost(hostname)
        synchronized(lock) {
            val snap = _snapshot.value
            val existingState = snap.modules[moduleId]
            val shouldRecordObserved = verdict == AuditVerdict.BLOCKED &&
                existingState != null &&
                !existingState.hasDeclaredDomains &&
                normalizedHost.isNotBlank() &&
                normalizedHost != existingState.originHost &&
                ModuleUrlGuard.classifySsrfHost(normalizedHost) == null &&
                !reason.contains("downgrade", ignoreCase = true)

            val updatedModules = if (shouldRecordObserved && existingState != null) {
                snap.modules + (
                    moduleId to existingState.copy(
                        observedBlockedHosts = (existingState.observedBlockedHosts + normalizedHost)
                            .take(MAX_OBSERVED_HOSTS)
                            .toSet(),
                    )
                )
            } else {
                snap.modules
            }

            val entry = ModuleAuditLogEntry(
                id = nextAuditId.getAndIncrement(),
                timestampMs = System.currentTimeMillis(),
                moduleId = moduleId,
                hostname = normalizedHost.ifBlank { "(unknown)" },
                path = "/", // Module paths can carry keys, so only the host is kept.
                httpStatus = httpStatus,
                verdict = verdict,
                reason = reason,
            )
            val prevLogs = snap.auditLogs[moduleId].orEmpty()
            val nextLogs = (listOf(entry) + prevLogs).take(MAX_AUDIT_ENTRIES_PER_MODULE)
            val updated = snap.copy(
                modules = updatedModules,
                auditLogs = snap.auditLogs + (moduleId to nextLogs),
            )
            _snapshot.value = updated
            persistLocked(updated)
        }
    }

    fun clearAuditLog(moduleId: String) {
        synchronized(lock) {
            val snap = _snapshot.value
            val updated = snap.copy(auditLogs = snap.auditLogs - moduleId)
            _snapshot.value = updated
            persistLocked(updated)
        }
    }

    fun removeModule(moduleId: String) {
        synchronized(lock) {
            val snap = _snapshot.value
            val updated = snap.copy(
                modules = snap.modules - moduleId,
                auditLogs = snap.auditLogs - moduleId,
            )
            _snapshot.value = updated
            persistLocked(updated)
        }
    }

    companion object {
        const val MAX_AUDIT_ENTRIES_PER_MODULE = 100
        private const val MAX_OBSERVED_HOSTS = 32
        private const val KEY_SNAPSHOT_JSON = "module_security_snapshot_json"
    }
}
