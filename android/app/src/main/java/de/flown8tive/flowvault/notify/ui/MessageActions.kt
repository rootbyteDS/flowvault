package de.flown8tive.flowvault.notify.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.NotificationsPaused
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.flown8tive.flowvault.notify.model.MessageDto
import de.flown8tive.flowvault.notify.ui.theme.FvColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Gewichtung einer Karten-Aktion: genau eine Hauptaktion pro Karte, der Rest sekundär. */
internal enum class ActionEmphasis { Primary, Secondary }

/** Leichtgewichtiger Taktgeber (Standard 30 s), damit relative Zeitangaben live aktuell bleiben. */
@Composable
internal fun rememberRelativeTimeTick(intervalMs: Long = 30_000L): Long {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(intervalMs) {
        while (true) {
            delay(intervalMs)
            nowMs = System.currentTimeMillis()
        }
    }
    return nowMs
}

/** Tages-Trenner-Text („Heute“, „Gestern“ oder Datum) für den Nachrichtenverlauf. */
internal fun formatDayHeader(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val calNow = Calendar.getInstance().apply { timeInMillis = nowMs }
    val calMsg = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val sameYear = calNow.get(Calendar.YEAR) == calMsg.get(Calendar.YEAR)
    val dayDiff = calNow.get(Calendar.DAY_OF_YEAR) - calMsg.get(Calendar.DAY_OF_YEAR)
    return when {
        sameYear && dayDiff == 0 -> "Heute"
        sameYear && dayDiff == 1 -> "Gestern"
        else -> SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY).format(Date(timestampMs))
    }
}

/** Daumenfreundlicher Karten-Button (40 dp hoch) statt reinem Text-Link. */
@Composable
internal fun CardActionButton(
    label: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emphasis: ActionEmphasis = ActionEmphasis.Secondary,
    color: Color = FvColors.AccentHi,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val padding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
    val content: @Composable () -> Unit = {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 1.8.dp,
                color = if (emphasis == ActionEmphasis.Primary) Color.White else color,
            )
            Spacer(Modifier.width(6.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    when (emphasis) {
        ActionEmphasis.Primary -> Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = 40.dp),
            contentPadding = padding,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = FvColors.AccentStrong,
                contentColor = Color.White,
                disabledContainerColor = FvColors.Panel3,
                disabledContentColor = FvColors.Dim,
            ),
        ) { content() }
        ActionEmphasis.Secondary -> OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = 40.dp),
            contentPadding = padding,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, if (enabled) color.copy(alpha = 0.45f) else FvColors.Line2),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = color.copy(alpha = 0.08f),
                contentColor = color,
                disabledContentColor = FvColors.Dim,
            ),
        ) { content() }
    }
}

/**
 * Kompakter runder Gelesen-Schalter oben rechts in jeder Karte.
 * Spart horizontalen Platz in der Kopfzeile und bleibt dennoch gut treffbar.
 */
@Composable
internal fun ReadToggleButton(unread: Boolean, onToggle: () -> Unit) {
    val label = if (unread) "Als gelesen markieren" else "Als ungelesen markieren"
    Surface(
        onClick = onToggle,
        shape = CircleShape,
        color = if (unread) FvColors.Accent.copy(alpha = 0.20f) else Color.Transparent,
        contentColor = if (unread) FvColors.AccentHi else FvColors.Dim,
        border = BorderStroke(1.dp, if (unread) FvColors.Accent.copy(alpha = 0.65f) else FvColors.Line2),
        modifier = Modifier
            .size(34.dp)
            .semantics { contentDescription = label },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                if (unread) Icons.Default.Done else Icons.Default.MarkEmailUnread,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

internal fun MessageDto.isAlertKind(): Boolean =
    (kind == "alert_opened" || kind == "alert_escalated") && alertId != null

/** Offener Fehlerquoten-Alarm, der sich (noch) ignorieren lässt. */
internal fun MessageDto.isIgnorableAlert(): Boolean = isAlertKind() && resolvedBySeq == null

/**
 * Auswahl „Ignorieren / Stummschalten“: jede Option sagt in einem Satz, was danach passiert.
 * Scrollbar für große Systemschriften.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IgnoreOptionsSheet(
    msg: MessageDto,
    canIgnoreAlert: Boolean,
    onDismiss: () -> Unit,
    onIgnoreAlert: () -> Unit,
    onMuteWorkflow: (Long) -> Unit,
) {
    val workflowName = msg.workflow?.name
    val versionLabel = msg.version?.let { "v${it.number}" }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = FvColors.Panel) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                if (canIgnoreAlert) "Alarm ignorieren" else "Workflow stummschalten",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = FvColors.Text,
            )
            Text(
                listOfNotNull(workflowName, versionLabel, msg.instance.name).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = FvColors.Muted,
            )

            if (canIgnoreAlert) {
                IgnoreOption(
                    icon = Icons.Default.VisibilityOff,
                    title = if (versionLabel != null) "Alarm für $versionLabel ignorieren" else "Alarm für diese Version ignorieren",
                    description = "Die Warnung zur gestiegenen Fehlerquote verschwindet. Macht eine neue Version wieder " +
                        "Probleme, meldet sich FlowVault erneut. Einzelne Fehlermeldungen kommen weiterhin.",
                    highlighted = true,
                    onClick = { onDismiss(); onIgnoreAlert() },
                )
            }

            if (msg.workflow != null) {
                if (canIgnoreAlert) {
                    Text(
                        "Oder vorübergehend keine Pushes zu diesem Workflow:",
                        style = MaterialTheme.typography.labelMedium,
                        color = FvColors.Muted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                MUTE_OPTIONS.forEach { durationMs ->
                    IgnoreOption(
                        icon = Icons.Default.NotificationsPaused,
                        title = formatMuteDuration(durationMs).replaceFirstChar { it.uppercase() } + " stummschalten",
                        description = "Keine Benachrichtigungen, Meldungen landen weiter im Verlauf.",
                        highlighted = false,
                        onClick = { onDismiss(); onMuteWorkflow(durationMs) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private val MUTE_OPTIONS = listOf(3_600_000L, 8 * 3_600_000L, 24 * 3_600_000L)

@Composable
private fun IgnoreOption(
    icon: ImageVector,
    title: String,
    description: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (highlighted) FvColors.Accent.copy(alpha = 0.12f) else FvColors.Panel2,
        border = BorderStroke(1.dp, if (highlighted) FvColors.Accent.copy(alpha = 0.5f) else FvColors.Line2),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = if (highlighted) FvColors.AccentHi else FvColors.Muted, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = FvColors.Text)
                Text(description, style = MaterialTheme.typography.bodySmall, color = FvColors.Muted)
            }
        }
    }
}
