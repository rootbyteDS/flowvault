package de.flown8tive.flowvault.notify.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MarkChatRead
import androidx.compose.material.icons.filled.MarkChatUnread
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.NotificationsPaused
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SwipeLeft
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.flown8tive.flowvault.notify.data.MessageEntity
import de.flown8tive.flowvault.notify.model.DiagnosisDto
import de.flown8tive.flowvault.notify.model.GoldenCircleCopy
import de.flown8tive.flowvault.notify.model.MessageCategoryHelper
import de.flown8tive.flowvault.notify.model.MessageDto
import de.flown8tive.flowvault.notify.model.N8nLinkHelper
import de.flown8tive.flowvault.notify.model.RollbackChallengeDto
import de.flown8tive.flowvault.notify.ui.theme.FvColors
import de.flown8tive.flowvault.notify.ui.theme.parseHexColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ChatFilter(val label: String) {
    ALL("Alle"),
    UNREAD("Ungelesen"),
    FAILS("Störungen"),
    CHANGES("Änderungen"),
}

internal data class UiChatMessage(
    val dto: MessageDto,
    val unread: Boolean,
    val diagnosis: DiagnosisDto?,
)

private sealed interface ChatListEntry {
    val stableKey: String

    data class DayDivider(val label: String) : ChatListEntry {
        override val stableKey: String = "day:$label"
    }

    data class MessageItem(val item: UiChatMessage) : ChatListEntry {
        override val stableKey: String = "msg:${item.dto.seq}"
    }
}

