package de.flown8tive.flowvault.notify.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flown8tive.flowvault.notify.FlowVaultApp
import de.flown8tive.flowvault.notify.data.ChannelEntity
import de.flown8tive.flowvault.notify.data.ConnectionState
import de.flown8tive.flowvault.notify.data.MessageEntity
import de.flown8tive.flowvault.notify.model.DeliveryMode
import de.flown8tive.flowvault.notify.model.QuietHoursDto
import de.flown8tive.flowvault.notify.model.RollbackChallengeDto
import de.flown8tive.flowvault.notify.push.UnifiedPushManager
import de.flown8tive.flowvault.notify.service.RealtimeSyncService
import de.flown8tive.flowvault.notify.service.SyncWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.sse.EventSource
import java.util.concurrent.atomic.AtomicLong

/** Kurzmeldung unten im Bildschirm, optional mit einer Aktion wie „Rückgängig“. */
data class Banner(
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)

/** So lange bleibt „Rückgängig“ möglich; entspricht ungefähr `SnackbarDuration.Long`. */
const val UNDO_WINDOW_MS = 10_000L

internal fun formatMuteDuration(durationMs: Long): String {
    val hours = durationMs / 3_600_000L
    return when {
        hours >= 24 && hours % 24 == 0L -> if (hours == 24L) "für 24 Stunden" else "für ${hours / 24} Tage"
        hours == 1L -> "für 1 Stunde"
        hours > 1 -> "für $hours Stunden"
        else -> "für ${durationMs / 60_000L} Minuten"
    }
}

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as FlowVaultApp
    private val repo = app.repository
    val prefs = app.prefs

    private val _isPaired = MutableStateFlow(prefs.isPaired)
    val isPaired: StateFlow<Boolean> = _isPaired.asStateFlow()

    private val _deliveryMode = MutableStateFlow(prefs.deliveryMode)
    val deliveryMode: StateFlow<DeliveryMode> = _deliveryMode.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _analyzingSeqs = MutableStateFlow<Set<Long>>(emptySet())
    val analyzingSeqs: StateFlow<Set<Long>> = _analyzingSeqs.asStateFlow()

    private val _pendingRollback = MutableStateFlow<RollbackChallengeDto?>(null)
    val pendingRollback: StateFlow<RollbackChallengeDto?> = _pendingRollback.asStateFlow()

    private val _rollbackBusy = MutableStateFlow(false)
    val rollbackBusy: StateFlow<Boolean> = _rollbackBusy.asStateFlow()

    private val _banner = MutableStateFlow<Banner?>(null)
    val banner: StateFlow<Banner?> = _banner.asStateFlow()

    /** Alarme, deren Ignorierung vorgemerkt ist und noch rückgängig gemacht werden kann. */
    val pendingAlertDismissals: StateFlow<Set<Int>> = repo.pendingAlertDismissals

    val connectionState: StateFlow<ConnectionState> = repo.connectionState
    val lastHeartbeatAt: StateFlow<Long> = repo.lastHeartbeatFlow
    val allowRollback: StateFlow<Boolean> = repo.allowRollbackFlow
    val channels: StateFlow<List<ChannelEntity>> = repo.channelsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val openAlerts: StateFlow<List<MessageEntity>> = repo.openAlertMessagesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val unreadMessages: StateFlow<List<MessageEntity>> = repo.unreadMessagesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val fgStreamGen = AtomicLong(0L)
    private var foregroundStream: EventSource? = null
    private var reconnectJob: Job? = null

    init {
        if (prefs.isPaired) {
            ensureRealtimeRunningIfConfigured()
            refresh()
            startForegroundStream()
        }
    }

    private fun ensureRealtimeRunningIfConfigured() {
        if (prefs.deliveryMode == DeliveryMode.REALTIME_SERVICE) {
            RealtimeSyncService.start(app)
        }
    }

    fun clearBanner() {
        _banner.value = null
    }

    fun showBanner(msg: String?) {
        _banner.value = msg?.let { Banner(it) }
    }

    fun setActiveInstance(instanceId: Int?) {
        repo.activeInstanceId = instanceId
        if (instanceId != null && instanceId > 0) {
            viewModelScope.launch {
                runCatching { repo.loadInstanceHistory(instanceId) }
            }
        }
    }

    fun messagesForInstance(instanceId: Int): Flow<List<MessageEntity>> = repo.messagesForInstance(instanceId)
    fun searchMessages(query: String): Flow<List<MessageEntity>> = repo.searchMessages(query)

    fun pair(serverUrl: String, code: String, deviceName: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _busy.value = true
            showBanner(null)
            try {
                repo.pair(serverUrl, code, deviceName)
                _deliveryMode.value = prefs.deliveryMode
                _isPaired.value = true
                SyncWorker.schedulePeriodic(app)
                ensureRealtimeRunningIfConfigured()
                onSuccess()
            } catch (e: Exception) {
                showBanner(e.message ?: "Kopplung fehlgeschlagen")
            } finally {
                _busy.value = false
            }
        }
    }

    fun refresh() {
        if (!prefs.isPaired) return
        viewModelScope.launch {
            _busy.value = true
            try {
                repo.syncFull(notifyNew = false)
            } catch (e: Exception) {
                showBanner(e.message ?: "Sync fehlgeschlagen")
            } finally {
                _busy.value = false
            }
        }
    }

    fun reconnectRealtime() {
        if (!prefs.isPaired) return
        if (prefs.deliveryMode == DeliveryMode.REALTIME_SERVICE) {
            RealtimeSyncService.reconnectNow(app)
            showBanner("Echtzeit-Verbindung wird neu aufgebaut…")
        } else {
            startForegroundStream()
            refresh()
        }
    }

    fun sendSelfTest() {
        viewModelScope.launch {
            _busy.value = true
            try {
                repo.sendSelfTest()
                showBanner("Test-Signal ausgelöst – Benachrichtigung sollte sofort erscheinen")
            } catch (e: Exception) {
                showBanner(e.message ?: "Test fehlgeschlagen")
            } finally {
                _busy.value = false
            }
        }
    }

    fun analyzeMessage(seq: Long) {
        if (_analyzingSeqs.value.contains(seq)) return
        viewModelScope.launch {
            _analyzingSeqs.value = _analyzingSeqs.value + seq
            try {
                repo.analyzeMessage(seq)
            } catch (e: Exception) {
                showBanner(e.message ?: "Fehleranalyse fehlgeschlagen")
            } finally {
                _analyzingSeqs.value = _analyzingSeqs.value - seq
            }
        }
    }

    fun requestRollback(workflowId: Int, targetVersionId: Int) {
        if (_rollbackBusy.value) return
        viewModelScope.launch {
            _rollbackBusy.value = true
            try {
                val challenge = repo.requestRollbackChallenge(workflowId, targetVersionId)
                _pendingRollback.value = challenge
            } catch (e: Exception) {
                showBanner(e.message ?: "Rollback konnte nicht vorbereitet werden")
            } finally {
                _rollbackBusy.value = false
            }
        }
    }

    fun cancelRollback() {
        _pendingRollback.value = null
    }

    fun executeConfirmedRollback(challenge: RollbackChallengeDto) {
        viewModelScope.launch {
            _rollbackBusy.value = true
            try {
                val res = repo.executeSignedRollback(challenge)
                _pendingRollback.value = null
                showBanner("Version v${res.restoredFromNumber} erfolgreich in n8n zurückgespielt")
            } catch (e: Exception) {
                _pendingRollback.value = null
                showBanner(e.message ?: "Rollback fehlgeschlagen")
            } finally {
                _rollbackBusy.value = false
            }
        }
    }

    fun markChannelRead(instanceId: Int) {
        viewModelScope.launch {
            runCatching { repo.markChannelRead(instanceId) }
                .onSuccess { showBanner("Kanal als gelesen markiert") }
        }
    }

    fun markAllRead() {
        viewModelScope.launch {
            runCatching { repo.markAllRead() }
                .onSuccess { showBanner("Alle Meldungen als gelesen markiert") }
        }
    }

    fun markChannelUnread(instanceId: Int) {
        viewModelScope.launch {
            runCatching { repo.markChannelUnread(instanceId) }
                .onSuccess { showBanner("Kanal als ungelesen markiert") }
        }
    }

    fun setMessageUnread(seq: Long, instanceId: Int, unread: Boolean) {
        viewModelScope.launch {
            runCatching { repo.setMessageUnread(seq, instanceId, unread) }
                .onSuccess {
                    showBanner(if (unread) "Als ungelesen markiert" else "Als gelesen markiert")
                }
        }
    }

    fun muteInstance(instanceId: Int, durationMs: Long?) {
        viewModelScope.launch {
            runCatching { repo.muteInstance(instanceId, durationMs) }
                .onSuccess {
                    showBanner(if (durationMs == null) "Stummschaltung aufgehoben" else "Kanal stummgeschaltet")
                }
                .onFailure { showBanner(it.message) }
        }
    }

    fun muteWorkflow(workflowId: Int, durationMs: Long?) {
        viewModelScope.launch {
            runCatching { repo.muteWorkflow(workflowId, durationMs) }
                .onSuccess { showBanner(if (durationMs == null) "Stummschaltung aufgehoben" else "Workflow stummgeschaltet") }
                .onFailure { showBanner(it.message) }
        }
    }

    /** Schaltet einen Workflow für [durationMs] stumm und bietet direkt „Rückgängig“ an. */
    fun muteWorkflowWithUndo(workflowId: Int, workflowName: String?, durationMs: Long) {
        viewModelScope.launch {
            runCatching { repo.muteWorkflow(workflowId, durationMs) }
                .onSuccess {
                    val who = workflowName?.let { "„$it“" } ?: "Workflow"
                    _banner.value = Banner(
                        text = "$who ${formatMuteDuration(durationMs)} stummgeschaltet",
                        actionLabel = "Rückgängig",
                        onAction = { muteWorkflow(workflowId, null) },
                    )
                }
                .onFailure { showBanner(it.message ?: "Stummschalten fehlgeschlagen") }
        }
    }

    /**
     * Ignoriert einen Fehlerquoten-Alarm für die aktuelle Workflow-Version.
     * Der Server-Aufruf läuft erst nach dem Rückgängig-Fenster, weil sich ein ignorierter Alarm
     * serverseitig nicht wieder öffnen lässt.
     */
    fun ignoreAlert(alertId: Int) {
        if (alertId in repo.pendingAlertDismissals.value) return
        repo.scheduleAlertDismiss(alertId, UNDO_WINDOW_MS) { e ->
            showBanner(e.message ?: "Alarm konnte nicht ignoriert werden")
        }
        _banner.value = Banner(
            text = "Alarm für diese Version ignoriert",
            actionLabel = "Rückgängig",
            onAction = { undoIgnoreAlert(alertId) },
        )
    }

    private fun undoIgnoreAlert(alertId: Int) {
        showBanner(if (repo.cancelAlertDismiss(alertId)) "Alarm ist wieder aktiv" else "Alarm wurde bereits ignoriert")
    }

    fun setDeliveryMode(mode: DeliveryMode, distributorPackage: String? = null) {
        viewModelScope.launch {
            try {
                when (mode) {
                    DeliveryMode.UNIFIED_PUSH -> {
                        stopForegroundStream()
                        RealtimeSyncService.stop(app)
                        val pkg = distributorPackage ?: UnifiedPushManager.discoverDistributors(app).firstOrNull()?.packageName
                        if (pkg == null) {
                            showBanner("Kein UnifiedPush-Distributor (z. B. ntfy) gefunden")
                            return@launch
                        }
                        prefs.unifiedPushDistributor = pkg
                        prefs.deliveryMode = DeliveryMode.UNIFIED_PUSH
                        _deliveryMode.value = DeliveryMode.UNIFIED_PUSH
                        UnifiedPushManager.register(app, pkg)
                        startForegroundStream()
                        showBanner("UnifiedPush-Registrierung angefordert…")
                    }
                    DeliveryMode.REALTIME_SERVICE -> {
                        stopForegroundStream()
                        prefs.unifiedPushDistributor?.let { UnifiedPushManager.unregister(app, it) }
                        repo.updateDelivery(DeliveryMode.REALTIME_SERVICE, null)
                        _deliveryMode.value = DeliveryMode.REALTIME_SERVICE
                        RealtimeSyncService.start(app)
                        showBanner("Echtzeit-Schutz im Hintergrund aktiviert")
                    }
                    DeliveryMode.PERIODIC -> {
                        prefs.unifiedPushDistributor?.let { UnifiedPushManager.unregister(app, it) }
                        RealtimeSyncService.stop(app)
                        repo.updateDelivery(DeliveryMode.PERIODIC, null)
                        _deliveryMode.value = DeliveryMode.PERIODIC
                        SyncWorker.schedulePeriodic(app)
                        startForegroundStream()
                        showBanner("Sparmodus (15-Min.-Sync) aktiviert")
                    }
                }
            } catch (e: Exception) {
                showBanner(e.message ?: "Einstellung konnte nicht gespeichert werden")
            }
        }
    }

    fun saveQuietHours(qh: QuietHoursDto) {
        viewModelScope.launch {
            runCatching { repo.updateQuietHours(qh) }
                .onSuccess { showBanner("Ruhezeiten gespeichert") }
                .onFailure { showBanner(it.message) }
        }
    }

    fun setHideLockscreen(hide: Boolean) {
        prefs.hideLockscreenDetails = hide
    }

    fun unpair() {
        viewModelScope.launch {
            stopForegroundStream()
            RealtimeSyncService.stop(app)
            SyncWorker.cancelAll(app)
            prefs.unifiedPushDistributor?.let { UnifiedPushManager.unregister(app, it) }
            repo.unpair()
            _deliveryMode.value = prefs.deliveryMode
            _isPaired.value = false
        }
    }

    fun startForegroundStream() {
        if (!prefs.isPaired) return
        if (prefs.deliveryMode == DeliveryMode.REALTIME_SERVICE) return
        val url = prefs.serverUrl ?: return
        val token = app.prefs.deviceToken ?: return
        val myGen = fgStreamGen.incrementAndGet()
        foregroundStream?.cancel()
        if (repo.connectionState.value == ConnectionState.OFFLINE) {
            repo.setConnectionState(ConnectionState.CONNECTING)
        }
        foregroundStream = repo.api.openStream(
            serverUrl = url,
            token = token,
            afterSeq = prefs.latestSeq,
            onConnected = {
                if (myGen != fgStreamGen.get()) return@openStream
                repo.recordHeartbeat()
                repo.setConnectionState(ConnectionState.LIVE)
            },
            onHeartbeat = {
                if (myGen != fgStreamGen.get()) return@openStream
                repo.recordHeartbeat()
                repo.setConnectionState(ConnectionState.LIVE)
            },
            onMessage = { dto, isNew ->
                if (myGen != fgStreamGen.get()) return@openStream
                viewModelScope.launch { repo.handleStreamMessage(dto, isNew) }
            },
            onFailure = {
                if (myGen != fgStreamGen.get()) return@openStream
                reconnectJob?.cancel()
                reconnectJob = viewModelScope.launch {
                    delay(3_000)
                    if (myGen == fgStreamGen.get() && prefs.isPaired && prefs.deliveryMode != DeliveryMode.REALTIME_SERVICE) {
                        startForegroundStream()
                    }
                }
            },
        )
    }

    fun stopForegroundStream() {
        fgStreamGen.incrementAndGet()
        reconnectJob?.cancel()
        foregroundStream?.cancel()
        foregroundStream = null
    }

    override fun onCleared() {
        stopForegroundStream()
        super.onCleared()
    }
}
