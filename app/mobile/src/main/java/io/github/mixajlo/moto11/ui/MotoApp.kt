package io.github.mixajlo.moto11.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mixajlo.moto11.R
import io.github.mixajlo.moto11.data.BikeState
import io.github.mixajlo.moto11.data.BikeStatus
import io.github.mixajlo.moto11.data.BikeView
import io.github.mixajlo.moto11.data.Source
import java.util.Locale

/** What the screens can ask for. MainActivity forwards these to the Bike hub. */
interface BikeActions {
    fun fog(on: Boolean)
    fun grips(on: Boolean)
    fun cancelCrash()
    fun useSource(source: Source)
    fun rename(name: String)
    fun forget()
    fun simEngine(running: Boolean)
    fun simLowCharge(low: Boolean)
}

/** Demo-only simulation switches (FakeBike), shown in Settings. */
data class SimState(val engineRunning: Boolean, val lowCharge: Boolean)

private enum class Tab(val label: String, val icon: ImageVector) {
    BIKE("Bike", Icons.Filled.Home),
    LOGBOOK("Logbook", Icons.Filled.Build),
    TRIPS("Trips", Icons.Filled.Place),
    SETTINGS("Settings", Icons.Filled.Settings),
}

/** Width from which the tablet layout (side rail, two panes) is used. */
private val WIDE = 600.dp

/**
 * The phone/tablet app. One layout per width: a bottom bar on phones, a side rail and two panes on
 * tablets (TABLET mode, ADR-0023). Android Auto has its own template screen (car/StatusScreen).
 */
@Composable
fun MotoApp(view: BikeView, sim: SimState, actions: BikeActions) {
    var tab by rememberSaveable { mutableStateOf(Tab.BIKE) }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val wide = maxWidth >= WIDE
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    NavigationRail(
                        containerColor = MotoColors.Surface,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    ) {
                        Spacer(Modifier.height(12.dp))
                        Tab.entries.forEach { t ->
                            NavigationRailItem(
                                selected = tab == t, onClick = { tab = t },
                                icon = { Icon(t.icon, contentDescription = null) },
                                label = { Text(t.label) },
                            )
                        }
                    }
                    Column(Modifier.fillMaxSize()) {
                        Header(view)
                        TabContent(tab, view, sim, actions, wide = true)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Header(view)
                    Box(Modifier.weight(1f)) { TabContent(tab, view, sim, actions, wide = false) }
                    NavigationBar(containerColor = MotoColors.Surface, windowInsets = WindowInsets(0, 0, 0, 0)) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t, onClick = { tab = t },
                                icon = { Icon(t.icon, contentDescription = null) },
                                label = { Text(t.label) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabContent(tab: Tab, view: BikeView, sim: SimState, actions: BikeActions, wide: Boolean) {
    when (tab) {
        Tab.BIKE -> BikeTab(view, actions)
        Tab.LOGBOOK -> ComingSoon(
            "Logbook",
            listOf(
                "Refuel scan: point the camera at the dash, then the pump (or the receipt).",
                "Fuel use per tank and on average, cost per km.",
                "Service items by km or time, with reminders.",
                "Automatic backup to Google Drive.",
            ),
        )
        Tab.TRIPS -> ComingSoon(
            "Trips",
            listOf(
                "Rides recorded from key-on to key-off.",
                "Start trip / End trip from the car screen.",
                "GPS track with elevation, speed and lean; GPX / CSV export for videos.",
            ),
        )
        Tab.SETTINGS -> SettingsTab(view, sim, actions, wide)
    }
}

// ---------------------------------------------------------------- header

@Composable
private fun Header(view: BikeView) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(view.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        LinkChip(view)
    }
}

/** Link state as a labelled chip: shape + text, colour only as a helper. */
@Composable
private fun LinkChip(view: BikeView) {
    val (label, color, filled) = when {
        view.source == Source.DEMO -> Triple("DEMO", MotoColors.Demo, false)
        view.live -> Triple("CONNECTED", MotoColors.On, true)
        else -> Triple(view.link.uppercase(Locale.ROOT), MotoColors.TextDim, false)
    }
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .then(if (filled) Modifier.background(color) else Modifier.border(BorderStroke(1.5.dp, color), shape))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, color = if (filled) Color.Black else color, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- bike tab

@Composable
private fun BikeTab(view: BikeView, actions: BikeActions) {
    val s = view.status
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPane = maxWidth >= 560.dp && maxWidth > maxHeight   // landscape: phone or tablet
        // Tiles are only what the rider can switch; information lives in the status card.
        val columns = 2
        val tiles: @Composable () -> Unit = {
            if (s == null) {
                Text("No data from the bike yet: ${view.link}.", color = MotoColors.TextDim,
                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(8.dp))
            } else {
                TileGrid(columns, tilesFor(s, actions), tileHeight = if (twoPane) 180.dp else 140.dp)
            }
        }
        if (twoPane) {
            Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (s?.crashPending == true) CrashBanner(actions)
                    if (s?.alert != null) AlertBanner(s.alert)
                    StatusCard(s, big = true)
                }
                Column(Modifier.weight(1.4f).fillMaxHeight().verticalScroll(rememberScrollState())) { tiles() }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (s?.crashPending == true) CrashBanner(actions)
                if (s?.alert != null) AlertBanner(s.alert)
                StatusCard(s, big = false)
                tiles()
            }
        }
    }
}

