package de.flown8tive.flowvault.notify.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.flown8tive.flowvault.notify.data.ConnectionState
import de.flown8tive.flowvault.notify.model.DeliveryMode
import de.flown8tive.flowvault.notify.push.UnifiedPushManager
import de.flown8tive.flowvault.notify.ui.theme.FvColors
import de.flown8tive.flowvault.notify.widget.FlowVaultWidgetUpdater
import java.util.Locale
import java.util.TimeZone

private enum class QuietTimeField { START, END }

internal fun parseHourMinute(value: String, defaultHour: Int, defaultMinute: Int): Pair<Int, Int> {
    val parts = value.trim().split(":")
    val h = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: defaultHour
    val m = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: defaultMinute
    return h to m
}

internal fun formatHourMinute(hour: Int, minute: Int): String =
    String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))

/**
 * Einstellungen (Tab 4):
 * - Echtzeit-Diagnose („Neu verbinden“, „Echtzeit-Test“) direkt in Karte 1 ohne permanenten Footer.
 * - Ruhezeiten über Material-3-TimePicker mit direktem Speichern.
 * - Sicherheitsabfrage vor „Gerät abmelden & lokale Daten löschen“.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: AppViewModel,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val prefs = vm.prefs
    val connState by vm.connectionState.collectAsState()
    val lastHeartbeat by vm.lastHeartbeatAt.collectAsState()
    val deliveryMode by vm.deliveryMode.collectAsState()
    val allowRollback by vm.allowRollback.collectAsState()
    val busy by vm.busy.collectAsState()
    val nowMs = rememberRelativeTimeTick()
    val distributors = remember { UnifiedPushManager.discoverDistributors(context) }

    var permStatus by remember { mutableStateOf(PermissionHelper.check(context)) }
    var hideLockscreen by remember { mutableStateOf(prefs.hideLockscreenDetails) }
    var quietHours by remember { mutableStateOf(prefs.quietHours) }
    var editingQuietField by remember { mutableStateOf<QuietTimeField?>(null) }
    var confirmUnpairOpen by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permStatus = PermissionHelper.check(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(modifier = Modifier.fillMaxSize().background(FvColors.Bg)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(FvColors.Sidebar)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("Einstellungen", fontWeight = FontWeight.SemiBold, color = FvColors.Text)
                Text(
                    "Verbindung, Ruhezeiten, Widgets & Gerät",
                    style = MaterialTheme.typography.labelSmall,
                    color = FvColors.Muted,
                )
            }
        }
        HorizontalDivider(color = FvColors.Line)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ─── 1. Echtzeit-Freigaben & Diagnose-Aktionen ───
            SettingsCard(
                title = "Echtzeit-Zuverlässigkeit & Freigaben",
                subtitle = "Damit dich Ausfälle auch bei gesperrtem Display und im Mobilfunk sofort erreichen.",
            ) {
                PermissionCheckRow(
                    ok = permStatus.notificationsGranted,
                    title = "1. System-Benachrichtigungen",
                    detail = if (permStatus.notificationsGranted) "Aktiv – kritische Alarme dürfen klingeln" else "Blockiert – bitte Benachrichtigungen zulassen",
                    actionLabel = "Öffnen",
                    onAction = { PermissionHelper.openNotificationSettings(context) },
                )
                HorizontalDivider(color = FvColors.Line)
                PermissionCheckRow(
                    ok = permStatus.batteryUnrestricted,
                    title = "2. Akku-Betrieb „Nicht eingeschränkt“",
                    detail = if (permStatus.batteryUnrestricted) {
                        "Optimal – Android darf die Live-Verbindung im Standby nicht kappen"
                    } else {
                        "Wichtigste Freigabe! Ohne sie kappt Android im Standby nach wenigen Minuten den Echtzeit-Stream."
                    },
                    actionLabel = if (permStatus.batteryUnrestricted) "Prüfen" else "Freigeben",
                    highlightAction = !permStatus.batteryUnrestricted,
                    onAction = { PermissionHelper.requestIgnoreBatteryOptimizations(context) },
                )
                HorizontalDivider(color = FvColors.Line)

                val heartbeatText = if (lastHeartbeat > 0L) formatRelativeTime(lastHeartbeat, nowMs) else "noch kein Signal"
                val liveOk = connState == ConnectionState.LIVE
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (liveOk) FvColors.Add else FvColors.Mod))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (liveOk) "3. Live-Verbindung steht" else "3. Live-Verbindung wird aufgebaut",
                            color = FvColors.Text,
                            fontWeight = FontWeight.Medium,
                        )
                        Text("Letzter Server-Heartbeat: $heartbeatText (Prüfung alle 20 s)", style = MaterialTheme.typography.bodySmall, color = FvColors.Muted)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { vm.reconnectRealtime() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Neu verbinden", maxLines = 1)
                    }
                    Button(
                        onClick = { vm.sendSelfTest() },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = FvColors.AccentStrong, contentColor = Color.White),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Echtzeit-Test", maxLines = 1)
                    }
                }
            }

            // ─── 2. Startbildschirm-Widgets (1-Tap Anheften) ───
            SettingsCard(
                title = "Android Startbildschirm-Widgets",
                subtitle = "System-Puls auf dem Homescreen sehen, synchronisieren und als gelesen markieren.",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Widgets, contentDescription = null, tint = FvColors.AccentHi, modifier = Modifier.size(20.dp))
                    Text(
                        "Wähle zwischen dem 4×2 Live-Monitor (mit Ereignis-Liste & Aktionen) oder der kompakten 2×1 System-Puls-Kachel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = FvColors.Muted,
                    )
                }
                if (FlowVaultWidgetUpdater.canRequestPin(context)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val ok = FlowVaultWidgetUpdater.requestPinMonitorWidget(context)
                                if (!ok) vm.showBanner("Bitte über langes Tippen auf dem Startbildschirm → Widgets hinzufügen.")
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = FvColors.AccentStrong, contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Text("4×2 Monitor", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = {
                                val ok = FlowVaultWidgetUpdater.requestPinPulseWidget(context)
                                if (!ok) vm.showBanner("Bitte über langes Tippen auf dem Startbildschirm → Widgets hinzufügen.")
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Text("2×1 Puls", style = MaterialTheme.typography.labelMedium, color = FvColors.AccentHi)
                        }
                    }
                } else {
                    Text(
                        "Tipp: Halte auf deinem Android-Startbildschirm eine freie Stelle gedrückt → „Widgets“ → „FlowVault Notify“.",
                        style = MaterialTheme.typography.labelSmall,
                        color = FvColors.AccentHi,
                    )
                }
            }

            // ─── 3. Zustellmodus ───
            SettingsCard(
                title = "Zustellmodus",
                subtitle = "Wie dein Handy im Hintergrund mit FlowVault verbunden bleibt.",
            ) {
                DeliveryOption(
                    selected = deliveryMode == DeliveryMode.REALTIME_SERVICE,
                    title = "Echtzeit-Hintergrunddienst (Standard)",
                    subtitle = "Eigene Live-Verbindung mit WLAN/5G-Auto-Reconnect (< 1 Sek. Latenz)",
                    onClick = { vm.setDeliveryMode(DeliveryMode.REALTIME_SERVICE) },
                )
                DeliveryOption(
                    selected = deliveryMode == DeliveryMode.UNIFIED_PUSH,
                    enabled = distributors.isNotEmpty(),
                    title = if (distributors.isNotEmpty()) "UnifiedPush (ntfy / Sunup)" else "UnifiedPush (kein Distributor installiert)",
                    subtitle = if (distributors.isNotEmpty()) {
                        "Zero-Payload-Wakeup über ${distributors.joinToString { it.label }}"
                    } else {
                        "Kein UnifiedPush-Distributor (z. B. ntfy oder Sunup) auf diesem Gerät gefunden."
                    },
                    onClick = { vm.setDeliveryMode(DeliveryMode.UNIFIED_PUSH) },
                )
                DeliveryOption(
                    selected = deliveryMode == DeliveryMode.PERIODIC,
                    title = "Akku-Sparmodus (Alle ~15 Minuten)",
                    subtitle = "Keine Dauerverbindung im Hintergrund, prüft nur periodisch",
                    onClick = { vm.setDeliveryMode(DeliveryMode.PERIODIC) },
                )
            }

            // ─── 4. Ruhezeiten mit Material-3-TimePicker (sofortiges Speichern) ───
            SettingsCard(
                title = "Fokus & Ruhezeiten",
                subtitle = "Ungestörter Feierabend – Änderungen werden direkt gespeichert.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Ruhezeiten aktivieren", color = FvColors.Text)
                    Switch(
                        checked = quietHours.enabled,
                        onCheckedChange = { enabled ->
                            val updated = quietHours.copy(enabled = enabled, tz = TimeZone.getDefault().id)
                            quietHours = updated
                            vm.saveQuietHours(updated)
                        },
                    )
                }
                if (quietHours.enabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        TimePickerTile(
                            label = "VON",
                            value = quietHours.start,
                            modifier = Modifier.weight(1f),
                            onClick = { editingQuietField = QuietTimeField.START },
                        )
                        TimePickerTile(
                            label = "BIS",
                            value = quietHours.end,
                            modifier = Modifier.weight(1f),
                            onClick = { editingQuietField = QuietTimeField.END },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "Kritische Störungen trotzdem durchlassen",
                            style = MaterialTheme.typography.bodySmall,
                            color = FvColors.Muted,
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                        )
                        Switch(
                            checked = quietHours.allowCritical,
                            onCheckedChange = { allow ->
                                val updated = quietHours.copy(allowCritical = allow, tz = TimeZone.getDefault().id)
                                quietHours = updated
                                vm.saveQuietHours(updated)
                            },
                        )
                    }
                }
            }

            // ─── 5. Sicherheit & Gerät ───
            SettingsCard(
                title = "Sicherheit & Gerät",
                subtitle = "Kryptografischer Status dieses Geräts.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Details auf Sperrbildschirm verbergen", color = FvColors.Text)
                        Text("Zeigt gesperrt nur „Neue Meldung in FlowVault“ ohne Fehlermeldung", style = MaterialTheme.typography.bodySmall, color = FvColors.Muted)
                    }
                    Switch(
                        checked = hideLockscreen,
                        onCheckedChange = {
                            hideLockscreen = it
                            vm.setHideLockscreen(it)
                        },
                    )
                }
                HorizontalDivider(color = FvColors.Line)
                Text("Server: ${prefs.serverUrl ?: "-"}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = FvColors.Muted)
                Text("Gerät: ${prefs.deviceName} (ID #${prefs.deviceId} · FlowVault ${prefs.serverVersion.ifBlank { "?" }})", style = MaterialTheme.typography.bodySmall, color = FvColors.Muted)
                Text("Diagnose-Schutz: Ende-zu-Ende (ECDH P-256 + AES-256-GCM)", style = MaterialTheme.typography.bodySmall, color = FvColors.Add)
                Text(
                    "Signiertes Rollback: ${if (allowRollback) "Freigegeben (Hardware-Keystore + Biometrie)" else "Gesperrt (in FlowVault Web freischaltbar)"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (allowRollback) FvColors.Add else FvColors.Muted,
                )
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { confirmUnpairOpen = true },
                    border = BorderStroke(1.dp, FvColors.Del.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = FvColors.Del.copy(alpha = 0.10f),
                        contentColor = Color(0xFFFF8E92),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Gerät abmelden & lokale Daten löschen", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    // ─── Material-3 TimePicker-Dialog für Ruhezeiten ───
    editingQuietField?.let { field ->
        val (initH, initM) = when (field) {
            QuietTimeField.START -> parseHourMinute(quietHours.start, 22, 0)
            QuietTimeField.END -> parseHourMinute(quietHours.end, 7, 0)
        }
        val pickerState = rememberTimePickerState(
            initialHour = initH,
            initialMinute = initM,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { editingQuietField = null },
            containerColor = FvColors.Panel,
            title = {
                Text(
                    if (field == QuietTimeField.START) "Ruhezeit Beginn" else "Ruhezeit Ende",
                    color = FvColors.Text,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TimePicker(
                        state = pickerState,
                        colors = TimePickerDefaults.colors(
                            clockDialColor = FvColors.Panel3,
                            selectorColor = FvColors.Accent,
                            containerColor = FvColors.Panel,
                            timeSelectorSelectedContainerColor = FvColors.AccentStrong,
                            timeSelectorUnselectedContainerColor = FvColors.Panel3,
                            timeSelectorSelectedContentColor = Color.White,
                            timeSelectorUnselectedContentColor = FvColors.Text,
                        ),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val formatted = formatHourMinute(pickerState.hour, pickerState.minute)
                        val updated = when (field) {
                            QuietTimeField.START -> quietHours.copy(start = formatted, tz = TimeZone.getDefault().id)
                            QuietTimeField.END -> quietHours.copy(end = formatted, tz = TimeZone.getDefault().id)
                        }
                        quietHours = updated
                        editingQuietField = null
                        vm.saveQuietHours(updated)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FvColors.AccentStrong, contentColor = Color.White),
                ) {
                    Text("Übernehmen")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingQuietField = null }) {
                    Text("Abbrechen", color = FvColors.Muted)
                }
            },
        )
    }

    // ─── Sicherheitsabfrage vor destruktivem Abmelden ───
    if (confirmUnpairOpen) {
        AlertDialog(
            onDismissRequest = { confirmUnpairOpen = false },
            containerColor = FvColors.Panel,
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = FvColors.Del) },
            title = {
                Text("Gerät wirklich abmelden?", color = FvColors.Text, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "Alle lokal gespeicherten Meldungen und E2E-Diagnosen werden gelöscht und der Hintergrunddienst wird beendet. " +
                        "Für eine erneute Verbindung benötigst du einen neuen QR-Code aus FlowVault Web.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FvColors.Muted,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmUnpairOpen = false
                        vm.unpair()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FvColors.Del, contentColor = Color.White),
                ) {
                    Text("Abmelden", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnpairOpen = false }) {
                    Text("Abbrechen", color = FvColors.Muted)
                }
            },
        )
    }
}

@Composable
private fun TimePickerTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = FvColors.Panel3,
        border = BorderStroke(1.dp, FvColors.Line2),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = FvColors.Dim)
            Spacer(Modifier.height(2.dp))
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = FvColors.Text,
            )
        }
    }
}

@Composable
private fun PermissionCheckRow(
    ok: Boolean,
    title: String,
    detail: String,
    actionLabel: String,
    highlightAction: Boolean = false,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            if (ok) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = null,
            tint = if (ok) FvColors.Add else FvColors.Mod,
            modifier = Modifier.size(20.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(title, color = FvColors.Text, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = FvColors.Muted)
        }
        if (highlightAction) {
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(containerColor = FvColors.AccentStrong, contentColor = Color.White),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelSmall)
            }
        } else {
            OutlinedButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, subtitle: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(FvColors.Panel)
            .border(1.dp, FvColors.Line, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = FvColors.AccentHi)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = FvColors.Muted)
        }
        content()
    }
}

@Composable
private fun DeliveryOption(
    selected: Boolean,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.55f)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(title, color = FvColors.Text, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = FvColors.Muted)
        }
    }
}
