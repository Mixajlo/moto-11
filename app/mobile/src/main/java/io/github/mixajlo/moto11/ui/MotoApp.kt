package io.github.mixajlo.moto11.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Notifications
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.delay
import androidx.compose.runtime.SideEffect
import android.view.WindowManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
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
import io.github.mixajlo.moto11.ble.StatusCodec
import io.github.mixajlo.moto11.data.Bike
import io.github.mixajlo.moto11.data.BikeState
import io.github.mixajlo.moto11.data.BikeStatus
import io.github.mixajlo.moto11.data.BikeView
import io.github.mixajlo.moto11.data.OutputIcon
import io.github.mixajlo.moto11.data.Source
import io.github.mixajlo.moto11.data.defaultOutputName
import java.util.Locale

/** What the screens can ask for. MainActivity forwards these to the Bike hub. */
interface BikeActions {
    fun output(number: Int, on: Boolean)              // OUT1-OUT4
    fun renameOutput(number: Int, name: String?)      // null = back to "Relay n"
    fun outputIcon(number: Int, icon: OutputIcon)
    fun cancelCrash()
    fun useSource(source: Source)
    fun rename(name: String)
    fun forget()
    fun simEngine(running: Boolean)
    fun simLowCharge(low: Boolean)
    fun simKeyOff(off: Boolean)
    fun simLowBattery(low: Boolean)
}

/** Demo-only simulation switches (FakeBike), shown in Settings. */
data class SimState(val engineRunning: Boolean, val lowCharge: Boolean, val keyOff: Boolean, val lowBattery: Boolean)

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
    // This device's text size (Settings > This device) scales every sp in the app.
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * UiPrefs.textSize.scale)) {
        MotoAppBody(view, sim, actions)
    }
}