/**
 * Kanalverlauf:
 * - Schlanker Header oben mit Zurück-Pfeil, Status, n8n-Sprung und Kanal-Menü (`⋯`).
 * - Tages-Trenner + smartes Auto-Scroll (unterbricht Lesen weiter oben nicht).
 * - Eine einzige schlanke Filter- & Gelesen-Leiste am unteren Rand.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    vm: AppViewModel,
    instanceId: Int?,
    title: String,
    focusSeq: Long? = null,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val nowMs = rememberRelativeTimeTick()
    val rawMessages: List<MessageEntity> by remember(instanceId) {
        if (instanceId != null) vm.messagesForInstance(instanceId) else vm.openAlerts
    }.collectAsState(initial = emptyList())
    val channels by vm.channels.collectAsState()
    val channel = remember(channels, instanceId) { channels.firstOrNull { it.instanceId == instanceId } }

    val allowRollback by vm.allowRollback.collectAsState()
    val analyzingSeqs by vm.analyzingSeqs.collectAsState()
    val rollbackBusy by vm.rollbackBusy.collectAsState()
    val pendingIgnores by vm.pendingAlertDismissals.collectAsState()

    var filter by remember { mutableStateOf(ChatFilter.ALL) }
    var ignoreTarget by remember { mutableStateOf<MessageDto?>(null) }
    var showSwipeHint by remember { mutableStateOf(!vm.prefs.swipeHintSeen) }
    var selectedDetail by remember { mutableStateOf<UiChatMessage?>(null) }
    var channelMenuOpen by remember { mutableStateOf(false) }
    var highlightedSeq by remember(focusSeq) { mutableStateOf(focusSeq) }
    var didInitialScroll by remember(instanceId, filter) { mutableStateOf(false) }
    var didFocusScroll by remember(focusSeq) { mutableStateOf(false) }
    var lastMessageCount by remember(instanceId, filter) { mutableIntStateOf(0) }
    var newMessagesBelow by remember(instanceId, filter) { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    DisposableEffect(instanceId) {
        vm.setActiveInstance(instanceId)
        onDispose { vm.setActiveInstance(null) }
    }

    val unreadCountInChat = remember(rawMessages) { rawMessages.count { it.unread } }

    val messages = remember(rawMessages, filter) {
        rawMessages.map { UiChatMessage(it.toDto(), it.unread, it.decodedDiagnosis()) }.filter { m ->
            when (filter) {
                ChatFilter.ALL -> true
                ChatFilter.UNREAD -> m.unread
                ChatFilter.FAILS -> MessageCategoryHelper.isFail(m.dto.kind) || MessageCategoryHelper.isRecovery(m.dto.kind)
                ChatFilter.CHANGES -> MessageCategoryHelper.isChange(m.dto.kind)
            }
        }
    }

    val entries = remember(messages, nowMs) {
        buildList {
            var lastDay: String? = null
            messages.forEach { msg ->
                val day = formatDayHeader(msg.dto.updatedAt, nowMs)
                if (day != lastDay) {
                    lastDay = day
                    add(ChatListEntry.DayDivider(day))
                }
                add(ChatListEntry.MessageItem(msg))
            }
        }
    }

    // Smartes Auto-Scroll & Direktsprung aus der Suche
    LaunchedEffect(entries.size, focusSeq) {
        if (entries.isEmpty() || instanceId == null) return@LaunchedEffect

        if (focusSeq != null && !didFocusScroll) {
            val targetIdx = entries.indexOfFirst { it is ChatListEntry.MessageItem && it.item.dto.seq == focusSeq }
            if (targetIdx >= 0) {
                didFocusScroll = true
                didInitialScroll = true
                lastMessageCount = messages.size
                listState.scrollToItem(targetIdx)
                delay(2_400)
                highlightedSeq = null
                return@LaunchedEffect
            }
        }

        if (!didInitialScroll) {
            didInitialScroll = true
            lastMessageCount = messages.size
            listState.scrollToItem(entries.lastIndex)
        } else if (messages.size > lastMessageCount) {
            val added = messages.size - lastMessageCount
            lastMessageCount = messages.size
            if (!listState.canScrollForward) {
                listState.animateScrollToItem(entries.lastIndex)
            } else {
                newMessagesBelow += added
            }
        } else {
            lastMessageCount = messages.size
        }
    }

    LaunchedEffect(listState.canScrollForward) {
        if (!listState.canScrollForward && newMessagesBelow > 0) {
            newMessagesBelow = 0
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(FvColors.Bg)) {
        // ─── Kompakter Top-Header mit Zurück-Pfeil & Kanal-Optionen ───
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(FvColors.Sidebar)
                .padding(start = 4.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück", tint = FvColors.Text)
            }
            val dotColor = channel?.color?.let { parseHexColor(it) } ?: FvColors.Accent
            Box(Modifier.size(10.dp).clip(CircleShape).background(dotColor))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    fontWeight = FontWeight.SemiBold,
                    color = FvColors.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (unreadCountInChat > 0) "$unreadCountInChat ungelesen" else "${rawMessages.size} Meldungen",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (unreadCountInChat > 0) FvColors.AccentHi else FvColors.Muted,
                )
            }
            if (!channel?.instanceUrl.isNullOrBlank()) {
                IconButton(onClick = { openExternalUrl(context, channel?.instanceUrl) }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "n8n-Instanz öffnen", tint = FvColors.AccentHi, modifier = Modifier.size(20.dp))
                }
            }
            if (instanceId != null) {
                IconButton(onClick = { channelMenuOpen = true }) {
                    Icon(Icons.Default.MoreHoriz, contentDescription = "Kanal-Aktionen", tint = FvColors.Text)
                }
            } else {
                IconButton(onClick = { vm.refresh() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Aktualisieren", tint = FvColors.Text)
                }
            }
        }
        HorizontalDivider(color = FvColors.Line)

        // ─── Nachrichten-Stream (unten verankert, mit Tages-Trennern) ───
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (entries.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (filter == ChatFilter.UNREAD) "Keine ungelesenen Meldungen in diesem Kanal." else "Noch keine Nachrichten in diesem Kanal.",
                        color = FvColors.Dim,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
                ) {
                    items(entries, key = { it.stableKey }) { entry ->
                        when (entry) {
                            is ChatListEntry.DayDivider -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        entry.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = FvColors.Dim,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(FvColors.Panel)
                                            .border(1.dp, FvColors.Line, RoundedCornerShape(50))
                                            .padding(horizontal = 12.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            is ChatListEntry.MessageItem -> {
                                val item = entry.item
                                val msg = item.dto
                                val rollbackVerId = msg.metadata.rollback?.versionId ?: item.diagnosis?.rollbackVersionId
                                val rollbackVerNum = msg.metadata.rollback?.number ?: item.diagnosis?.rollbackVersionNumber
                                Box(modifier = Modifier.animateItem()) {
                                    SwipeableMessageCard(
                                        msg = msg,
                                        unread = item.unread,
                                        diagnosis = item.diagnosis,
                                        isAnalyzing = analyzingSeqs.contains(msg.seq),
                                        allowRollback = allowRollback,
                                        rollbackBusy = rollbackBusy,
                                        rollbackVersionNumber = rollbackVerNum,
                                        channelInstanceUrl = channel?.instanceUrl,
                                        showInstance = instanceId == null,
                                        nowMs = nowMs,
                                        highlighted = highlightedSeq == msg.seq,
                                        onOpenSheet = { selectedDetail = item },
                                        onToggleUnread = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            vm.setMessageUnread(msg.seq, msg.instance.id, !item.unread)
                                        },
                                        onAnalyze = { vm.analyzeMessage(msg.seq) },
                                        onRollback = {
                                            val wfId = msg.workflow?.id
                                            if (!allowRollback) {
                                                vm.showBanner("Rollback in FlowVault Web unter „Einstellungen → Mobile App“ freischalten.")
                                            } else if (wfId != null && rollbackVerId != null) {
                                                vm.requestRollback(wfId, rollbackVerId)
                                            }
                                        },
                                        ignorePending = msg.alertId != null && msg.alertId in pendingIgnores,
                                        onOpenIgnore = { ignoreTarget = msg },
                                    )
                                }
                            }
                        }
                    }
                }

                if ((listState.canScrollForward || newMessagesBelow > 0) && entries.isNotEmpty()) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            newMessagesBelow = 0
                            scope.launch { listState.animateScrollToItem(entries.lastIndex) }
                        },
                        containerColor = FvColors.AccentStrong,
                        contentColor = Color.White,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(14.dp),
                        icon = { Icon(Icons.Default.KeyboardArrowDown, contentDescription = null) },
                        text = {
                            Text(
                                if (newMessagesBelow > 0) {
                                    "$newMessagesBelow neue Meldung${if (newMessagesBelow == 1) "" else "en"}"
                                } else {
                                    "Neueste"
                                },
                            )
                        },
                    )
                }
            }
        }

        if (showSwipeHint && messages.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FvColors.Panel2)
                    .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.SwipeLeft, contentDescription = null, tint = FvColors.AccentHi, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Tipp: Karte seitlich wischen = gelesen / ungelesen",
                    style = MaterialTheme.typography.bodySmall,
                    color = FvColors.Muted,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    vm.prefs.swipeHintSeen = true
                    showSwipeHint = false
                }) {
                    Text("OK", color = FvColors.AccentHi)
                }
            }
        }

        // ─── Eine einzige schlanke untere Filter- & Aktionsleiste ───
        if (instanceId != null) {
            HorizontalDivider(color = FvColors.Line2)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FvColors.Sidebar)
                    .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(ChatFilter.entries) { item ->
                        val label = if (item == ChatFilter.UNREAD && unreadCountInChat > 0) {
                            "Ungelesen ($unreadCountInChat)"
                        } else {
                            item.label
                        }
                        FilterChip(
                            selected = filter == item,
                            onClick = { filter = item },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = FvColors.AccentStrong,
                                selectedLabelColor = Color.White,
                            ),
                        )
                    }
                }

                if (unreadCountInChat > 0) {
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            vm.markChannelRead(instanceId)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = FvColors.AccentStrong, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Gelesen", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                } else if (rawMessages.isNotEmpty()) {
                    IconButton(onClick = { vm.markChannelUnread(instanceId) }) {
                        Icon(Icons.Default.MarkChatUnread, contentDescription = "Als ungelesen markieren", tint = FvColors.AccentHi)
                    }
                }
            }
        }
    }

    if (channelMenuOpen && instanceId != null) {
        val isMuted = channel?.mutedUntil != null && (channel.mutedUntil == -1L || channel.mutedUntil > System.currentTimeMillis())
        ModalBottomSheet(
            onDismissRequest = { channelMenuOpen = false },
            containerColor = FvColors.Panel,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = FvColors.Text)
                if (!channel?.instanceUrl.isNullOrBlank()) {
                    TextButton(
                        onClick = {
                            val url = channel?.instanceUrl
                            channelMenuOpen = false
                            openExternalUrl(context, url)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = FvColors.AccentHi, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Direkt in n8n-Instanz öffnen", color = FvColors.AccentHi)
                    }
                }
                TextButton(onClick = { vm.refresh(); channelMenuOpen = false }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Jetzt synchronisieren", color = FvColors.Text)
                }
                HorizontalDivider(color = FvColors.Line)
                if (isMuted) {
                    TextButton(onClick = { vm.muteInstance(instanceId, null); channelMenuOpen = false }, modifier = Modifier.fillMaxWidth()) {
                        Text("Stummschaltung aufheben", color = FvColors.Add)
                    }
                } else {
                    TextButton(onClick = { vm.muteInstance(instanceId, 3_600_000L); channelMenuOpen = false }, modifier = Modifier.fillMaxWidth()) {
                        Text("1 Stunde stummschalten", color = FvColors.Text)
                    }
                    TextButton(onClick = { vm.muteInstance(instanceId, 8 * 3_600_000L); channelMenuOpen = false }, modifier = Modifier.fillMaxWidth()) {
                        Text("8 Stunden stummschalten", color = FvColors.Text)
                    }
                    TextButton(onClick = { vm.muteInstance(instanceId, -1L); channelMenuOpen = false }, modifier = Modifier.fillMaxWidth()) {
                        Text("Dauerhaft stummschalten", color = FvColors.Del)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    selectedDetail?.let { item ->
        val liveItem = messages.firstOrNull { it.dto.seq == item.dto.seq } ?: item
        MessageDetailBottomSheet(
            item = liveItem,
            channelInstanceUrl = channel?.instanceUrl,
            analyzingSeqs = analyzingSeqs,
            allowRollback = allowRollback,
            serverUrl = vm.prefs.serverUrl,
            onDismiss = { selectedDetail = null },
            onToggleUnread = { vm.setMessageUnread(liveItem.dto.seq, liveItem.dto.instance.id, !liveItem.unread) },
            onAnalyze = { vm.analyzeMessage(liveItem.dto.seq) },
            onRequestRollback = { wfId, verId ->
                selectedDetail = null
                vm.requestRollback(wfId, verId)
            },
            ignorePending = liveItem.dto.alertId != null && liveItem.dto.alertId in pendingIgnores,
            onOpenIgnore = {
                selectedDetail = null
                ignoreTarget = liveItem.dto
            },
            onCopied = { vm.showBanner("Fehlermeldung in Zwischenablage kopiert") },
        )
    }

    ignoreTarget?.let { target ->
        MessageIgnoreSheet(vm = vm, msg = target, onDismiss = { ignoreTarget = null })
    }
}

/** Verbindet die Ignorieren-/Stummschalten-Auswahl mit dem ViewModel (Chat und Fokus teilen sich das). */
@Composable
internal fun MessageIgnoreSheet(vm: AppViewModel, msg: MessageDto, onDismiss: () -> Unit) {
    IgnoreOptionsSheet(
        msg = msg,
        canIgnoreAlert = msg.isIgnorableAlert(),
        onDismiss = onDismiss,
        onIgnoreAlert = { msg.alertId?.let { vm.ignoreAlert(it) } },
        onMuteWorkflow = { durationMs ->
            msg.workflow?.let { vm.muteWorkflowWithUndo(it.id, it.name, durationMs) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RollbackBottomSheet(
    challenge: RollbackChallengeDto,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = FvColors.Panel,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Fingerprint, contentDescription = null, tint = FvColors.AccentHi, modifier = Modifier.size(26.dp))
                Text(
                    "Auf Version v${challenge.targetVersionNumber} zurückspielen?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = FvColors.Text,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(FvColors.Panel2)
                    .border(1.dp, FvColors.Line2, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "v${challenge.currentVersionNumber} → v${challenge.targetVersionNumber}",
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = FvColors.AccentHi,
                )
                Text(challenge.workflowName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = FvColors.Text)
                Text("Instanz: ${challenge.instanceName}", style = MaterialTheme.typography.bodySmall, color = FvColors.Muted)
            }
            Text(
                "Deine Biometrie entsperrt den Hardware-Schlüssel im Android Keystore und signiert diese 60-Sekunden-Einmalfreigabe.",
                style = MaterialTheme.typography.bodySmall,
                color = FvColors.Muted,
            )
            Button(
                enabled = !busy,
                onClick = onConfirm,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = FvColors.AccentStrong, contentColor = Color.White),
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Mit Biometrie bestätigen", fontWeight = FontWeight.SemiBold)
                }
            }
            OutlinedButton(
                enabled = !busy,
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().height(46.dp),
            ) {
                Text("Abbrechen", color = FvColors.Muted)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MessageDetailBottomSheet(
    item: UiChatMessage,
    channelInstanceUrl: String?,
    analyzingSeqs: Set<Long>,
    allowRollback: Boolean,
    serverUrl: String?,
    onDismiss: () -> Unit,
    onToggleUnread: () -> Unit,
    onAnalyze: () -> Unit,
    onRequestRollback: (Int, Int) -> Unit,
    ignorePending: Boolean,
    onOpenIgnore: () -> Unit,
    onCopied: () -> Unit = {},
    onShowInChannel: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val msg = item.dto
    val liveDiag = item.diagnosis
    val isUnread = item.unread
    val rollbackVerId = msg.metadata.rollback?.versionId ?: liveDiag?.rollbackVersionId
    val rollbackVerNum = msg.metadata.rollback?.number ?: liveDiag?.rollbackVersionNumber
    val n8nLinks = remember(msg, channelInstanceUrl) { N8nLinkHelper.resolve(msg, channelInstanceUrl) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = FvColors.Panel,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(msg.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = FvColors.Text)
            Text(
                "${msg.instance.name} · ${SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.GERMANY).format(Date(msg.updatedAt))}",
                style = MaterialTheme.typography.labelSmall,
                color = FvColors.Dim,
            )

            if (onShowInChannel != null) {
                Button(
                    onClick = onShowInChannel,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = FvColors.AccentStrong, contentColor = Color.White),
                ) {
                    Text("Im Kanal „${msg.instance.name}“ anzeigen", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }

            liveDiag?.let { DiagnosisBox(it) }

            Text("Fehlermeldung & Details", style = MaterialTheme.typography.labelMedium, color = FvColors.Muted)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(FvColors.Panel3)
                    .padding(12.dp),
            ) {
                Text(
                    msg.metadata.errorMessage ?: msg.body,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = FvColors.Text,
                )
            }
            msg.metadata.failingNodes?.takeIf { it.isNotEmpty() }?.let { nodes ->
                Text("Betroffene Nodes", style = MaterialTheme.typography.labelMedium, color = FvColors.Muted)
                nodes.forEach { n ->
                    Text(
                        "• ${n.name} (${Math.round(n.rate * 100)} %, ${n.failed}×) ${n.lastMessage.orEmpty()}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = FvColors.Muted,
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AssistChip(
                    onClick = onToggleUnread,
                    label = { Text(if (isUnread) "Als gelesen markieren" else "Als ungelesen markieren") },
                    leadingIcon = {
                        Icon(
                            if (isUnread) Icons.Default.MarkEmailRead else Icons.Default.MarkEmailUnread,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
                if (MessageCategoryHelper.isFail(msg.kind) && msg.workflow != null) {
                    AssistChip(
                        onClick = onAnalyze,
                        label = { Text(if (analyzingSeqs.contains(msg.seq)) "Analysiere…" else "Ursache analysieren") },
                        leadingIcon = { Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                }
                if (msg.workflow != null && rollbackVerId != null && rollbackVerNum != null && allowRollback) {
                    AssistChip(
                        onClick = { onRequestRollback(msg.workflow.id, rollbackVerId) },
                        label = { Text("Auf v$rollbackVerNum zurückspielen") },
                        leadingIcon = { Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                }
                if (msg.isIgnorableAlert() && !ignorePending) {
                    AssistChip(
                        onClick = onOpenIgnore,
                        label = { Text("Alarm ignorieren…") },
                        leadingIcon = { Icon(Icons.Default.NotificationsPaused, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                } else if (msg.workflow != null && !msg.isAlertKind()) {
                    AssistChip(
                        onClick = onOpenIgnore,
                        label = { Text("Stummschalten…") },
                        leadingIcon = { Icon(Icons.Default.NotificationsPaused, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                }
                AssistChip(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("FlowVault", msg.metadata.errorMessage ?: msg.body))
                        onCopied()
                    },
                    label = { Text("Kopieren") },
                    leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
                if (n8nLinks.executionUrl != null) {
                    AssistChip(
                        onClick = { openExternalUrl(context, n8nLinks.executionUrl) },
                        label = { Text("Execution in n8n") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp), tint = FvColors.AccentHi) },
                    )
                }
                if (n8nLinks.workflowUrl != null) {
                    AssistChip(
                        onClick = { openExternalUrl(context, n8nLinks.workflowUrl) },
                        label = { Text("Workflow in n8n") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                }
                if (n8nLinks.instanceUrl != null) {
                    AssistChip(
                        onClick = { openExternalUrl(context, n8nLinks.instanceUrl) },
                        label = { Text("n8n-Instanz") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                }
                if (!msg.metadata.webPath.isNullOrBlank()) {
                    AssistChip(
                        onClick = { openInWeb(context, serverUrl, msg.metadata.webPath) },
                        label = { Text("In FlowVault") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SwipeableMessageCard(
    msg: MessageDto,
    unread: Boolean,
    diagnosis: DiagnosisDto?,
    isAnalyzing: Boolean,
    allowRollback: Boolean,
    rollbackBusy: Boolean,
    rollbackVersionNumber: Int?,
    channelInstanceUrl: String?,
    showInstance: Boolean,
    nowMs: Long = System.currentTimeMillis(),
    highlighted: Boolean = false,
    onOpenSheet: () -> Unit,
    onToggleUnread: () -> Unit,
    onAnalyze: () -> Unit,
    onRollback: () -> Unit,
    ignorePending: Boolean,
    onOpenIgnore: () -> Unit,
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.StartToEnd || value == SwipeToDismissBoxValue.EndToStart) {
                onToggleUnread()
            }
            false
        },
    )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            val alignEnd = dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (unread) FvColors.Add.copy(alpha = 0.24f) else FvColors.Accent.copy(alpha = 0.24f))
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
            ) {
                Icon(
                    if (unread) Icons.Default.MarkChatRead else Icons.Default.MarkChatUnread,
                    contentDescription = null,
                    tint = if (unread) FvColors.Add else FvColors.AccentHi,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (unread) "Als gelesen" else "Als ungelesen",
                    fontWeight = FontWeight.SemiBold,
                    color = FvColors.Text,
                )
            }
        },
        content = {
            GoldenCircleMessengerCard(
                msg = msg,
                unread = unread,
                diagnosis = diagnosis,
                isAnalyzing = isAnalyzing,
                allowRollback = allowRollback,
                rollbackBusy = rollbackBusy,
                rollbackVersionNumber = rollbackVersionNumber,
                channelInstanceUrl = channelInstanceUrl,
                showInstance = showInstance,
                nowMs = nowMs,
                highlighted = highlighted,
                onOpenSheet = onOpenSheet,
                onToggleUnread = onToggleUnread,
                onAnalyze = onAnalyze,
                onRollback = onRollback,
                ignorePending = ignorePending,
                onOpenIgnore = onOpenIgnore,
            )
        },
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun GoldenCircleMessengerCard(
    msg: MessageDto,
    unread: Boolean,
    diagnosis: DiagnosisDto?,
    isAnalyzing: Boolean,
    allowRollback: Boolean,
    rollbackBusy: Boolean,
    rollbackVersionNumber: Int?,
    channelInstanceUrl: String?,
    showInstance: Boolean,
    nowMs: Long = System.currentTimeMillis(),
    highlighted: Boolean = false,
    onOpenSheet: () -> Unit,
    onToggleUnread: () -> Unit,
    onAnalyze: () -> Unit,
    onRollback: () -> Unit,
    ignorePending: Boolean,
    onOpenIgnore: () -> Unit,
) {
    val context = LocalContext.current
    val framing = remember(msg) { GoldenCircleCopy.frame(msg) }
    val n8nLinks = remember(msg, channelInstanceUrl) { N8nLinkHelper.resolve(msg, channelInstanceUrl) }

    val stripeColor: Color = when {
        MessageCategoryHelper.isRecovery(msg.kind) -> FvColors.Add
        msg.severity == "critical" || msg.kind == "execution_failed" || msg.kind == "workflow_deleted" -> FvColors.Del
        msg.kind == "workflow_changed" || msg.kind == "health_poll_error" -> FvColors.Mod
        msg.kind == "workflow_created" -> FvColors.Add
        else -> FvColors.Info
    }

    val borderWidth = if (highlighted) 2.dp else 1.dp
    val borderColor = when {
        highlighted -> FvColors.AccentHi
        unread -> FvColors.Accent.copy(alpha = 0.55f)
        else -> FvColors.Line
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (unread) FvColors.Panel2 else FvColors.Panel)
            .drawBehind {
                drawRect(
                    color = stripeColor,
                    size = Size(width = 4.dp.toPx(), height = size.height),
                )
            }
            .border(width = borderWidth, color = borderColor, shape = RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onOpenSheet, onLongClick = onToggleUnread)
            .padding(start = 16.dp, end = 13.dp, top = 12.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // ─── Entzerrte Kopfzeile: links Badge (+ ×N), rechts Zeitstempel + runder Gelesen-Button ───
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(stripeColor.copy(alpha = 0.18f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    framing.whyBadge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = stripeColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (msg.groupCount > 1) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(FvColors.Del.copy(alpha = 0.25f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("×${msg.groupCount}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = FvColors.Text)
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                formatRelativeTime(msg.updatedAt, nowMs),
                style = MaterialTheme.typography.labelSmall,
                color = if (unread) FvColors.AccentHi else FvColors.Dim,
                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
            )
            ReadToggleButton(unread = unread, onToggle = onToggleUnread)
        }

        if (showInstance) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(parseHexColor(msg.instance.color)))
                Text(
                    msg.instance.name,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = FvColors.AccentHi,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Text(
            framing.whyHeadline,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (unread) FontWeight.Bold else FontWeight.SemiBold,
            color = FvColors.Text,
        )
        Text(
            framing.whyImpact,
            style = MaterialTheme.typography.bodySmall,
            color = FvColors.Muted,
        )

        msg.metadata.aiSummary?.details?.takeIf { it.isNotEmpty() }?.let { bullets ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                bullets.take(3).forEach { bullet ->
                    Text("• $bullet", style = MaterialTheme.typography.bodySmall, color = FvColors.Muted)
                }
            }
        }

        if (diagnosis != null) {
            DiagnosisBox(diagnosis)
        } else if (framing.howRecommendation != null && msg.resolvedBySeq == null) {
            Text(
                "Nächster Schritt: ${framing.howRecommendation}",
                style = MaterialTheme.typography.labelSmall,
                color = FvColors.AccentHi,
            )
        }

        val canRollback = msg.workflow != null && rollbackVersionNumber != null && msg.resolvedBySeq == null
        val canAnalyze = MessageCategoryHelper.isFail(msg.kind) && msg.workflow != null
        val canIgnoreAlert = msg.isIgnorableAlert()
        val canMute = !canIgnoreAlert && canAnalyze && msg.resolvedBySeq == null
        val primary = when {
            canRollback && allowRollback -> "rollback"
            canAnalyze && diagnosis == null -> "analyze"
            else -> null
        }

        if (canRollback || canAnalyze || (n8nLinks.primaryUrl != null && n8nLinks.primaryLabel != null) || (canIgnoreAlert && !ignorePending) || canMute) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canRollback) {
                    CardActionButton(
                        label = "Auf v$rollbackVersionNumber zurück",
                        icon = if (allowRollback) Icons.Default.Fingerprint else Icons.Default.Lock,
                        onClick = onRollback,
                        emphasis = if (primary == "rollback") ActionEmphasis.Primary else ActionEmphasis.Secondary,
                        color = if (allowRollback) FvColors.Add else FvColors.Dim,
                        enabled = !rollbackBusy,
                    )
                }
                if (canAnalyze) {
                    CardActionButton(
                        label = when {
                            isAnalyzing -> "Analysiere…"
                            diagnosis == null -> "Ursache analysieren"
                            else -> "Neu analysieren"
                        },
                        icon = Icons.Default.AutoFixHigh,
                        onClick = onAnalyze,
                        emphasis = if (primary == "analyze") ActionEmphasis.Primary else ActionEmphasis.Secondary,
                        enabled = !isAnalyzing,
                        loading = isAnalyzing,
                    )
                }
                if (n8nLinks.primaryUrl != null && n8nLinks.primaryLabel != null) {
                    CardActionButton(
                        label = n8nLinks.primaryLabel,
                        icon = Icons.AutoMirrored.Filled.OpenInNew,
                        onClick = { openExternalUrl(context, n8nLinks.primaryUrl) },
                        color = FvColors.Info,
                    )
                }
                if (canIgnoreAlert && !ignorePending) {
                    CardActionButton(
                        label = "Ignorieren…",
                        icon = Icons.Default.NotificationsPaused,
                        onClick = onOpenIgnore,
                        color = FvColors.Muted,
                    )
                } else if (canMute) {
                    CardActionButton(
                        label = "Stummschalten…",
                        icon = Icons.Default.NotificationsPaused,
                        onClick = onOpenIgnore,
                        color = FvColors.Muted,
                    )
                }
            }
        }

        if (canIgnoreAlert && ignorePending) {
            Text(
                "Alarm wird ignoriert – über „Rückgängig“ unten zurücknehmen.",
                style = MaterialTheme.typography.labelSmall,
                color = FvColors.Muted,
            )
        }

        // ─── Klarer Einstieg ins Detail-Sheet (ohne doppeltes Inline-Accordion) ───
        HorizontalDivider(color = FvColors.Line)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val metaLabel = buildString {
                msg.workflow?.let { append(it.name) }
                msg.version?.let { append(" · v${it.number}") }
                if (isEmpty()) append("Details & Protokoll")
            }
            Text(
                metaLabel,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = FvColors.Dim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Details", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = FvColors.Muted)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = FvColors.Muted, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
internal fun DiagnosisBox(diag: DiagnosisDto) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(FvColors.Panel3)
            .border(1.dp, FvColors.Accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(12.dp), tint = FvColors.Add)
            Text(
                if (diag.source == "ai") "KI-DIAGNOSE · E2E-VERSCHLÜSSELT" else "DIFF-DIAGNOSE · E2E-VERSCHLÜSSELT",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = FvColors.AccentHi,
            )
        }
        Text(diag.headline, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = FvColors.Text)
        Text(diag.cause, style = MaterialTheme.typography.bodySmall, color = FvColors.Muted)
        diag.culpritChange?.let { culprit ->
            Text("Auslösende Änderung: $culprit", style = MaterialTheme.typography.bodySmall, color = FvColors.Mod)
        }
        diag.suggestedFix.forEach { step ->
            Text("→ $step", style = MaterialTheme.typography.bodySmall, color = FvColors.Text)
        }
    }
}

internal fun openExternalUrl(context: Context, url: String?) {
    val clean = url?.trim().orEmpty()
    if (!(clean.startsWith("https://") || clean.startsWith("http://"))) return
    val uri = runCatching { Uri.parse(clean) }.getOrNull() ?: return
    runCatching {
        CustomTabsIntent.Builder().build().launchUrl(context, uri)
    }.onFailure {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

internal fun openInWeb(context: Context, serverUrl: String?, webPath: String?) {
    if (serverUrl.isNullOrBlank() || webPath.isNullOrBlank()) return
    val fullUrl = "${serverUrl.trimEnd('/')}/${webPath.trimStart('/')}"
    openExternalUrl(context, fullUrl)
}
