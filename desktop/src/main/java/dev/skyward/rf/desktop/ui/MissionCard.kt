package dev.skyward.rf.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.skyward.rf.core.Settings
import dev.skyward.rf.desktop.DeskSettings
import dev.skyward.rf.desktop.fr.DeskMission
import dev.skyward.rf.fr.MissionCrypto
import dev.skyward.rf.fr.MissionQr
import dev.skyward.rf.fr.MissionQrPayload
import dev.skyward.rf.fr.TeamSignal

/**
 * The command laptop's mission card: the team tag, the key and its QR, and what the router is
 * hearing. Generating a key here is how the lead phone gets one without typing base64.
 */
@Composable
fun MissionCard(cfg: Settings, settings: DeskSettings) {
    val command by DeskMission.state.collectAsState()
    val positions by DeskMission.positions.collectAsState()
    val watches by DeskMission.watches.collectAsState()
    val foxes by DeskMission.foxes.collectAsState()

    var team by remember(cfg.responderTeam) { mutableStateOf(cfg.responderTeam) }
    var broker by remember(cfg.commandBroker) { mutableStateOf(cfg.commandBroker) }
    var topic by remember(cfg.commandTopic) { mutableStateOf(cfg.commandTopic) }
    var user by remember(cfg.commandUser) { mutableStateOf(cfg.commandUser) }
    var pass by remember(cfg.commandPass) { mutableStateOf(cfg.commandPass) }

    val key = MissionCrypto.decodeKey(cfg.missionKey)
    val colour = hexColor(cfg.responderColor)
    // Encoded once per key, not once per frame: a QR encode inside the draw scope ran on every
    // redraw of the card.
    val matrix = remember(cfg.missionKey, cfg.responderTeam) {
        key?.let { MissionQr.matrix(MissionQrPayload.encode(it, cfg.responderTeam), 512) }
    }

    Text(
        "MISSION",
        color = Desk.dim,
        fontSize = 10.sp,
        fontFamily = Desk.mono,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
    )
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(10.dp)
                .background(colour, RoundedCornerShape(3.dp)),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            cfg.responderTeam.ifBlank { "NO TEAM" },
            color = colour,
            fontSize = 13.sp,
            fontFamily = Desk.mono,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.weight(1f))
        Text("COMMAND ROUTER", color = Desk.dim, fontSize = 10.sp, fontFamily = Desk.mono)
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = cfg.commandSyncEnabled,
            onCheckedChange = { on -> settings.update { it.copy(commandSyncEnabled = on) } },
        )
    }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = team,
            onValueChange = { team = MissionQrPayload.sanitizeTeam(it) },
            singleLine = true,
            label = { Text("TEAM TAG", fontSize = 10.sp) },
            textStyle = TextStyle(fontFamily = Desk.mono, fontSize = 12.sp, color = Desk.text),
            modifier = Modifier.width(170.dp),
        )
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = {
                settings.update {
                    it.copy(responderTeam = team, responderEnabled = true)
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Desk.accent, contentColor = Desk.bg),
            shape = RoundedCornerShape(6.dp),
        ) { Text("SAVE", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = {
                settings.update {
                    it.copy(
                        missionKey = MissionCrypto.encodeKey(MissionCrypto.newKey()),
                        encryptLinks = true,
                        responderEnabled = true,
                    )
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Desk.line, contentColor = Desk.text),
            shape = RoundedCornerShape(6.dp),
        ) { Text("NEW KEY", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(8.dp))
        // One ask, one button: every phone shows the crew-safe prompt while this is fresh.
        Button(
            onClick = { DeskMission.requestRollCall() },
            colors = ButtonDefaults.buttonColors(containerColor = Desk.line, contentColor = Desk.text),
            shape = RoundedCornerShape(6.dp),
        ) { Text("ROLL CALL", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
    }
    Spacer(Modifier.height(8.dp))
    Row {
        OutlinedTextField(
            value = broker,
            onValueChange = { broker = it },
            singleLine = true,
            label = { Text("BROKER  tcp:// or ssl://", fontSize = 10.sp) },
            textStyle = TextStyle(fontFamily = Desk.mono, fontSize = 12.sp, color = Desk.text),
            modifier = Modifier.width(260.dp),
        )
        Spacer(Modifier.width(8.dp))
        OutlinedTextField(
            value = topic,
            onValueChange = { topic = it },
            singleLine = true,
            label = { Text("TOPIC PREFIX", fontSize = 10.sp) },
            textStyle = TextStyle(fontFamily = Desk.mono, fontSize = 12.sp, color = Desk.text),
            modifier = Modifier.width(200.dp),
        )
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = {
                settings.update {
                    it.copy(
                        commandBroker = broker.trim(),
                        commandTopic = topic.trim(),
                        commandUser = user.trim(),
                        commandPass = pass,
                    )
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Desk.accent, contentColor = Desk.bg),
            shape = RoundedCornerShape(6.dp),
        ) { Text("APPLY", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
    }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = user,
            onValueChange = { user = it },
            singleLine = true,
            label = { Text("BROKER USER", fontSize = 10.sp) },
            textStyle = TextStyle(fontFamily = Desk.mono, fontSize = 12.sp, color = Desk.text),
            modifier = Modifier.width(170.dp),
        )
        Spacer(Modifier.width(8.dp))
        OutlinedTextField(
            value = pass,
            onValueChange = { pass = it },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            label = { Text("BROKER PASSWORD", fontSize = 10.sp) },
            textStyle = TextStyle(fontFamily = Desk.mono, fontSize = 12.sp, color = Desk.text),
            modifier = Modifier.width(170.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "A login keeps other phones out. ssl:// needs a trusted certificate.",
            color = Desk.dim,
            fontSize = 10.sp,
        )
    }
    Spacer(Modifier.height(8.dp))
    Text(
        "${command.note} · ${command.sent} sent, ${command.received} received",
        color = if (command.connected) Desk.accent else Desk.dim,
        fontSize = 11.sp,
        fontFamily = Desk.mono,
    )

    if (key != null) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(
                Modifier
                    .size(150.dp)
                    .background(Color.White)
                    .padding(6.dp),
            ) {
                val m = matrix ?: return@Canvas
                val n = m.size
                val cell = size.minDimension / n
                for (y in 0 until n) {
                    for (x in 0 until n) {
                        if (m[y][x]) {
                            drawRect(
                                color = Color.Black,
                                topLeft = Offset(x * cell, y * cell),
                                size = Size(cell + 0.5f, cell + 0.5f),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    "KEY ${MissionCrypto.fingerprint(key)}",
                    color = Desk.cyan,
                    fontSize = 12.sp,
                    fontFamily = Desk.mono,
                )
                Text(
                    "Scan this on each field phone. The key and team load in one frame.",
                    color = Desk.dim,
                    fontSize = 10.sp,
                )
                Text(
                    "AES-256-GCM: a phone without the key reads nothing.",
                    color = Desk.dim,
                    fontSize = 10.sp,
                )
            }
        }
    } else {
        Spacer(Modifier.height(8.dp))
        Text(
            "No mission key. NEW KEY makes one here; SCAN QR on the phone loads it.",
            color = Desk.warn,
            fontSize = 11.sp,
        )
    }

    if (positions.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        Text("TEAM ON THE MAP", color = Desk.dim, fontSize = 10.sp, fontFamily = Desk.mono)
        for (p in positions.takeLast(8)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    p.unit.ifBlank { "unknown device" },
                    color = Desk.text,
                    fontSize = 11.sp,
                    fontFamily = Desk.mono,
                )
                Text(
                    p.lat?.let { "%.5f".format(it) } ?: "-",
                    color = Desk.dim,
                    fontSize = 11.sp,
                    fontFamily = Desk.mono,
                )
                Text(
                    p.lon?.let { "%.5f".format(it) } ?: "-",
                    color = Desk.dim,
                    fontSize = 11.sp,
                    fontFamily = Desk.mono,
                )
                val status = TeamSignal.label(p.status)
                if (status.isNotBlank()) {
                    Text(
                        status,
                        color = if (p.status == TeamSignal.HELP) Desk.bad else Desk.warn,
                        fontSize = 11.sp,
                        fontFamily = Desk.mono,
                    )
                }
            }
        }
    }
    if (watches.isNotEmpty() || foxes.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(
            "TEAM HITS · ${watches.size} watch · ${foxes.size} fox",
            color = Desk.warn,
            fontSize = 10.sp,
            fontFamily = Desk.mono,
        )
        watches.takeLast(4).forEach { w ->
            Text(
                "${w.label} ${w.unit} ${w.rssi} dBm",
                color = Desk.text,
                fontSize = 10.sp,
                fontFamily = Desk.mono,
            )
        }
        foxes.takeLast(3).forEach { f ->
            Text(
                "FOX ${f.name} ${f.lat?.let { "%.4f".format(it) } ?: "-"} ${f.lon?.let { "%.4f".format(it) } ?: "-"}",
                color = Desk.warn,
                fontSize = 10.sp,
                fontFamily = Desk.mono,
            )
        }
    }
}

private fun hexColor(hex: String): Color {
    val clean = hex.removePrefix("#")
    if (clean.length != 6) return Color(0xFF22D3EE)
    return runCatching {
        Color(
            clean.substring(0, 2).toInt(16),
            clean.substring(2, 4).toInt(16),
            clean.substring(4, 6).toInt(16),
        )
    }.getOrDefault(Color(0xFF22D3EE))
}