/** Information only (nothing to press): battery, engine, charging, alerts. Icon + text per line. */
@Composable
private fun StatusCard(s: BikeStatus?, big: Boolean) {
    Card(colors = CardDefaults.cardColors(containerColor = MotoColors.Surface), shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text("Battery", color = MotoColors.TextDim, style = MaterialTheme.typography.titleSmall)
            // The number scales with the card width and never wraps ("13.85" + " V" ~ 4 digits wide).
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val num = (maxWidth.value / 4.2f).coerceIn(44f, if (big) 96f else 72f)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        if (s == null) "--.--" else String.format(Locale.US, "%.2f", s.vbusVolts),
                        fontSize = num.sp, fontWeight = FontWeight.Light, color = MotoColors.Text,
                        maxLines = 1, softWrap = false,
                    )
                    Text(" V", fontSize = (num * 0.4f).sp, color = MotoColors.TextDim, maxLines = 1,
                        modifier = Modifier.padding(bottom = (num * 0.18f).dp))
                }
            }
            if (s != null) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = MotoColors.SurfaceHigh)
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatusLine(painterResource(R.drawable.ic_tile_engine), stateText(s), MotoColors.Text)
                    val charge = when {
                        s.chargeMarginal -> "Charging low"
                        s.state == BikeState.RUNNING -> "Charging OK"
                        else -> "Not charging (engine off)"
                    }
                    StatusLine(
                        rememberVector(if (s.chargeMarginal) Icons.Filled.Warning else Icons.Filled.CheckCircle),
                        charge, if (s.chargeMarginal) MotoColors.Alert else MotoColors.Text,
                    )
                    // An alert has its own banner above this card; here only the all-clear line.
                    if (s.alert == null) StatusLine(rememberVector(Icons.Filled.CheckCircle), "No alerts", MotoColors.TextDim)
                }
            }
        }
    }
}

@Composable
private fun rememberVector(v: ImageVector): Painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(v)

@Composable
private fun StatusLine(icon: Painter, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, color = color, style = MaterialTheme.typography.titleMedium)
    }
}

/** Shown only while there is an alert: warning icon + text on a vermillion band. */
@Composable
private fun AlertBanner(text: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MotoColors.Alert)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Warning, contentDescription = null, tint = Color.Black, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, color = Color.Black, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

private fun stateText(s: BikeStatus): String = when (s.state) {
    BikeState.RUNNING -> "Engine running"
    BikeState.POWERED -> "Key on, engine off"
    BikeState.ARMED -> "Key on, waiting for the engine"
    BikeState.OFF_DELAY -> "Key off, shutting down"
    BikeState.SLEEP -> "Asleep"
} + if (s.benchSim) " · bench simulation" else ""

