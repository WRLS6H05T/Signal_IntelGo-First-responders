package dev.skyward.rf.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.skyward.rf.Container
import dev.skyward.rf.core.Geo
import dev.skyward.rf.core.RfKind
import dev.skyward.rf.core.RfObservation
import dev.skyward.rf.core.SignalScale
import dev.skyward.rf.fr.FoxHunt
import dev.skyward.rf.fr.TeamFreshness
import dev.skyward.rf.ui.theme.Sky
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The Fox Hunt tab: the third entry on the slide-out menu, beside Map and Setup.
 *
 * A hunt on foot is a walk toward a stronger signal. The tab turns the phone's Wi-Fi and
 * Bluetooth radios into a direction aid: pick a device from the live list, and the tracker
 * shows its level, whether the level is rising as you walk, and a short strip of the last
 * readings. The old fox target (a place the team sends to every phone, with range and
 * bearing) lives here too, so both ways of working a search are in one place.
 */
@Composable
fun FoxHuntScreen(
    c: Container,
    modifier: Modifier = Modifier,
    onFixPermissions: () -> Unit = {},
) {
    val settings by c.settingsStore.state.collectAsState()
    val rf by c.airspace.rfSnapshot.collectAsState()
    val wifiOn by c.rf.wifiEnabled.collectAsState()
    val bleOn by c.rf.bleEnabled.collectAsState()
    val observer by c.observer.collectAsState()
    val foxes by c.foxTargets.collectAsState()

    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500L)
            now = System.currentTimeMillis()
        }
    }

    // Opening Fox Hunt is a request to hunt: if the Bluetooth permission is already granted,
    // start the BLE scan straight away so a BLE device shows up without a second tap.
    LaunchedEffect(Unit) {
        if (c.rf.hasBlePermission() && !c.rf.bleEnabled.value) {
            c.rf.setBleEnabled(true)
        }
    }

    var band by remember { mutableStateOf("ALL") }
    var query by remember { mutableStateOf("") }
    var selectedId by remember { mutableStateOf("") }
    var selectedKind by remember { mutableStateOf(RfKind.BLE) }
    var selectedName by remember { mutableStateOf("") }
    var live by remember { mutableStateOf<RfObservation?>(null) }
    var history by remember { mutableStateOf<List<Pair<Long, Int>>>(emptyList()) }

    // The tracker follows one device on its own clock, faster than the map's refresh tick,
    // so a walk past the target shows the level move instead of waiting for the next map draw.
    LaunchedEffect(selectedId) {
        history = emptyList()
        live = null
        if (selectedId.isBlank()) return@LaunchedEffect
        while (true) {
            val obs = withContext(Dispatchers.Default) {
                val snap = c.rf.snapshot(limit = 200)
                (snap.wifi + snap.ble).firstOrNull { it.id == selectedId }
            }
            live = obs
            if (obs != null) {
                val entry = obs.seenAt to obs.rssi
                if (history.lastOrNull()?.first != entry.first) {
                    history = (history + entry).takeLast(40)
                }
            }
            delay(400L)
        }
    }

    var foxLabel by remember(settings.foxLabel) { mutableStateOf(settings.foxLabel) }
    var foxLat by remember(settings.foxLat) { mutableStateOf(settings.foxLat.toString()) }
    var foxLon by remember(settings.foxLon) { mutableStateOf(settings.foxLon.toString()) }
    var foxNotice by remember { mutableStateOf("") }

    val devices = remember(rf, band, query) {
        (rf.ble + rf.wifi)
            .filter { o ->
                (band == "ALL" || (band == "BLE" && o.kind == RfKind.BLE) ||
                    (band == "WIFI" && o.kind == RfKind.WIFI)) &&
                    (query.isBlank() || o.name.contains(query, true) || o.id.contains(query, true))
            }
            .sortedByDescending { it.rssi }
    }

    LazyColumn(
        modifier
            .fillMaxSize()
            .background(Sky.bg)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        // Room for the folded tab button in the corner, which floats over the list.
        contentPadding = PaddingValues(bottom = 64.dp),
    ) {
        item { Spacer(Modifier.height(6.dp)) }

        item {
            SectionCard(
                title = "Fox hunt",
                trailing = if (wifiOn || bleOn) "scanning" else "radios off",
            ) {
                Text(
                    "Listen to Bluetooth and Wi-Fi, pick a device, then walk slowly and watch " +
                        "the level rise. A stronger signal means you are closer to it.",
                    color = Sky.textDim,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToggleChip("WIFI", rf.wifi.size, Sky.cyan, wifiOn) {
                        c.rf.setWifiEnabled(!wifiOn)
                    }
                    ToggleChip("BLE", rf.ble.size, Sky.mesh, bleOn) {
                        c.rf.setBleEnabled(!bleOn)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallAction("START BLE + WIFI", Sky.cyan) {
                        if (!c.rf.hasWifiPermission() || !c.rf.hasBlePermission()) onFixPermissions()
                        if (!wifiOn) c.rf.setWifiEnabled(true)
                        if (!bleOn) c.rf.setBleEnabled(true)
                    }
                    if (wifiOn || bleOn) {
                        SmallAction("STOP", Sky.textDim) {
                            if (wifiOn) c.rf.setWifiEnabled(false)
                            if (bleOn) c.rf.setBleEnabled(false)
                        }
                    }
                }
                if (c.rf.lastWifiError != null) {
                    Spacer(Modifier.height(4.dp))
                    Text("Wi-Fi: ${c.rf.lastWifiError}", color = Sky.warn, fontSize = 10.sp)
                }
                if (c.rf.lastBleError != null) {
                    Spacer(Modifier.height(4.dp))
                    Text("BLE: ${c.rf.lastBleError}", color = Sky.warn, fontSize = 10.sp)
                }
            }
        }

        if (selectedId.isNotBlank()) {
            item {
                val rssi = live?.rssi ?: history.lastOrNull()?.second
                val at = live?.seenAt ?: history.lastOrNull()?.first
                val ageS = at?.let { ((now - it) / 1000L).coerceAtLeast(0L) }
                val levelColor = rssi?.let { Color(SignalScale.colorOfDbm(it)) } ?: Sky.textDim
                val score = rssi?.let { Geo.rssiToScore(it) } ?: 0
                val trend = trendOf(history, live != null)
                val trendColor = when {
                    trend.startsWith("CLOSER") -> Sky.mesh
                    trend.startsWith("FURTHER") -> Sky.danger
                    else -> Sky.warn
                }
                SectionCard(
                    title = "Tracking",
                    trailing = if (selectedKind == RfKind.BLE) "BLE" else "WIFI",
                ) {
                    Text(
                        selectedName.ifBlank { selectedId },
                        color = Sky.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        selectedId,
                        color = Sky.textDim,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (rssi != null) "$rssi dBm" else "not heard",
                            color = levelColor,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Sky.surfaceHigh),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(score / 100f)
                                        .height(10.dp)
                                        .background(levelColor),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                trend,
                                color = trendColor,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            live == null && ageS != null ->
                                "Not heard for ${ageS}s. Move back toward where the level was strongest."
                            live == null -> "Waiting for the first reading."
                            ageS != null && ageS > 8 ->
                                "Last heard ${ageS}s ago. Move slowly to keep it in range."
                            else -> "Walk slowly. Watch the level and the word below it."
                        },
                        color = if (live == null) Sky.warn else Sky.textDim,
                        fontSize = 10.sp,
                    )
                    if (history.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("LAST READINGS", style = SkywardThemeLabel(), color = Sky.textDim)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            Modifier.fillMaxWidth().height(40.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            for ((_, r) in history.takeLast(24)) {
                                val h = 6f + (Geo.rssiToScore(r) / 100f) * 32f
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(h.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(Color(SignalScale.colorOfDbm(r))),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    SmallAction("STOP TRACKING", Sky.textDim) {
                        selectedId = ""
                        selectedName = ""
                    }
                }
            }
        }

        item {
            SectionCard(
                title = "Devices",
                trailing = "${devices.size} in range",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallAction("ALL", if (band == "ALL") Sky.cyan else Sky.textDim) { band = "ALL" }
                    SmallAction("BLE", if (band == "BLE") Sky.mesh else Sky.textDim) { band = "BLE" }
                    SmallAction("WIFI", if (band == "WIFI") Sky.cyan else Sky.textDim) { band = "WIFI" }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(32) },
                    label = { Text("Search name or address", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                if (!wifiOn && !bleOn) {
                    Text(
                        "Radios are off. Tap START BLE + WIFI above to scan.",
                        color = Sky.warn,
                        fontSize = 11.sp,
                    )
                } else if (devices.isEmpty()) {
                    Text(
                        "No matching devices heard yet. Scanning continues.",
                        color = Sky.textDim,
                        fontSize = 11.sp,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (o in devices.take(40)) {
                            DeviceRow(
                                o = o,
                                selected = o.id == selectedId && o.kind == selectedKind,
                                onClick = {
                                    selectedId = o.id
                                    selectedKind = o.kind
                                    selectedName = o.name
                                    if (o.kind == RfKind.BLE && !c.rf.bleEnabled.value && c.rf.hasBlePermission()) {
                                        c.rf.setBleEnabled(true)
                                    }
                                },
                            )
                        }
                    }
                    if (devices.size > 40) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "+${devices.size - 40} more. Use the search box or a band button to narrow the list.",
                            color = Sky.textDim,
                            fontSize = 9.sp,
                        )
                    }
                }
            }
        }

        item {
            SectionCard(
                title = "Team fox target",
                trailing = if (foxes.isEmpty()) "" else "${foxes.size}",
            ) {
                Text(
                    "A place the team wants found. The target is sent to every phone on the " +
                        "command router, and each phone shows the range and direction to it.",
                    color = Sky.textDim,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(8.dp))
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
                if (foxNotice.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        foxNotice,
                        color = if (foxNotice.startsWith("NOT SENT")) Sky.danger else Sky.mesh,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                if (foxes.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("FOXES HEARD", style = SkywardThemeLabel(), color = Sky.textDim)
                    for (f in foxes.sortedByDescending { it.at }.take(6)) {
                        val aim = observer?.let { FoxHunt.rangeAndBearing(it.lat, it.lon, f) }
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                "FOX " + f.name.ifBlank { "target" },
                                color = Sky.text,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                aim ?: "range unknown",
                                color = aim?.let { Sky.warn } ?: Sky.textDim,
                                fontSize = 10.sp,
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
            }
        }

        item { Spacer(Modifier.height(18.dp)) }
    }
}

@Composable
private fun DeviceRow(o: RfObservation, selected: Boolean, onClick: () -> Unit) {
    val color = Color(SignalScale.colorOfDbm(o.rssi))
    val score = Geo.rssiToScore(o.rssi)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Sky.cyan.copy(alpha = 0.12f) else Sky.surfaceHigh)
            .border(
                1.dp,
                if (selected) Sky.cyan else Sky.outline.copy(alpha = 0.5f),
                RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (o.kind == RfKind.WIFI) "WIFI" else "BLE ",
            style = SkywardThemeLabel(),
            color = if (o.kind == RfKind.WIFI) Sky.cyan else Sky.mesh,
            fontSize = 9.sp,
            modifier = Modifier.width(34.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                rfLabel(o.kind, o.id, o.name),
                color = Sky.text,
                fontSize = 12.sp,
                maxLines = 1,
            )
            val detail = (if (o.kind == RfKind.BLE) o.name else o.id) +
                (if (o.channel > 0) " · ch ${o.channel}" else "")
            if (detail.isNotBlank()) {
                Text(
                    detail,
                    color = Sky.textDim,
                    fontSize = 9.sp,
                    maxLines = 1,
                )
            }
        }
        Box(
            Modifier
                .width(42.dp)
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Sky.surface),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(score / 100f)
                    .height(5.dp)
                    .background(color),
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            "${o.rssi}",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = color,
            modifier = Modifier.width(32.dp),
        )
    }
}

/** Compares the newest readings with the ones before them: rising means closer. */
private fun trendOf(history: List<Pair<Long, Int>>, live: Boolean): String {
    if (!live && history.isEmpty()) return "WAITING FOR A READING"
    if (history.size < 4) return "WAIT FOR MORE READINGS"
    val recent = history.takeLast(4).map { it.second }.average()
    val earlier = history.dropLast(4).takeLast(4).map { it.second }.average()
    return when {
        recent - earlier >= 2.0 -> "CLOSER — LEVEL IS RISING"
        earlier - recent >= 2.0 -> "FURTHER — LEVEL IS FALLING"
        else -> "STEADY — WALK SLOWLY"
    }
}
