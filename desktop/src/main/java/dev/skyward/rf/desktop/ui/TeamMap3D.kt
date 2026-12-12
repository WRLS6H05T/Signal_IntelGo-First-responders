package dev.skyward.rf.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.skyward.rf.core.LatLon
import dev.skyward.rf.fr.CommandMessage
import dev.skyward.rf.fr.TeamFreshness
import dev.skyward.rf.fr.TeamSignal
import dev.skyward.rf.wardrive.WardrivePoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * The desk's 3D team map.
 *
 * A local tangent plane around the observer, tilted and turned in perspective: the grid
 * recedes, each unit is a pin standing on its own fix, and the far side of the picture is
 * smaller than the near side. It is built for the question a command centre actually asks -
 * where is every unit, how far away, and what is between them - not for street detail. The
 * globe and the street tiles are one switch away.
 *
 * Drag turns the view; the buttons turn it in steps and change the range. Every pin is drawn
 * far to near so a near unit covers a far one, and the label says the unit and its distance.
 */
@Composable
fun TeamMap3D(
    modifier: Modifier,
    observer: LatLon?,
    team: List<CommandMessage>,
    watches: List<CommandMessage>,
    foxes: List<CommandMessage>,
    drive: List<WardrivePoint>,
    fallbackColor: Color,
) {
    var yaw by remember { mutableStateOf(0.0) }
    var rangeKm by remember { mutableStateOf(6.0) }
    val measurer = rememberTextMeasurer()

    val origin = observer
        ?: team.firstOrNull { it.lat != null && it.lon != null }
            ?.let { LatLon(it.lat!!, it.lon!!) }

    Box(modifier.background(Color(0xFF070B10))) {
        if (origin == null) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("NO OBSERVER YET", color = Desk.text, fontFamily = Desk.mono, fontSize = 14.sp)
                Text(
                    "Set the observer in Setup, or wait for a team position.",
                    color = Desk.dim,
                    fontSize = 11.sp,
                )
            }
            return@Box
        }

        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures { _, drag ->
                        yaw += drag.x * 0.008
                    }
                },
        ) {
            val lng0 = origin.lon
            val lat0 = origin.lat
            val metresPerLon = 111_320.0 * cos(lat0 * PI / 180.0)
            val metresPerLat = 110_540.0

            fun eastOf(lon: Double) = (lon - lng0) * metresPerLon
            fun northOf(lat: Double) = (lat - lat0) * metresPerLat

            val rangeM = rangeKm * 1000.0
            val scale = min(size.width, size.height) / (rangeM * 1.9)
            val camD = rangeM * 1.35
            val cosY = cos(yaw)
            val sinY = sin(yaw)
            val cx = size.width / 2f
            val cy = size.height * 0.56f

            fun project(east: Double, north: Double, up: Double = 0.0): Proj? {
                val xr = east * cosY - north * sinY
                val zr = east * sinY + north * cosY
                val denom = camD + zr
                if (denom < camD * 0.22) return null
                val p = (camD / denom).toFloat()
                return Proj(
                    x = cx + (xr * scale * p).toFloat(),
                    y = cy + (zr * 0.56 * scale * p).toFloat() - (up * scale * p).toFloat(),
                    depth = zr.toFloat(),
                )
            }

            // Ground grid at one-kilometre steps, fading with distance.
            val step = 1_000.0
            var d = -rangeM
            while (d <= rangeM + 1) {
                for (line in 0..1) {
                    val a = if (line == 0) project(d, -rangeM) else project(-rangeM, d)
                    val b = if (line == 0) project(d, rangeM) else project(rangeM, d)
                    if (a != null && b != null) {
                        val fade = (1.0 - (a.depth + b.depth) / (rangeM * 2.2)).coerceIn(0.05, 0.30)
                        drawLine(
                            Desk.line.copy(alpha = fade.toFloat()),
                            Offset(a.x, a.y),
                            Offset(b.x, b.y),
                            strokeWidth = 1f,
                        )
                    }
                }
                d += step
            }

            // Range rings, the scale a responder reads without tapping anything.
            for (ring in listOf(1_000.0, 2_000.0, 5_000.0, 10_000.0)) {
                if (ring > rangeM * 1.05) continue
                val path = Path()
                var started = false
                for (i in 0..96) {
                    val a = i / 96.0 * 2 * PI
                    val p = project(cos(a) * ring, sin(a) * ring) ?: continue
                    if (!started) {
                        path.moveTo(p.x, p.y)
                        started = true
                    } else {
                        path.lineTo(p.x, p.y)
                    }
                }
                if (started) {
                    drawPath(path, Desk.cyan.copy(alpha = 0.10f), style = Stroke(1f))
                }
            }

            // Accuracy rings: a soft disc at the radius the phone reported, so a dot that is
            // wrong looks wrong. No accuracy means a dashed ring at a default radius and a
            // label that says so.
            fun unitColor(unit: CommandMessage): Color =
                if (unit.color.isBlank()) fallbackColor else hexColor(unit.color)

            for (unit in team) {
                val lat = unit.lat ?: continue
                val lon = unit.lon ?: continue
                val east = eastOf(lon)
                val north = northOf(lat)
                val acc = unit.accuracyM
                val known = acc != null && acc.isFinite()
                // A real radius, kept drawable: a wrong accuracy must not fill the screen.
                val radius = (acc ?: 150.0).coerceIn(5.0, 5_000.0)
                val color = unitColor(unit)
                val path = Path()
                var started = false
                for (i in 0..48) {
                    val a = i / 48.0 * 2 * PI
                    val p = project(east + cos(a) * radius, north + sin(a) * radius) ?: continue
                    if (!started) {
                        path.moveTo(p.x, p.y)
                        started = true
                    } else {
                        path.lineTo(p.x, p.y)
                    }
                }
                if (!started) continue
                drawPath(path, color.copy(alpha = if (known) 0.10f else 0.04f))
                drawPath(
                    path,
                    color.copy(alpha = if (known) 0.55f else 0.35f),
                    style = Stroke(
                        width = 1.2f,
                        pathEffect = if (known) null else PathEffect.dashPathEffect(floatArrayOf(7f, 7f)),
                    ),
                )
            }

            // The drive the desk is showing, coloured by the signal at each fix.
            if (drive.size > 1) {
                for (i in 1 until drive.size) {
                    val p0 = drive[i - 1]
                    val p1 = drive[i]
                    val a = project(eastOf(p0.lon), northOf(p0.lat), 30.0) ?: continue
                    val b = project(eastOf(p1.lon), northOf(p1.lat), 30.0) ?: continue
                    drawLine(scoreColor(p1.score), Offset(a.x, a.y), Offset(b.x, b.y), strokeWidth = 2f)
                }
            }

            data class Pin(
                val x: Float,
                val y: Float,
                val baseY: Float,
                val depth: Float,
                val color: Color,
                val label: String,
                val size: Float,
            )

            val pins = ArrayList<Pin>()
            fun pin(lat: Double?, lon: Double?, upM: Double, color: Color, label: String, size: Float) {
                if (lat == null || lon == null) return
                val base = project(eastOf(lon), northOf(lat), 0.0) ?: return
                val top = project(eastOf(lon), northOf(lat), upM) ?: return
                pins.add(Pin(top.x, top.y, base.y, base.depth, color, label, size))
            }

            team.forEach { unit ->
                val dist = unit.lat?.let { lat -> unit.lon?.let { lon -> hypot(eastOf(lon), northOf(lat)) } }
                val accuracy = TeamFreshness.accuracyLabel(unit.accuracyM)
                val status = TeamSignal.label(unit.status)
                val label = "${unit.unit.ifBlank { "unknown device" }}" +
                    (dist?.let { " ${"%.1f".format(it / 1000)}km" } ?: "") +
                    " · $accuracy" +
                    (if (status.isBlank()) "" else " · $status")
                // Help is the one pin a desk must find without reading the list.
                pin(
                    unit.lat,
                    unit.lon,
                    650.0,
                    if (unit.status == TeamSignal.HELP) Desk.bad else unitColor(unit),
                    label,
                    5f,
                )
            }
            watches.takeLast(60).forEach { hit ->
                pin(
                    hit.lat,
                    hit.lon,
                    420.0,
                    watchColor(hit.label),
                    "${hit.label} ${hit.rssi}dBm".trim(),
                    3.5f,
                )
            }
            foxes.takeLast(8).forEach { fox ->
                pin(fox.lat, fox.lon, 1_100.0, Color(0xFFFBBF24), "FOX ${fox.name}".trim(), 6f)
            }
            pin(origin.lat, origin.lon, 260.0, Color.White, "OBSERVER", 6f)

            // Far to near: a near pin covers the one behind it.
            pins.sortByDescending { it.depth }
            for (p in pins) {
                drawLine(
                    p.color.copy(alpha = 0.65f),
                    Offset(p.x, p.y),
                    Offset(p.x, p.baseY),
                    strokeWidth = 1.6f,
                )
                drawCircle(p.color.copy(alpha = 0.22f), radius = p.size * 2.4f, center = Offset(p.x, p.y))
                drawCircle(p.color, radius = p.size, center = Offset(p.x, p.y))
                drawText(
                    measurer,
                    p.label,
                    topLeft = Offset(p.x + p.size + 4f, p.y - 12f),
                    style = TextStyle(color = p.color, fontSize = 10.sp, fontFamily = Desk.mono),
                )
            }

            // Compass: north is where north projects after the turn.
            val north = project(0.0, rangeM * 0.75, 0.0)
            if (north != null) {
                drawLine(
                    Desk.text.copy(alpha = 0.55f),
                    Offset(cx, cy),
                    Offset(north.x, north.y),
                    strokeWidth = 1.4f,
                )
                drawText(
                    measurer,
                    "N",
                    topLeft = Offset(north.x - 4f, north.y - 16f),
                    style = TextStyle(color = Desk.text, fontSize = 12.sp, fontFamily = Desk.mono),
                )
            }

            val title = "3D TEAM · %.0f km · turn %.0f°".format(rangeKm, Math.toDegrees(yaw))
            drawText(
                measurer,
                title,
                topLeft = Offset(14f, 12f),
                style = TextStyle(color = Desk.cyan, fontSize = 11.sp, fontFamily = Desk.mono),
            )
        }

        Row(
            Modifier.align(Alignment.TopEnd).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MapKey("⟲") { yaw -= Math.toRadians(15.0) }
            MapKey("⟳") { yaw += Math.toRadians(15.0) }
            Spacer(Modifier.width(4.dp))
            MapKey("+") { rangeKm = (rangeKm / 1.5).coerceIn(1.0, 40.0) }
            MapKey("−") { rangeKm = (rangeKm * 1.5).coerceIn(1.0, 40.0) }
            MapKey("RESET") {
                yaw = 0.0
                rangeKm = 6.0
            }
        }

        Text(
            "drag to turn · pins are units, watches and the fox target",
            color = Desk.dim,
            fontSize = 10.sp,
            fontFamily = Desk.mono,
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
        )
    }
}

private data class Proj(val x: Float, val y: Float, val depth: Float)

@Composable
private fun MapKey(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .background(Desk.bg.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
            .border(1.dp, Desk.line, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
    ) {
        Text(label, color = Desk.text, fontSize = 11.sp, fontFamily = Desk.mono)
    }
}

private fun scoreColor(score: Int): Color = when {
    score >= 80 -> Color(0xFF1A9850)
    score >= 60 -> Color(0xFFA6D96A)
    score >= 40 -> Color(0xFFFDAE61)
    score >= 20 -> Color(0xFFF46D43)
    else -> Color(0xFFD73027)
}

private fun watchColor(label: String): Color = when (label.uppercase()) {
    "FLOCK" -> Color(0xFFFB7185)
    "TRACKER" -> Color(0xFFA78BFA)
    "AXON" -> Color(0xFF60A5FA)
    "TASER" -> Color(0xFFFBBF24)
    else -> Color(0xFF2DD4BF)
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

