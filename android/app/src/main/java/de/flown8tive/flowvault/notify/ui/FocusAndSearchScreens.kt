package de.flown8tive.flowvault.notify.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.flown8tive.flowvault.notify.model.MessageCategoryHelper
import de.flown8tive.flowvault.notify.model.MessageDto
import de.flown8tive.flowvault.notify.ui.theme.FvColors

/**
 * „Ungelesen“ leert sich durch Lesen oder Ignorieren; „Offene Alarme“ zeigt laufende Störungen
 * unabhängig vom Lesestatus, bis sie entwarnt oder ignoriert sind.
 */
private enum class FocusFilter {
    UNREAD,
    CRITICAL,
}

/**
 * Einhand-Fokus-Posteingang (Tab 2):
 * Bündelt alle offenen kritischen Störungen & ungelesenen Meldungen über alle Instanzen hinweg.
 * Neueste/wichtigste Karte liegt dank `reverseLayout = true` direkt unten über dem Daumen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusScreen(
    vm: AppViewModel,
    onOpenMessageInChannel: (Int, String, Long) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val nowMs = rememberRelativeTimeTick()
    val channels by vm.channels.collectAsState()
    val openAlerts by vm.openAlerts.collectAsState()
    val unreadMessages by vm.unreadMessages.collectAsState()
    val allowRollback by vm.allowRollback.collectAsState()
    val analyzingSeqs by vm.analyzingSeqs.collectAsState()
    val rollbackBusy by vm.rollbackBusy.collectAsState()
    val pendingIgnores by vm.pendingAlertDismissals.collectAsState()
    var ignoreTarget by remember { mutableStateOf<MessageDto?>(null) }
    val urlByInst = remember(channels) { channels.associate { it.instanceId to it.instanceUrl } }

    var filter by remember { mutableStateOf(FocusFilter.UNREAD) }
    var selectedDetail by remember { mutableStateOf<UiChatMessage?>(null) }

    val combined = remember(openAlerts, unreadMessages, filter) {
        val raw = when (filter) {
            FocusFilter.CRITICAL -> openAlerts
            FocusFilter.UNREAD -> unreadMessages.sortedByDescending { it.updatedAt }
        }
        raw.map { UiChatMessage(it.toDto(), it.unread, it.decodedDiagnosis()) }
    }

    Column(modifier = Modifier.fillMaxSize().background(FvColors.Bg)) {
        // Kompakter Header mit „Alle gelesen“-Aktion
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(FvColors.Sidebar)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Fokus-Posteingang", fontWeight = FontWeight.SemiBold, color = FvColors.Text)
                Text(
                    "${openAlerts.size} kritisch · ${unreadMessages.size} ungelesen",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (openAlerts.isNotEmpty()) Color(0xFFFF8E92) else FvColors.Muted,
                )
            }
            if (unreadMessages.isNotEmpty()) {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.markAllRead()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FvColors.AccentStrong, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Alle gelesen", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        HorizontalDivider(color = FvColors.Line)

        if (combined.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = FvColors.Add, modifier = Modifier.size(38.dp))
                    val (headline, detail) = when {
                        filter == FocusFilter.CRITICAL -> "Keine offenen Alarme" to "Alle Fehlerquoten-Alarme sind entwarnt oder ignoriert."
                        openAlerts.isNotEmpty() -> "Alles gelesen" to
                            "${openAlerts.size} Alarm${if (openAlerts.size == 1) " ist" else "e sind"} noch offen – siehe „Offene Alarme“."
                        else -> "Alles erledigt – Kopf frei" to "Keine offenen Alarme oder ungelesenen Meldungen."
                    }
                    Text(headline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = FvColors.Text)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = FvColors.Muted, textAlign = TextAlign.Center)
                }
            }
        } else {
            LazyColumn(
                reverseLayout = true,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(combined, key = { it.dto.seq }) { item ->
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
                            channelInstanceUrl = urlByInst[msg.instance.id],
                            showInstance = true,
                            nowMs = nowMs,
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

        // Untere Filterleiste direkt über der Bottom-Navigation
        HorizontalDivider(color = FvColors.Line2)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(FvColors.Panel)
                .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(FocusFilter.entries) { item ->
                    val label = when (item) {
                        FocusFilter.UNREAD -> "Ungelesen (${unreadMessages.size})"
                        FocusFilter.CRITICAL -> "Offene Alarme (${openAlerts.size})"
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
            IconButton(onClick = { vm.refresh() }) {
                Icon(Icons.Default.Refresh, contentDescription = "Synchronisieren", tint = FvColors.Muted)
            }
        }
    }

    selectedDetail?.let { item ->
        val liveItem = combined.firstOrNull { it.dto.seq == item.dto.seq } ?: item
        MessageDetailBottomSheet(
            item = liveItem,
            channelInstanceUrl = urlByInst[liveItem.dto.instance.id],
            analyzingSeqs = analyzingSeqs,
            allowRollback = allowRollback,
            serverUrl = vm.prefs.serverUrl,
            onDismiss = { selectedDetail = null },
            onToggleUnread = {
                vm.setMessageUnread(liveItem.dto.seq, liveItem.dto.instance.id, !liveItem.unread)
                if (liveItem.unread) selectedDetail = null
            },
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
            onShowInChannel = {
                val dto = liveItem.dto
                selectedDetail = null
                onOpenMessageInChannel(dto.instance.id, dto.instance.name, dto.seq)
            },
        )
    }

    ignoreTarget?.let { target ->
        MessageIgnoreSheet(vm = vm, msg = target, onDismiss = { ignoreTarget = null })
    }
}

/**
 * Einhand-Suche (Tab 3):
 * - Sauberer Empty-State bei leerer Suche (keine ungefilterten 100 Treffer).
 * - Praxisnahe Schnell-Filter ohne defektes Einzelbuchstaben-Tag.
 * - Tap auf Treffer öffnet direkt das Detail-Sheet inkl. Direktsprung zur exakten Nachricht im Kanal.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    vm: AppViewModel,
    onOpenMessageInChannel: (Int, String, Long) -> Unit,
) {
    val nowMs = rememberRelativeTimeTick()
    val channels by vm.channels.collectAsState()
    val allowRollback by vm.allowRollback.collectAsState()
    val analyzingSeqs by vm.analyzingSeqs.collectAsState()
    val pendingIgnores by vm.pendingAlertDismissals.collectAsState()
    val urlByInst = remember(channels) { channels.associate { it.instanceId to it.instanceUrl } }

    var query by remember { mutableStateOf("") }
    val trimmed = query.trim()
    val results by remember(trimmed) {
        vm.searchMessages(trimmed)
    }.collectAsState(initial = emptyList())

    var selectedDetail by remember { mutableStateOf<UiChatMessage?>(null) }
    var ignoreTarget by remember { mutableStateOf<MessageDto?>(null) }

    val quickTags = listOf("Fehler", "Timeout", "401", "429", "500", "Sync")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FvColors.Bg)
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(FvColors.Sidebar)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("Suche", fontWeight = FontWeight.SemiBold, color = FvColors.Text)
                Text(
                    if (trimmed.isEmpty()) "Workflows, Nodes und Fehlercodes durchsuchen" else "${results.size} Treffer für „$trimmed“",
                    style = MaterialTheme.typography.labelSmall,
                    color = FvColors.Muted,
                )
            }
        }
        HorizontalDivider(color = FvColors.Line)

        if (results.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = FvColors.AccentHi, modifier = Modifier.size(34.dp))
                    Text(
                        if (trimmed.isEmpty()) "Gezielt nach Ereignissen suchen" else "Keine Treffer für „$trimmed“",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = FvColors.Text,
                    )
                    Text(
                        if (trimmed.isEmpty()) {
                            "Tippe unten einen Fehlercode, Workflow- oder Node-Namen ein oder wähle einen Schnell-Filter."
                        } else {
                            "Prüfe die Schreibweise oder probiere einen der Schnell-Filter unten."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = FvColors.Muted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            LazyColumn(
                reverseLayout = true,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(results, key = { it.seq }) { msg ->
                    val uiItem = remember(msg) { UiChatMessage(msg.toDto(), msg.unread, msg.decodedDiagnosis()) }
                    Column(
                        modifier = Modifier
                            .animateItem()
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(FvColors.Panel)
                            .border(1.dp, if (msg.unread) FvColors.Accent.copy(alpha = 0.45f) else FvColors.Line, RoundedCornerShape(12.dp))
                            .combinedClickable(
                                onClick = { selectedDetail = uiItem },
                                onLongClick = { vm.setMessageUnread(msg.seq, msg.instanceId, !msg.unread) },
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (msg.unread) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(FvColors.Accent))
                            }
                            Text(msg.instanceName, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = FvColors.AccentHi)
                            Text("·", color = FvColors.Dim)
                            Text(MessageCategoryHelper.badgeLabel(msg.kind), style = MaterialTheme.typography.labelSmall, color = FvColors.Muted)
                            Spacer(Modifier.weight(1f))
                            Text(formatRelativeTime(msg.updatedAt, nowMs), style = MaterialTheme.typography.labelSmall, color = FvColors.Dim)
                        }
                        Text(msg.title, fontWeight = FontWeight.SemiBold, color = FvColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(msg.body, style = MaterialTheme.typography.bodySmall, color = FvColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            val wfMeta = buildString {
                                msg.workflowName?.let { append(it) }
                                msg.versionNumber?.let { append(" · v$it") }
                            }
                            Text(
                                wfMeta,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = FvColors.Dim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Details & Kanal", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = FvColors.AccentHi)
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = FvColors.AccentHi, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }

        // Untere Daumen-Suchleiste
        HorizontalDivider(color = FvColors.Line2)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(FvColors.Panel)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(quickTags) { tag ->
                    AssistChip(
                        onClick = { query = tag },
                        label = { Text(tag, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Workflow, Node oder Fehlermeldung…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = FvColors.AccentHi) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Löschen", tint = FvColors.Muted)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    selectedDetail?.let { item ->
        val liveEntity = results.firstOrNull { it.seq == item.dto.seq }
        val liveItem = liveEntity?.let { UiChatMessage(it.toDto(), it.unread, it.decodedDiagnosis()) } ?: item
        MessageDetailBottomSheet(
            item = liveItem,
            channelInstanceUrl = urlByInst[liveItem.dto.instance.id],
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
            onShowInChannel = {
                val dto = liveItem.dto
                selectedDetail = null
                onOpenMessageInChannel(dto.instance.id, dto.instance.name, dto.seq)
            },
        )
    }

    ignoreTarget?.let { target ->
        MessageIgnoreSheet(vm = vm, msg = target, onDismiss = { ignoreTarget = null })
    }
}
