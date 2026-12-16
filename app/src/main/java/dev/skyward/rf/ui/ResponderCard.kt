package dev.skyward.rf.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.skyward.rf.Container
import dev.skyward.rf.core.Allegiance
import dev.skyward.rf.core.BlueForce
import dev.skyward.rf.core.Settings
import dev.skyward.rf.fr.FoxHunt
import dev.skyward.rf.fr.MissionCrypto
import dev.skyward.rf.fr.MissionPreset
import dev.skyward.rf.fr.MissionQr
import dev.skyward.rf.fr.MissionQrPayload
import dev.skyward.rf.fr.TeamFreshness
import dev.skyward.rf.fr.TeamSignal
import dev.skyward.rf.ui.theme.Sky
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

private val TEAM_COLORS = listOf(
    "#22D3EE" to Sky.cyan,
    "#F87171" to Sky.danger,
    "#34D399" to Sky.mesh,
    "#FBBF24" to Color(0xFFFBBF24),
    "#A78BFA" to Sky.logged,
    "#F8FAFC" to Sky.aircraft,
)

private fun teamColor(hex: String): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(Sky.cyan)

/**
 * The responder card: the master switch, the presets, the help button, the status and asks,
 * the roll call and the track export are always on show. The team setup (tag, key, broker and
 * toggles) and the fox target inputs fold away behind their own headers, so the card reads in
 * one screen while the shift is moving. The team's positions are not here: they are the
 * first responder listing in the corner of the map, where every phone can see them.
 */
