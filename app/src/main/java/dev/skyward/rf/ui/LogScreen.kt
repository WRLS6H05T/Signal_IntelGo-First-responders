package dev.skyward.rf.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.skyward.rf.Container
import dev.skyward.rf.ui.theme.Sky

/**
 * The Log screen, cut back while the wardrive side is reworked.
 *
 * The logged-entity registry, the saved drives, the cable folders and the WiGLE card are off
 * the screen for now. The recorder, the drive store and their tests stay in the app, so the
 * rework has everything it needs to bring them back.
 */
@Composable
fun LogScreen(c: Container, modifier: Modifier = Modifier) {
    val placed by c.signalLog.count.collectAsState()
    val context = LocalContext.current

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
            SectionCard(title = "Logged signals", trailing = "$placed placed") {
                Text(
                    "Every Wi-Fi network and BLE device heard with a GPS fix, with the bin colour it earned. Peer and board observations are stored at the fix of the device that heard them.",
                    color = Sky.textDim,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallAction("GEOJSON") {
                        shareExport(
                            context,
                            "signal_intelgo_signals_${System.currentTimeMillis()}.geojson",
                            "application/geo+json",
                            c.signalLog.exportGeoJson(),
                        )
                    }
                    SmallAction("CSV") {
                        shareExport(
                            context,
                            "signal_intelgo_signals_${System.currentTimeMillis()}.csv",
                            "text/csv",
                            c.signalLog.exportCsv(),
                        )
                    }
                    SmallAction("CLEAR", color = Sky.danger) { c.signalLog.clear() }
                }
            }
        }

        item { Spacer(Modifier.height(18.dp)) }
    }
}

@Composable
fun SmallAction(label: String, color: Color = Sky.textDim, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Sky.surfaceHigh)
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
    ) {
        Text(label, style = SkywardThemeLabel(), color = color, fontSize = 10.sp)
    }
}