@Composable
private fun CrashBanner(actions: BikeActions) {
    Card(colors = CardDefaults.cardColors(containerColor = MotoColors.Alert), shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = Color.Black, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(10.dp))
                Text("CRASH DETECTED", color = Color.Black, fontSize = 24.sp, fontWeight = FontWeight.Black)
            }
            Text("An alert goes out when the countdown ends. Cancel it if you're fine.", color = Color.Black,
                modifier = Modifier.padding(vertical = 8.dp))
            Button(onClick = actions::cancelCrash, modifier = Modifier.fillMaxWidth().height(64.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Black, contentColor = Color.White)) {
                Text("I'M OK: CANCEL", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---------------------------------------------------------------- tiles

/** How a tile looks: the style carries the meaning together with its text, never colour alone. */
private enum class TileStyle { FILLED, OUTLINED, DASHED }

private data class TileSpec(
    val title: String,
    val value: String,
    val hint: String?,
    val icon: @Composable () -> Painter,
    val style: TileStyle,
    val onClick: (() -> Unit)?,
)

private fun tilesFor(s: BikeStatus, a: BikeActions): List<TileSpec> {
    fun output(title: String, iconRes: Int, on: Boolean, wanted: Boolean, toggle: (Boolean) -> Unit) = TileSpec(
        title = title,
        value = when { on -> "On"; wanted -> "Waiting"; else -> "Off" },
        hint = when { on -> "Tap to turn off"; wanted -> "Held by the bike · tap to cancel"; else -> "Tap to turn on" },
        icon = { painterResource(iconRes) },
        style = when { on -> TileStyle.FILLED; wanted -> TileStyle.DASHED; else -> TileStyle.OUTLINED },
        onClick = { toggle(!wanted) },
    )
    return listOf(
        output("Fog lights", R.drawable.ic_tile_fog, s.fogOn, s.fogWanted, a::fog),
        output("Heated grips", R.drawable.ic_tile_grips, s.gripsOn, s.gripsWanted, a::grips),
    )
}

@Composable
private fun TileGrid(columns: Int, tiles: List<TileSpec>, tileHeight: Dp) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { Tile(it, Modifier.weight(1f).height(tileHeight)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Tile(t: TileSpec, modifier: Modifier) {
    val shape = RoundedCornerShape(20.dp)
    val radius: Dp = 20.dp
    val (bg, fg) = when (t.style) {
        TileStyle.FILLED -> MotoColors.On to Color.Black
        TileStyle.OUTLINED, TileStyle.DASHED -> MotoColors.Surface to MotoColors.Text
    }
    Column(
        modifier
            .clip(shape)
            .background(bg)
            .then(
                when (t.style) {
                    TileStyle.OUTLINED -> Modifier.border(BorderStroke(2.dp, MotoColors.Outline), shape)
                    TileStyle.DASHED -> Modifier.drawBehind {
                        val w = 3.dp.toPx()
                        drawRoundRect(
                            color = MotoColors.Waiting,
                            topLeft = Offset(w / 2, w / 2),
                            size = Size(size.width - w, size.height - w),
                            cornerRadius = CornerRadius(radius.toPx()),
                            style = Stroke(width = w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f))),
                        )
                    }
                    else -> Modifier
                },
            )
            .then(if (t.onClick != null) Modifier.clickable(onClick = t.onClick) else Modifier)
            .semantics { contentDescription = "${t.title}: ${t.value}" }
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(t.icon(), contentDescription = null, tint = if (t.style == TileStyle.DASHED) MotoColors.Waiting else fg,
                modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(10.dp))
            Text(t.title, color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        Column {
            Text(t.value, color = if (t.style == TileStyle.DASHED) MotoColors.Waiting else fg, fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (t.hint != null) {
                Text(t.hint, color = if (bg == MotoColors.Surface) MotoColors.TextDim else fg.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ---------------------------------------------------------------- settings

@Composable
private fun SettingsTab(view: BikeView, sim: SimState, actions: BikeActions, wide: Boolean) {
    var renaming by remember { mutableStateOf(false) }
    val demo = view.source == Source.DEMO
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
            .then(if (wide) Modifier.width(640.dp) else Modifier),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Section("Data source") {
            Text(if (demo) "Demo data: no ESP needed, numbers are made up." else "The real bike over Bluetooth: ${view.link}.",
                color = MotoColors.TextDim)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Choice("Real bike", selected = !demo, modifier = Modifier.weight(1f)) { actions.useSource(Source.BIKE) }
                Choice("Demo", selected = demo, modifier = Modifier.weight(1f)) { actions.useSource(Source.DEMO) }
            }
        }
        if (!demo) {
            Section("This bike") {
                Text("The name lives on the ESP, so every paired phone and the car screen show the same one.",
                    color = MotoColors.TextDim)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { renaming = true }, enabled = view.live, modifier = Modifier.weight(1f)) {
                        Text("Rename")
                    }
                    OutlinedButton(onClick = actions::forget, modifier = Modifier.weight(1f)) { Text("Forget / search again") }
                }
            }
        } else {
            Section("Simulate (demo only)") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Choice(if (sim.engineRunning) "Stop engine" else "Start engine", selected = false,
                        modifier = Modifier.weight(1f)) { actions.simEngine(!sim.engineRunning) }
                    Choice(if (sim.lowCharge) "Charging normal" else "Charging low", selected = false,
                        modifier = Modifier.weight(1f)) { actions.simLowCharge(!sim.lowCharge) }
                }
            }
        }
        Section("About") {
            Text("The bike decides what is allowed; this app only asks. A request can show WAITING, " +
                "for example grips until the engine runs. The car screen (Android Auto) shows the same status.",
                color = MotoColors.TextDim)
        }
    }
    if (renaming) RenameDialog(view.name, onDone = { name -> renaming = false; if (name != null) actions.rename(name) })
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MotoColors.Surface), shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text(title.uppercase(Locale.ROOT), color = MotoColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            HorizontalDivider(color = MotoColors.SurfaceHigh)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** A choice button: selected = filled + check mark, so it doesn't rely on colour. */
@Composable
private fun Choice(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick, modifier = modifier.height(52.dp)) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, fontWeight = FontWeight.Bold)
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier.height(52.dp)) { Text(label) }
    }
}

@Composable
private fun RenameDialog(current: String, onDone: (String?) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("Rename bike") },
        text = {
            Column {
                Text("Up to 18 characters. Symbols like . - * ★ are fine (★ and emoji count as 3-4).",
                    color = MotoColors.TextDim)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onDone(text) }) { Text("Rename") } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel") } },
    )
}

// ---------------------------------------------------------------- placeholders

@Composable
private fun ComingSoon(title: String, items: List<String>) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Section("$title · coming") {
            items.forEach { line ->
                Row(Modifier.padding(vertical = 6.dp)) {
                    Text("•", color = MotoColors.Info, modifier = Modifier.width(18.dp))
                    Text(line, color = MotoColors.Text, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