@Composable
fun ResponderCard(c: Container, settings: Settings) {
    val alerts by c.teamAlerts.collectAsState()
    val command by c.commandLink.state.collectAsState()
    val sky by c.airspace.state.collectAsState()
    val drive by c.wardrive.state.collectAsState()
    val fix by c.location.fix.collectAsState()
    val foxes by c.foxTargets.collectAsState()
    val colour = teamColor(settings.responderColor)

    // The times in the roll call and the fox list move while the card is open.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(settings.commandSyncEnabled) {
        if (!settings.commandSyncEnabled) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            now = System.currentTimeMillis()
        }
    }

    var showQr by remember { mutableStateOf(false) }
    var scanTrackPath by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var confirmPurge by remember { mutableStateOf(false) }
    var openFox by remember { mutableStateOf(false) }
    var openLinks by remember { mutableStateOf(false) }
    var tag by remember(settings.responderTeam) { mutableStateOf(settings.responderTeam) }
    var broker by remember(settings.commandBroker) { mutableStateOf(settings.commandBroker) }
    var topic by remember(settings.commandTopic) { mutableStateOf(settings.commandTopic) }
    var user by remember(settings.commandUser) { mutableStateOf(settings.commandUser) }
    var pass by remember(settings.commandPass) { mutableStateOf(settings.commandPass) }
    var foxLabel by remember(settings.foxLabel) { mutableStateOf(settings.foxLabel) }
    var foxLat by remember(settings.foxLat) { mutableStateOf(settings.foxLat.toString()) }
    var foxLon by remember(settings.foxLon) { mutableStateOf(settings.foxLon.toString()) }
    var foxNotice by remember { mutableStateOf("") }

    val key = MissionCrypto.decodeKey(settings.missionKey)
    val blue = BlueForce.count(sky.watch, Allegiance.BLUE_FORCE)
    val targets = BlueForce.count(sky.watch, Allegiance.TARGET)

    SectionCard(
        title = "First responder",
        trailing = if (settings.responderEnabled) "ARMED" else "off",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Security,
                    contentDescription = "Responder mode",
                    tint = colour,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (settings.responderTeam.isBlank()) "RESPONDER MODE" else settings.responderTeam,
                        color = colour,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "team tools, encrypted links and the mission presets",
                        color = Sky.textDim,
                        fontSize = 10.sp,
                    )
                }
                Switch(
                    checked = settings.responderEnabled,
                    onCheckedChange = { on ->
                        c.settingsStore.update { it.copy(responderEnabled = on) }
                    },
                )
            }

            Spacer(Modifier.size(2.dp))
            Text("MISSION PRESETS", color = Sky.textDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PresetButton(
                    MissionPreset.INCIDENT.label,
                    Icons.Filled.Place,
                    Sky.danger,
                    selected = settings.commandSyncEnabled && settings.foxActive,
                ) { c.applyPreset(MissionPreset.INCIDENT) }
                PresetButton(
                    MissionPreset.SAR_RECON.label,
                    Icons.Filled.PlayArrow,
                    Sky.mesh,
                    selected = drive.active,
                ) { c.applyPreset(MissionPreset.SAR_RECON) }
                PresetButton(
                    MissionPreset.SILENT.label,
                    Icons.Filled.VisibilityOff,
                    Sky.textDim,
                    selected = settings.offlineMode,
                ) { c.applyPreset(MissionPreset.SILENT) }
            }
            Text(
                "INCIDENT: fox hunt and team sync. SAR RECON: full 5-colour wardrive. " +
                    "SILENT: low-RF and offline.",
                color = Sky.textDim,
                fontSize = 9.sp,
            )

            // A hold of three seconds, the same guard a radio's emergency button has, so a
            // pocket does not call for help.
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Sky.danger.copy(alpha = 0.20f))
                    .border(1.dp, Sky.danger, RoundedCornerShape(10.dp))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                val released = withTimeoutOrNull(3_000L) { tryAwaitRelease() }
                                if (released == null) {
                                    notice = sent(c.setStatus(TeamSignal.HELP), "HELP")
                                    tryAwaitRelease()
                                }
                            },
                        )
                    }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "HOLD 3s · HELP",
                    color = Sky.danger,
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Text(
                "Help repeats with every position until you set another status.",
                color = Sky.textDim,
                fontSize = 9.sp,
            )

            Text("STATUS", color = Sky.textDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallAction("EN ROUTE", Sky.cyan) {
                    notice = sent(c.setStatus(TeamSignal.EN_ROUTE), "EN ROUTE")
                }
                SmallAction("ON SCENE", Sky.mesh) {
                    notice = sent(c.setStatus(TeamSignal.ON_SCENE), "ON SCENE")
                }
                SmallAction("CLEAR", Sky.textDim) {
                    notice = sent(c.setStatus(TeamSignal.CLEAR), "CLEAR")
                }
            }
            Text("ASK FOR", color = Sky.textDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallAction("NEED WATER", Sky.satellite) {
                    notice = sent(c.setStatus(TeamSignal.WATER), "WATER")
                }
                SmallAction("NEED MEDICAL", Sky.danger) {
                    notice = sent(c.setStatus(TeamSignal.MEDICAL), "MEDICAL")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallAction("HOLD POSITION", Sky.warn) {
                    notice = sent(c.setStatus(TeamSignal.HOLD), "HOLD")
                }
                SmallAction("ALL CLEAR", Sky.mesh) {
                    notice = sent(c.setStatus(TeamSignal.ALL_CLEAR), "ALL CLEAR")
                }
            }
            if (notice.isNotBlank()) {
                Text(
                    notice,
                    color = if (notice.startsWith("NOT")) Sky.danger else Sky.mesh,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }

            // The desk's roll call is a question with one answer, so it gets one button.
            val asked = alerts.filter { it.status == TeamSignal.ROLL_CALL }.maxByOrNull { it.at }
            if (asked != null && !TeamFreshness.isStale(asked.at, now)) {
                Text(
                    "COMMAND ASKS FOR ROLL CALL",
                    color = Sky.warn,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                )
                SmallAction("CREW SAFE", Sky.mesh) {
                    notice = sent(c.setStatus(TeamSignal.SAFE), "CREW SAFE")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallAction("SAVE TRACK", Sky.logged) {
                    scanTrackPath = c.exportTeamTrack() ?: "No team units to save yet."
                }
                SmallAction("SEND NOW", Sky.cyan) {
                    c.publishPosition()
                    c.publishFox()
                }
            }
            if (scanTrackPath.isNotBlank()) {
                Text(
                    scanTrackPath,
                    color = Sky.textDim,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
            // The ticker above redraws this line once a second, so a count that grew while
            // the car was in a tunnel shows as soon as the fix is held.
            val held = c.heldReports()
            Text(
                "${command.note} · ${command.sent} sent, ${command.received} received" +
                    if (held > 0) " · $held held" else "",
                color = if (command.connected) Sky.mesh else Sky.textDim,
                fontSize = 9.sp,
            )

            DisclosureRow(
                label = "FOX TARGET",
                trailing = if (foxes.isEmpty()) "" else "${foxes.size}",
                open = openFox,
            ) { openFox = !openFox }
            if (openFox) {
                OutlinedTextField(
                    value = foxLabel,
                    onValueChange = { foxLabel = it.take(24) },
                    label = { Text("Label", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = foxLat,
                        onValueChange = { foxLat = it },
                        label = { Text("Lat", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = foxLon,
                        onValueChange = { foxLon = it },
                        label = { Text("Lon", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Broadcast the target to the team",
                        color = Sky.text,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.foxActive,
                        onCheckedChange = { on -> c.settingsStore.update { it.copy(foxActive = on) } },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallAction("SET TARGET", Sky.warn) {
                        val lat = foxLat.trim().toDoubleOrNull()
                        val lon = foxLon.trim().toDoubleOrNull()
                        if (lat == null || lon == null) {
                            foxNotice = "NOT SENT — ENTER LAT AND LON"
                        } else if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0 ||
                            (lat == 0.0 && lon == 0.0)
                        ) {
                            foxNotice = "NOT SENT — CHECK THE COORDINATES"
                        } else {
                            c.settingsStore.update {
                                it.copy(
                                    foxActive = true,
                                    foxLabel = foxLabel.trim(),
                                    foxLat = lat,
                                    foxLon = lon,
                                )
                            }
                            foxNotice = if (c.publishFox()) "FOX SENT" else "NOT SENT — NO BROKER"
                        }
                    }
                }
                if (foxNotice.isNotBlank()) {
                    Text(
                        foxNotice,
                        color = if (foxNotice.startsWith("NOT SENT")) Sky.danger else Sky.mesh,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            // The range list stays visible while a fox is out, whether or not the inputs are
            // open: a searcher needs the distance, not the form.
            if (foxes.isNotEmpty()) {
                for (f in foxes.sortedByDescending { it.at }.take(4)) {
                    val aim = fix?.let { FoxHunt.rangeAndBearing(it.lat, it.lon, f) }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            "FOX " + f.name.ifBlank { "target" },
                            color = Sky.text,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            aim ?: "range unknown",
                            color = aim?.let { Sky.warn } ?: Sky.textDim,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                        Text(
                            TeamFreshness.ageLabel(f.at, now),
                            color = Sky.textDim,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }

            DisclosureRow(
                label = "TEAM & LINKS",
                trailing = settings.responderTeam.ifBlank { "no tag" },
                open = openLinks,
            ) { openLinks = !openLinks }
            if (openLinks) {
                OutlinedTextField(
                    value = tag,
                    onValueChange = { tag = MissionQrPayload.sanitizeTeam(it) },
                    label = { Text("Team tag", fontSize = 11.sp) },
                    placeholder = { Text("MEDIC 1", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((hex, swatch) in TEAM_COLORS) {
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(swatch)
                                .border(
                                    width = if (settings.responderColor == hex) 2.dp else 1.dp,
                                    color = if (settings.responderColor == hex) Sky.text else Sky.outline,
                                    shape = RoundedCornerShape(7.dp),
                                )
                                .clickable { c.settingsStore.update { it.copy(responderColor = hex) } },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallAction("SAVE TAG", colour) {
                        c.settingsStore.update {
                            it.copy(responderTeam = tag, responderEnabled = true)
                        }
                    }
                    SmallAction("CLEAR TAG", Sky.textDim) {
                        tag = ""
                        c.settingsStore.update { it.copy(responderTeam = "") }
                    }
                }

                ToggleRow(
                    Icons.Filled.PlayArrow,
                    Sky.mesh,
                    "Keep running",
                    "GPS, logging and peer sync with the screen off",
                    settings.keepRunning,
                ) { on -> c.settingsStore.update { it.copy(keepRunning = on) } }
                ToggleRow(
                    Icons.Filled.Lock,
                    Sky.cyan,
                    "Encrypt links",
                    "AES-256-GCM for BLE peer packets and the command router",
                    settings.encryptLinks,
                ) { on -> c.settingsStore.update { it.copy(encryptLinks = on) } }
                ToggleRow(
                    Icons.Filled.Wifi,
                    Sky.satellite,
                    "Command router",
                    "Team positions, watch hits and fox targets on the LAN broker",
                    settings.commandSyncEnabled,
                ) { on -> c.settingsStore.update { it.copy(commandSyncEnabled = on) } }
                ToggleRow(
                    Icons.Filled.Visibility,
                    Sky.warn,
                    "Public WiGLE upload",
                    "Off by default: a mission record stays on the team's equipment",
                    settings.wigleUploadAllowed,
                ) { on -> c.settingsStore.update { it.copy(wigleUploadAllowed = on) } }

                Text("MISSION KEY", color = Sky.textDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                Text(
                    if (key != null) "KEY ${MissionCrypto.fingerprint(key)}" else "no key loaded",
                    color = if (key != null) Sky.cyan else Sky.warn,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallAction("GENERATE", Sky.cyan) {
                        val fresh = MissionCrypto.newKey()
                        c.settingsStore.update {
                            it.copy(missionKey = MissionCrypto.encodeKey(fresh), encryptLinks = true)
                        }
                    }
                    SmallAction("SHOW QR", Sky.mesh) {
                        if (key != null) showQr = true
                    }
                    SmallAction("SCAN QR", Sky.logged) { scanning = true }
                    if (key != null) {
                        SmallAction("CLEAR", Sky.textDim) {
                            c.settingsStore.update { it.copy(missionKey = "") }
                        }
                    }
                }
                Text(
                    "Scan the QR on the command laptop or lead phone. The key loads in one frame.",
                    color = Sky.textDim,
                    fontSize = 9.sp,
                )

                Text("COMMAND ROUTER", color = Sky.textDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                OutlinedTextField(
                    value = broker,
                    onValueChange = { broker = it },
                    label = { Text("Broker", fontSize = 11.sp) },
                    placeholder = { Text("ssl://192.168.1.10:8883", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = topic,
                    onValueChange = { topic = it },
                    label = { Text("Topic prefix", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = user,
                        onValueChange = { user = it },
                        label = { Text("Broker user", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Broker password", fontSize = 11.sp) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallAction("APPLY", Sky.satellite) {
                        c.settingsStore.update {
                            it.copy(
                                commandBroker = broker.trim(),
                                commandTopic = topic.trim(),
                                commandUser = user.trim(),
                                commandPass = pass,
                            )
                        }
                    }
                }
                Text(
                    "A broker login keeps other phones out. ssl:// encrypts the link and needs a " +
                        "certificate this phone already trusts.",
                    color = Sky.textDim,
                    fontSize = 9.sp,
                )

                Text(
                    "BLUE FORCE $blue · TARGETS $targets",
                    color = colour,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    "Agency kit is blue force; plate readers and trackers are targets.",
                    color = Sky.textDim,
                    fontSize = 9.sp,
                )

                SmallAction("PURGE MISSION DATA", Sky.danger) { confirmPurge = true }
                Text(
                    "Wipes drives, signals, team intel and the mission key. Wired copies are not touched.",
                    color = Sky.textDim,
                    fontSize = 9.sp,
                )
            }
        }
    }

    if (showQr && key != null) {
        Dialog(onDismissRequest = { showQr = false }) {
            Column(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Sky.surface)
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("MISSION KEY", color = Sky.cyan, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                Text(
                    "${settings.responderTeam.ifBlank { "UNASSIGNED" }} · ${MissionCrypto.fingerprint(key)}",
                    color = Sky.text,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.size(10.dp))
                MissionQrView(
                    text = MissionQrPayload.encode(key, settings.responderTeam),
                    modifier = Modifier.size(300.dp),
                )
                Spacer(Modifier.size(10.dp))
                TextButton(onClick = { showQr = false }) { Text("CLOSE") }
            }
        }
    }

    if (scanning) {
        Dialog(onDismissRequest = { scanning = false }) {
            Box(Modifier.fillMaxWidth().size(480.dp)) {
                QrScanScreen(
                    onResult = { text ->
                        scanning = false
                        MissionQrPayload.parse(text)?.let { payload ->
                            c.settingsStore.update {
                                it.copy(
                                    missionKey = MissionCrypto.encodeKey(payload.key),
                                    responderTeam = payload.team.ifBlank { it.responderTeam },
                                    encryptLinks = true,
                                    responderEnabled = true,
                                )
                            }
                        }
                    },
                    onClose = { scanning = false },
                )
            }
        }
    }

    if (confirmPurge) {
        AlertDialog(
            onDismissRequest = { confirmPurge = false },
            title = { Text("Purge mission data?") },
            text = {
                Text(
                    "This removes every stored drive, signal, logged entity, shared team report " +
                        "and the mission key. It cannot be undone.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmPurge = false
                    c.purgeMissionData()
                }) { Text("PURGE") }
            },
            dismissButton = {
                TextButton(onClick = { confirmPurge = false }) { Text("CANCEL") }
            },
        )
    }
}

/** The words a send leaves on the card. */
private fun sent(ok: Boolean, what: String): String =
    if (ok) "$what SENT" else "NOT SENT — NO BROKER"

/** A folded part of the card: one tap opens or closes it. */
@Composable
private fun DisclosureRow(label: String, trailing: String, open: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(Sky.surfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Sky.textDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        if (trailing.isNotBlank()) {
            Spacer(Modifier.width(6.dp))
            Text(trailing, color = Sky.cyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.weight(1f))
        Text(if (open) "▼" else "▲", color = Sky.textDim, fontSize = 10.sp)
    }
}

@Composable
private fun PresetButton(
    label: String,
    icon: ImageVector,
    tint: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) tint.copy(alpha = 0.18f) else Sky.surfaceHigh)
            .border(1.dp, if (selected) tint else Sky.outline, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = if (selected) tint else Sky.text, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun ToggleRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    detail: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = title, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Sky.text, fontSize = 12.sp)
            Text(detail, color = Sky.textDim, fontSize = 9.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
