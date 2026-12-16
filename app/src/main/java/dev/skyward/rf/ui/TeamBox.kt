package dev.skyward.rf.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.skyward.rf.Container
import dev.skyward.rf.core.LatLon
import dev.skyward.rf.fr.FoxHunt
import dev.skyward.rf.fr.TeamFreshness
import dev.skyward.rf.fr.TeamSignal
import dev.skyward.rf.ui.theme.Sky
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * The map's first responder listing: every team unit that has reported a position through the
 * command router, with its status, its range and bearing from this phone and its age.
 *
 * This takes the corner the layer table used to hold. The responder edition is read for where
 * its people are, not for how many satellites are overhead. Each phone shares its fix through
 * the router every ten seconds and the router hands every fix to every phone, so the listing
 * shows the whole team. A unit with no place, or a phone with no fix of its own, still shows
 * coordinates rather than nothing, so a member is never hidden by a missing reading.
 */
@Composable
fun TeamBox(c: Container, observer: LatLon?, modifier: Modifier = Modifier) {
    val settings by c.settingsStore.state.collectAsState()
    val positions by c.teamPositions.collectAsState()
    var open by remember { mutableStateOf(true) }
    // The ages and stale marks move while the box is open: a unit that stopped reporting must
    // not keep looking fresh until something else redraws the map.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(settings.commandSyncEnabled) {
        if (!settings.commandSyncEnabled) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            now = System.currentTimeMillis()
        }
    }

    Column(
        modifier
            .width(232.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Sky.surface.copy(alpha = 0.93f))
            .border(1.dp, Sky.outline, RoundedCornerShape(12.dp))
            .padding(10.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { open = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("TEAM", style = SkywardThemeLabel(), color = Sky.textDim)
            Spacer(Modifier.width(6.dp))
            Text(
                positions.size.toString(),
                color = Sky.cyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            if (settings.commandSyncEnabled) {
                Spacer(Modifier.width(6.dp))
                Text("SHARING", color = Sky.mesh, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            if (settings.offlineMode) {
                Spacer(Modifier.width(6.dp))
                Text("OFFLINE", color = Sky.warn, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.weight(1f))
            Text(if (open) "▼" else "▲", color = Sky.textDim, fontSize = 10.sp)
        }
        if (!open) return@Column
        Spacer(Modifier.height(8.dp))
        Text(
            if (observer != null) {
                String.format(Locale.US, "YOU  %.5f, %.5f", observer.lat, observer.lon)
            } else {
                "YOU  no GPS fix"
            },
            color = if (observer != null) Sky.text else Sky.warn,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.height(4.dp))
        if (!settings.commandSyncEnabled) {
            Text(
                "Team sharing is off. Turn on Command router in Setup.",
                color = Sky.textDim,
                fontSize = 10.sp,
            )
        } else if (positions.isEmpty()) {
            Text("No team units heard yet.", color = Sky.textDim, fontSize = 10.sp)
        } else {
            for (p in positions.sortedByDescending { it.at }.take(12)) {
                val stale = TeamFreshness.isStale(p.at, now)
                val status = TeamSignal.label(p.status)
                val place = p.lat?.let { lat -> p.lon?.let { lon -> String.format(Locale.US, "%.4f, %.4f", lat, lon) } }
                val aim = observer?.let { FoxHunt.rangeAndBearing(it.lat, it.lon, p) } ?: place
                Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            p.unit.ifBlank { "unknown device" } +
                                if (status.isBlank()) "" else " · $status",
                            color = Sky.text,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            TeamFreshness.ageLabel(p.at, now),
                            color = if (stale) Sky.danger else Sky.textDim,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                        if (stale) {
                            Text(
                                "STALE",
                                color = Sky.danger,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                    Text(
                        aim ?: "no place sent",
                        color = if (aim != null && !stale) Sky.warn else Sky.textDim,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