@Composable
private fun MotoAppBody(view: BikeView, sim: SimState, actions: BikeActions) {
    var tab by rememberSaveable { mutableStateOf(Tab.BIKE) }
    var editing by rememberSaveable { mutableStateOf(EDIT_NONE) }   // name/icon page, over everything
    var railCollapsed by rememberSaveable { mutableStateOf(true) }   // side menu: icons only (default)
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        // safeDrawing includes the keyboard: the whole app shrinks to the space above it.
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val wide = maxWidth >= WIDE
            if (editing != EDIT_NONE) {
                EditPageFor(editing, view, actions) { editing = EDIT_NONE }
            } else if (wide) {
                Row(Modifier.fillMaxSize()) {
                    SideRail(tab, collapsed = railCollapsed, onTab = { tab = it },
                        onToggle = { railCollapsed = !railCollapsed })
                    Column(Modifier.fillMaxSize()) {
                        Header(view)
                        TabContent(tab, view, sim, actions, wide = true) { editing = it }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Header(view)
                    Box(Modifier.weight(1f)) { TabContent(tab, view, sim, actions, wide = false) { editing = it } }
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

/**
 * The landscape side menu. Collapsed by default: icons only, for more room. The › on top shows
 * the labels, ‹ hides them again. The selected tab has a filled pill behind its icon and,
 * when expanded, a bold label, so it doesn't rely on colour.
 */
@Composable
private fun SideRail(tab: Tab, collapsed: Boolean, onTab: (Tab) -> Unit, onToggle: () -> Unit) {
    val width by animateDpAsState(if (collapsed) 48.dp else 96.dp, label = "rail")
    Column(
        Modifier.width(width).fillMaxHeight().background(MotoColors.Surface).padding(bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The toggle: small, right at the top, with a line under it, so it reads as a control
        // of the menu and not as one more tab. Same place whether the menu is open or not.
        Box(
            Modifier.fillMaxWidth().height(28.dp).clickable(onClick = onToggle)
                .semantics { contentDescription = if (collapsed) "Show menu labels" else "Hide menu labels" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (collapsed) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = null, tint = MotoColors.TextDim, modifier = Modifier.size(16.dp),
            )
        }
        HorizontalDivider(color = MotoColors.SurfaceHigh, modifier = Modifier.padding(horizontal = 8.dp))
        Spacer(Modifier.height(6.dp))
        Tab.entries.forEach { t ->
            val sel = t == tab
            Column(
                Modifier.fillMaxWidth().clickable { onTab(t) }.padding(vertical = if (collapsed) 10.dp else 6.dp)
                    .semantics { contentDescription = t.label + if (sel) ", selected" else "" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (sel) MotoColors.SurfaceHigh else Color.Transparent)
                        .border(if (sel) BorderStroke(1.5.dp, MotoColors.Info) else BorderStroke(0.dp, Color.Transparent),
                            RoundedCornerShape(50))
                        .padding(horizontal = if (collapsed) 8.dp else 16.dp, vertical = 4.dp),
                ) {
                    Icon(t.icon, contentDescription = null, tint = if (sel) MotoColors.Text else MotoColors.TextDim)
                }
                if (!collapsed) {
                    Text(t.label, fontSize = 12.sp, maxLines = 1,
                        color = if (sel) MotoColors.Text else MotoColors.TextDim,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
private fun TabContent(tab: Tab, view: BikeView, sim: SimState, actions: BikeActions, wide: Boolean, onEdit: (Int) -> Unit) {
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
        Tab.SETTINGS -> SettingsTab(view, sim, actions, wide, onEdit)
    }
}

// ---------------------------------------------------------------- header

@Composable
private fun Header(view: BikeView) {
    // A slim bar: the screen space belongs to the bike, not the title. Bike name left, clock in
    // the middle (easy to find at a glance, on every tab), link chip right.
    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 2.dp)) {
        Text(view.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.CenterStart).fillMaxWidth(0.32f))
        Clock(Modifier.align(Alignment.Center))
        Box(Modifier.align(Alignment.CenterEnd)) { LinkChip(view) }
    }
}

/** The time of day in the phone's 12/24 h format, ticking on the minute. */
@Composable
private fun Clock(modifier: Modifier) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000 + 50)   // wake just after the next full minute
        }
    }
    Text(android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(now)),
        fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MotoColors.Text, modifier = modifier)
}

/**
 * One or two words for the chip; the full sentence from the link is shown in Settings and on the
 * Bike tab while there is no data. Keyed on the BleBike messages.
 */
private fun linkWord(link: String): String {
    val l = link.lowercase(Locale.ROOT)
    return when {
        "permission" in l -> "NO PERMISSION"
        "bluetooth is off" in l -> "BLUETOOTH OFF"
        "searching" in l || "scan" in l -> "SEARCHING"
        "pairing" in l -> "PAIRING"
        "waiting" in l -> "WAITING"
        "lost" in l || "reconnect" in l -> "RECONNECTING"
        "connect" in l || "setting up" in l || "starting" in l -> "CONNECTING"
        "not a moto-11" in l || "unknown format" in l -> "WRONG DEVICE"
        else -> "OFFLINE"
    }
}

/** Link state as a labelled chip: shape + text, colour only as a helper. */
@Composable
private fun LinkChip(view: BikeView) {
    val (label, color, filled) = when {
        view.source == Source.DEMO -> Triple("DEMO", MotoColors.Demo, false)
        view.live -> Triple("CONNECTED", MotoColors.On, true)
        else -> Triple(linkWord(view.link), MotoColors.TextDim, false)
    }
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .then(if (filled) Modifier.background(color) else Modifier.border(BorderStroke(1.5.dp, color), shape))
            .padding(horizontal = 8.dp, vertical = 1.dp),
    ) {
        Text(label, color = if (filled) Color.Black else color, fontSize = 11.sp, fontWeight = FontWeight.Bold,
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
        // One shown output = one wide card; otherwise two columns (3 outputs leave one gap).
        val columns = if (s != null && UiPrefs.arrange(s.outputs).size <= 1) 1 else 2
        val noData: @Composable () -> Unit = {
            Text("No data from the bike yet: ${view.link}.", color = MotoColors.TextDim,
                style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(8.dp))
        }
        if (twoPane) {
            // Landscape: everything on one screen, no scrolling. The status card and the tiles
            // stretch to the height there is; the voltage and tiles shrink to fit.
            // On a tablet the info card is even narrower (the voltage shrinks with it); on a phone
            // in landscape it keeps the approved width.
            val infoWeight = if (maxWidth >= 900.dp) 0.42f else 0.62f
            Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // The info card is narrow; the four switchable cards get the room.
                Column(Modifier.weight(infoWeight).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (s?.crashPending == true) CrashBanner(actions)
                    if (s?.alert != null) AlertBanner(s.alert)
                    StatusCard(s, big = true, modifier = Modifier.weight(1f))
                }
                Box(Modifier.weight(1.6f).fillMaxHeight()) {
                    if (s == null) noData() else TileGrid(columns, tilesFor(s, actions), tileHeight = null)
                }
            }
        } else {
            val tiles: @Composable () -> Unit = {
                if (s == null) noData() else TileGrid(columns, tilesFor(s, actions), tileHeight = 140.dp)
            }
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
private fun StatusCard(s: BikeStatus?, big: Boolean, modifier: Modifier = Modifier) {
    // big = landscape: the card gets a fixed height (weight) and the number fills what is left.
    Card(colors = CardDefaults.cardColors(containerColor = MotoColors.Surface), shape = RoundedCornerShape(20.dp),
        modifier = modifier.fillMaxWidth()) {
      BoxWithConstraints {
        // The lines and label grow with the card on a tablet (a phone landscape card is ~280 dp tall).
        val k = if (big) minOf(maxHeight.value / 300f, maxWidth.value / 200f).coerceIn(1f, 1.7f) else 1f
        Column(Modifier.padding(horizontal = if (big) 16.dp else 20.dp, vertical = if (big) 12.dp else 20.dp)) {
            Text("Battery", color = MotoColors.TextDim, fontSize = (14 * k).sp, fontWeight = FontWeight.Medium)
            // The number scales with the card (width, and in landscape the height left) and never
            // wraps ("13.85" + " V" is about 4 digits wide).
            BoxWithConstraints(Modifier.fillMaxWidth().then(if (big) Modifier.weight(1f) else Modifier),
                contentAlignment = Alignment.CenterStart) {
                val byWidth = maxWidth.value / 3.3f   // "13.85" in Light + a small "V"
                val byHeight = if (big) maxHeight.value * 0.8f else Float.MAX_VALUE
                val num = minOf(byWidth, byHeight).coerceIn(28f, if (big) 96f else 72f)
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
                Spacer(Modifier.height(if (big) 4.dp else 8.dp))
                HorizontalDivider(color = MotoColors.SurfaceHigh)
                Spacer(Modifier.height(if (big) 8.dp else 12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(((if (big) 6 else 10) * k).dp)) {
                    // Short lines: the icon says what it is about, the word says the state.
                    StatusLine(painterResource(R.drawable.ic_tile_engine), engineWord(s), MotoColors.Text,
                        describe = "Engine", scale = k)
                    val (charge, low) = when {
                        s.chargeMarginal -> "Charging LOW" to true
                        s.state == BikeState.RUNNING -> "Charging" to false
                        else -> "Not charging" to false
                    }
                    StatusLine(painterResource(R.drawable.ic_out_charger), charge,
                        if (low) MotoColors.Alert else MotoColors.Text, describe = "Charging", scale = k)
                    // An alert has its own banner above this card; here only the all-clear line.
                    if (s.alert == null) StatusLine(rememberVector(Icons.Filled.Notifications), "No alerts",
                        MotoColors.TextDim, describe = "Alerts", scale = k)
                }
            }
        }
      }
    }
}

@Composable
private fun rememberVector(v: ImageVector): Painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(v)

@Composable
private fun StatusLine(icon: Painter, text: String, color: Color, describe: String? = null, scale: Float = 1f) {
    // describe = what the icon stands for, read out by screen readers ("Charging: OK").
    Row(Modifier.semantics(mergeDescendants = true) { if (describe != null) contentDescription = "$describe: $text" },
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size((22 * scale).dp))
        Spacer(Modifier.width((12 * scale).dp))
        Text(text, color = color, fontSize = (16 * scale).sp, fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

/** One or two words for the engine line (the power icon says it's about the engine). */
private fun engineWord(s: BikeStatus): String = when (s.state) {
    BikeState.RUNNING -> "Running"
    BikeState.POWERED -> "Engine off"
    BikeState.ARMED -> "Key on"
    BikeState.OFF_DELAY -> "Shutting down"
    BikeState.SLEEP -> "Asleep"
} + if (s.benchSim) " (sim)" else ""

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

/** One tile per output OUT1-OUT4, under the name the rider gave it (Settings > Outputs). */
private fun tilesFor(s: BikeStatus, a: BikeActions): List<TileSpec> = UiPrefs.arrange(s.outputs).map { o ->
    TileSpec(
        title = o.name,
        value = when { o.on -> "ON"; o.wanted -> "WAITING"; else -> "OFF" },
        // The detail line: how long it has been on, why it is held, or what a tap does.
        hint = when {
            o.on -> Bike.minutesOn(o.number)?.let { m ->
                if (m < 1) "on just now" else if (m < 60) "on for $m min" else "on for ${m / 60} h ${m % 60} min"
            } ?: "tap to turn off"
            o.wanted -> o.heldReason ?: "held by the bike"
            else -> "tap to turn on"
        },
        icon = { painterResource(o.icon.drawable) },
        style = when { o.on -> TileStyle.FILLED; o.wanted -> TileStyle.DASHED; else -> TileStyle.OUTLINED },
        onClick = { a.output(o.number, !o.wanted) },
    )
}

@Composable
/** tileHeight null = share the height there is (landscape: the whole grid fits, no scrolling). */
private fun TileGrid(columns: Int, tiles: List<TileSpec>, tileHeight: Dp?) {
    val gap = if (tileHeight == null) 10.dp else 12.dp
    Column(Modifier.then(if (tileHeight == null) Modifier.fillMaxSize() else Modifier),
        verticalArrangement = Arrangement.spacedBy(gap)) {
        tiles.chunked(columns).forEach { row ->
            Row(Modifier.then(if (tileHeight == null) Modifier.weight(1f) else Modifier),
                horizontalArrangement = Arrangement.spacedBy(gap)) {
                val size = if (tileHeight == null) Modifier.fillMaxHeight() else Modifier.height(tileHeight)
                row.forEach { Tile(it, Modifier.weight(1f).then(size), compact = tileHeight == null) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Tile(t: TileSpec, modifier: Modifier, compact: Boolean = false) {
    val shape = RoundedCornerShape(20.dp)
    val radius: Dp = 20.dp
    val (bg, fg) = when (t.style) {
        TileStyle.FILLED -> MotoColors.On to Color.Black
        TileStyle.OUTLINED, TileStyle.DASHED -> MotoColors.Surface to MotoColors.Text
    }
    BoxWithConstraints(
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
            .semantics { contentDescription = "${t.title}: ${t.value}" },
    ) {
        // Everything grows with the card: a phone card (~140 dp tall) is the 1x design; a tablet
        // card is much bigger, and phone-size text left its middle empty.
        val s = minOf(maxHeight.value / 140f, maxWidth.value / 220f).coerceIn(1f, 2.2f)
        val valueColor = if (t.style == TileStyle.DASHED) MotoColors.Waiting else fg
        Column(
            Modifier.fillMaxSize().padding(((if (compact) 12 else 16) * s).dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(t.icon(), contentDescription = null, tint = valueColor, modifier = Modifier.size((28 * s).dp))
                Spacer(Modifier.width((10 * s).dp))
                Text(t.title, color = fg, fontSize = (16 * s).sp, fontWeight = FontWeight.Medium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            // Bottom: a switch drawing (knob right = on, left = off; dashed = waiting) + state + detail.
            Row(verticalAlignment = Alignment.CenterVertically) {
                SwitchGraphic(t.style, valueColor, s)
                Spacer(Modifier.width((14 * s).dp))
            Column {
                Text(t.value, color = valueColor, fontSize = (24 * s).sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (t.hint != null) {
                    Text(t.hint, color = if (bg == MotoColors.Surface) MotoColors.TextDim else fg.copy(alpha = 0.8f),
                        fontSize = (12 * s).sp, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                }
            }
            }
        }
    }
}

/**
 * A drawn toggle switch: knob on the right = ON, on the left = OFF or WAITING; the track is dashed
 * while WAITING. Position + outline style carry the state, colour only helps.
 */
@Composable
private fun SwitchGraphic(style: TileStyle, color: Color, s: Float) {
    val w = (52 * s).dp
    val h = (28 * s).dp
    val on = style == TileStyle.FILLED
    Box(
        Modifier.size(w, h).drawBehind {
            val stroke = 2.5.dp.toPx()
            val r = size.height / 2
            drawRoundRect(
                color = color,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius(r),
                style = Stroke(width = stroke,
                    pathEffect = if (style == TileStyle.DASHED) PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) else null),
            )
            val knobR = r - stroke * 2.2f
            val cx = if (on) size.width - r else r
            drawCircle(color = color, radius = knobR, center = Offset(cx, r))
        },
    )
}

// ---------------------------------------------------------------- settings

@Composable
private fun SettingsTab(view: BikeView, sim: SimState, actions: BikeActions, wide: Boolean, onEdit: (Int) -> Unit) {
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
                    OutlinedButton(onClick = { onEdit(EDIT_BIKE) }, enabled = view.live, modifier = Modifier.weight(1f)) {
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
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Key off = the moment 30 s after key-off: outputs without "hold" are off.
                    Choice(if (sim.keyOff) "Key on" else "Key off (30 s later)", selected = false,
                        modifier = Modifier.weight(1f)) { actions.simKeyOff(!sim.keyOff) }
                    Choice(if (sim.lowBattery) "Battery normal" else "Battery low (guard)", selected = false,
                        modifier = Modifier.weight(1f)) { actions.simLowBattery(!sim.lowBattery) }
                }
            }
        }
        val outputs = view.status?.outputs
        Section("Outputs") {
            Text("Name each relay after what it feeds (fog lights, grips, seat...). The names are kept on " +
                "the bike, so every phone and the car screen show them.", color = MotoColors.TextDim)
            Spacer(Modifier.height(8.dp))
            if (outputs == null) {
                Text("Connect to the bike to see and change them.", color = MotoColors.TextDim)
            } else {
                outputs.forEach { o ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("OUT${o.number}", color = MotoColors.TextDim, modifier = Modifier.width(56.dp),
                            style = MaterialTheme.typography.labelLarge)
                        Icon(painterResource(o.icon.drawable), contentDescription = o.icon.label,
                            tint = MotoColors.Text, modifier = Modifier.padding(end = 10.dp).size(22.dp))
                        Text(o.name, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { onEdit(o.number) }, enabled = demo || view.live) {
                            Text("Rename")
                        }
                    }
                }
            }
        }
        Section("This device") {
            Text("How this phone or tablet shows the bike. Not stored on the bike: each device can differ.",
                color = MotoColors.TextDim)
            Spacer(Modifier.height(12.dp))
            Text("Text size", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UiPrefs.TextSize.entries.forEach { ts ->
                    Choice(ts.label, selected = UiPrefs.textSize == ts, modifier = Modifier.weight(1f)) { UiPrefs.setText(ts) }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Outputs on the Bike screen: show or hide, and the order", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            val byNumber = (view.status?.outputs ?: emptyList()).associateBy { it.number }
            UiPrefs.order.forEachIndexed { idx, n ->
                val o = byNumber[n]
                val shown = n !in UiPrefs.hidden
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("OUT$n", color = MotoColors.TextDim, modifier = Modifier.width(56.dp),
                        style = MaterialTheme.typography.labelLarge)
                    o?.let {
                        Icon(painterResource(it.icon.drawable), contentDescription = null, tint = MotoColors.Text,
                            modifier = Modifier.padding(end = 10.dp).size(22.dp))
                    }
                    Text(o?.name ?: defaultOutputName(n), style = MaterialTheme.typography.titleMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        color = if (shown) MotoColors.Text else MotoColors.TextDim)
                    // Up / down: move in this device's order.
                    IconButton(onClick = { UiPrefs.move(n, -1) }, enabled = idx > 0) {
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move OUT$n up")
                    }
                    IconButton(onClick = { UiPrefs.move(n, +1) }, enabled = idx < UiPrefs.order.size - 1) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move OUT$n down")
                    }
                    // Shown = filled button with a check; hidden = outlined "Hidden".
                    Choice(if (shown) "Shown" else "Hidden", selected = shown, modifier = Modifier.width(132.dp)) {
                        UiPrefs.setHidden(n, shown)
                    }
                }
            }
        }
        Section("About") {
            Text("The bike decides what is allowed; this app only asks. A request can show WAITING, " +
                "for example heated grips until the engine runs. The car screen (Android Auto) shows the same status.",
                color = MotoColors.TextDim)
        }
    }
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

/**
 * The icon choice. [columns] = 6 (one row, portrait) or 3 (two rows, landscape next to the name).
 * Selected = filled + thick white outline, and its name is written below, so the choice never
 * depends on colour.
 */
@Composable
private fun IconPicker(selected: OutputIcon, columns: Int, labelOf: (OutputIcon) -> String, onPick: (OutputIcon) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutputIcon.entries.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { ic ->
                    val sel = ic == selected
                    val shape = RoundedCornerShape(12.dp)
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(shape)
                            .background(if (sel) MotoColors.Info else MotoColors.SurfaceHigh)
                            .border(BorderStroke(if (sel) 3.dp else 1.dp, if (sel) Color.White else MotoColors.Outline), shape)
                            .clickable { onPick(ic) }
                            .semantics { contentDescription = ic.label + if (sel) ", selected" else "" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(ic.drawable), contentDescription = null,
                            tint = if (sel) Color.Black else MotoColors.Text, modifier = Modifier.size(26.dp))
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MotoColors.Info, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            // The same words the icon puts in the name box ("Relay 1", "Fog lights"...).
            Text("Icon: ${labelOf(selected)}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        }
    }
}

/** What the edit page is editing: the bike name (-1) or an output (1-4). 0 = nothing open. */
private const val EDIT_NONE = 0
private const val EDIT_BIKE = -1

/** Opens the right edit page for [editing] and applies the result through [actions]. */
@Composable
private fun EditPageFor(editing: Int, view: BikeView, actions: BikeActions, close: () -> Unit) {
    if (editing == EDIT_BIKE) {
        EditPage("Rename bike", view.name, maxChars = StatusCodec.NAME_MAX_BYTES, problem = StatusCodec::nameProblem,
            onDone = { name, _ -> close(); if (!name.isNullOrEmpty()) actions.rename(name) })
        return
    }
    val current = view.status?.outputs?.firstOrNull { it.number == editing }
    if (current == null) { close(); return }
    EditPage(
        "OUT$editing: name and icon", current.name,
        resetLabel = "Reset to ${defaultOutputName(editing)}",
        onReset = { close(); actions.renameOutput(editing, null); actions.outputIcon(editing, OutputIcon.SWITCH) },
        initialIcon = current.icon,
        defaultName = defaultOutputName(editing),
        maxChars = StatusCodec.OUT_NAME_MAX_CHARS, problem = StatusCodec::outputNameProblem,
        onDone = { name, icon ->
            close()
            if (name != null) {
                // An empty name means "back to Relay n".
                if (name != current.name) actions.renameOutput(editing, name.ifEmpty { null })
                if (icon != null && icon != current.icon) actions.outputIcon(editing, icon)
            }
        },
    )
}

/**
 * A page inside the app (not a popup window): the app window already shrinks above the keyboard,
 * so Cancel / Save, the icons and the name all stay reachable. In landscape the icons (3 x 2) sit
 * left of the name, so both fit above the keyboard.
 */
@Composable
private fun EditPage(
    title: String,
    current: String,
    resetLabel: String? = null,
    onReset: (() -> Unit)? = null,
    initialIcon: OutputIcon? = null,              // non-null = also offer the icon picker
    defaultName: String? = null,                  // "Relay n": what the Switch icon fills in
    maxChars: Int,                                // typing stops here (letters, any alphabet)
    problem: (String) -> String?,                 // what the ESP would refuse (bytes, spaces...)
    onDone: (name: String?, icon: OutputIcon?) -> Unit,
) {
    // The keyboard doesn't open by itself; the ✕ clears the name. Saveable, so a rotation or the
    // keyboard re-laying out the page keeps the picked icon and the typed name.
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(current, TextRange(current.length)))
    }
    var iconId by rememberSaveable { mutableStateOf(initialIcon?.id ?: -1) }   // -1 = no picker
    val icon: OutputIcon? = if (iconId < 0) null else OutputIcon.of(iconId)
    // Tapping the field selects the whole name, so typing replaces it. The tap itself also moves
    // the cursor right after focus, so the first selection-only change after focus is overridden.
    var selectAllNext by remember { mutableStateOf(false) }
    val chars = text.text.codePointCount(0, text.text.length)
    val issue = text.text.trim().let { if (it.isEmpty()) null else problem(it) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    BackHandler { onDone(null, null) }

    // The name an icon suggests: its own label, or "Relay n" for the plain switch.
    fun suggested(ic: OutputIcon) = if (ic == OutputIcon.SWITCH) (defaultName ?: ic.label) else ic.label

    val picker: @Composable (Int) -> Unit = { columns ->
        icon?.let { sel ->
            IconPicker(sel, columns, labelOf = ::suggested) { picked ->
                // Fill the name from the icon, unless the rider already typed their own.
                val now = text.text.trim()
                val untouched = now.isEmpty() || now == defaultName || now == suggested(sel) ||
                    OutputIcon.entries.any { now == it.label }
                if (untouched) {
                    val s = suggested(picked)
                    text = TextFieldValue(s, TextRange(s.length))
                }
                iconId = picked.id
            }
        }
    }

    val nameField: @Composable () -> Unit = {
        Column {
            OutlinedTextField(
                value = text,
                onValueChange = { v ->
                    if (selectAllNext && v.text == text.text) {
                        // The tap that focused the field: select everything instead of placing the cursor.
                        selectAllNext = false
                        text = v.copy(selection = TextRange(0, v.text.length))
                        return@OutlinedTextField
                    }
                    selectAllNext = false
                    // Cut at maxChars letters (not bytes): 17 Cyrillic letters fit as well as 17 Latin.
                    val n = v.text.codePointCount(0, v.text.length)
                    text = if (n <= maxChars) v else {
                        val end = v.text.offsetByCodePoints(0, maxChars)
                        TextFieldValue(v.text.substring(0, end), TextRange(end))
                    }
                },
                singleLine = true,
                label = { Text("Name") },
                trailingIcon = {
                    if (text.text.isNotEmpty()) {
                        IconButton(onClick = { text = TextFieldValue("") }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear the name")
                        }
                    }
                },
                isError = issue != null,
                supportingText = {
                    Text(issue ?: "$chars / $maxChars", color = if (issue != null) MotoColors.Alert else MotoColors.TextDim)
                },
                // The keyboard's ✓ closes the keyboard (the page stays open for the icon).
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth().onFocusChanged { f ->
                    if (f.isFocused) {
                        selectAllNext = true
                        text = text.copy(selection = TextRange(0, text.text.length))
                    }
                },
            )
            if (resetLabel != null && onReset != null) {
                TextButton(onClick = onReset) { Text(resetLabel) }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(MotoColors.Background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { onDone(null, null) }) { Text("Cancel") }
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
            Button(onClick = { onDone(text.text.trim(), icon) }, enabled = issue == null) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        }
        HorizontalDivider(color = MotoColors.SurfaceHigh)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val sideBySide = icon != null && maxWidth > maxHeight && maxWidth >= 560.dp
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (sideBySide) {
                    Row(Modifier.widthIn(max = 900.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Box(Modifier.weight(1f)) { picker(3) }
                        Box(Modifier.weight(1.3f)) { nameField() }
                    }
                } else {
                    Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        picker(6)
                        nameField()
                    }
                }
            }
        }
    }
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
