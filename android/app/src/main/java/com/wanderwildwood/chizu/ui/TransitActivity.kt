package com.wanderwildwood.chizu.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.organicmaps.R
import com.mudita.mmd.ThemeMMD
import com.mudita.mmd.components.text.TextMMD
import com.wanderwildwood.chizu.OnlineTransit
import com.wanderwildwood.chizu.TransitPlan
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The connections by bus and train for the trip in the route planner, from a timetable server
 * (see [OnlineTransit]): a list of them, the time to leave or to be there, and the parts of one that is pressed.
 * Compose, like the About: its lists are the house's PagedColumn.
 *
 * Show on map draws the pressed connection's line on the map (see BookmarkManager's
 * nativeShowConnectionLine) in place of the planner's own route, and goes back to it. Back on the
 * map comes back to this list, as it was, without asking the server; closing the list takes the
 * line away and the planner's own route comes back. So does a new start or end, or another mode.
 *
 * A walk pressed in a connection's parts asks the map's own walking directions for it; back on the
 * map comes back to those parts, where the connection's other walks are.
 *
 * The server is asked once when the screen opens and once for each thing asked for after that (a
 * new time, Later or Earlier connections, Try again). Nothing is asked again on its own.
 */
class TransitActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val trip = TransitTrip(
            intent.getStringExtra(FROM).orEmpty(), intent.getDoubleExtra(FROM_LAT, 0.0), intent.getDoubleExtra(FROM_LON, 0.0),
            intent.getStringExtra(TO).orEmpty(), intent.getDoubleExtra(TO_LAT, 0.0), intent.getDoubleExtra(TO_LON, 0.0),
        )
        // Kept while the screen is turned or redrawn, so that is never a reason to ask the server
        // again; back from a connection on the map, the list it was chosen from.
        val model = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                (OnlineTransit.keptList() ?: TransitModel()) as T
        })[TransitModel::class.java]
        if (!model.started) {
            model.started = true
            model.ask(this, trip, more = false)
        }
        setContent {
            ThemeMMD(colorScheme = monochrome, typography = houseTypography) { DarkSelection {
                TransitScreen(model, trip, onMap = { finish() }, onClose = { OnlineTransit.listClosed(); finish() })
            } }
        }
    }

    companion object {
        private const val FROM = "from"
        private const val FROM_LAT = "from_lat"
        private const val FROM_LON = "from_lon"
        private const val TO = "to"
        private const val TO_LAT = "to_lat"
        private const val TO_LON = "to_lon"

        @JvmStatic
        fun intent(context: Context, from: String, fromLat: Double, fromLon: Double, to: String, toLat: Double, toLon: Double): Intent =
            Intent(context, TransitActivity::class.java)
                .putExtra(FROM, from).putExtra(FROM_LAT, fromLat).putExtra(FROM_LON, fromLon)
                .putExtra(TO, to).putExtra(TO_LAT, toLat).putExtra(TO_LON, toLon)
    }
}

class TransitTrip(val from: String, val fromLat: Double, val fromLon: Double, val to: String, val toLat: Double, val toLon: Double)

/** What the screen shows, and the one place a request is sent from. */
class TransitModel : ViewModel() {
    var started = false

    /** When to leave, or with [arriveBy] when to be there; null is leaving now. */
    var at by mutableStateOf<Instant?>(null)
    var arriveBy by mutableStateOf(false)
    var asking by mutableStateOf(false)

    /** How the last request failed; null when it did not, or none was made. */
    var failed by mutableStateOf<TransitPlan.Result?>(null)

    /** True once the server has answered for this trip and time. */
    var answered by mutableStateOf(false)
    var found by mutableStateOf<List<TransitPlan.Itinerary>>(emptyList())

    /** The way on foot, when the server gave one. */
    var walk by mutableStateOf<TransitPlan.Itinerary?>(null)

    /** Asks for the connections beyond those listed: the later ones, or with [arriveBy] the earlier. Empty for none. */
    var beyond by mutableStateOf("")

    /** True when those were asked for and the server had none. */
    var noneBeyond by mutableStateOf(false)
    var open by mutableStateOf<TransitPlan.Itinerary?>(null)

    // The time the list was asked for; the connections beyond it are asked for with the same one.
    var asked: Instant = Instant.EPOCH
        private set
    private var turn = 0

    /**
     * One request: the connections from [at] on, or with [more] the ones after those listed. With
     * [arriveBy] the list begins with the last one there in time, and [more] is the ones before.
     */
    fun ask(context: Context, trip: TransitTrip, more: Boolean) {
        if (asking) return
        if (!more) {
            asked = at ?: Instant.now()
            found = emptyList()
            walk = null
            beyond = ""
            answered = false
        }
        asking = true
        failed = null
        noneBeyond = false
        val mine = ++turn
        val url = TransitPlan.planUrl(
            OnlineTransit.server(context), trip.fromLat, trip.fromLon, trip.toLat, trip.toLon, asked, if (more) beyond else "", arriveBy,
        )
        OnlineTransit.ask(context.applicationContext, url) answer@{ result ->
            if (mine != turn) return@answer
            asking = false
            if (result is TransitPlan.Result.Found) {
                answered = true
                found = found + if (arriveBy) result.answer.itineraries.sortedByDescending { it.start } else result.answer.itineraries
                if (!more) walk = result.answer.direct.firstOrNull()
                beyond = if (arriveBy) result.answer.earlier else result.answer.later
                noneBeyond = more && result.answer.itineraries.isEmpty()
            } else {
                failed = result
            }
        }
    }
}

/** The words of a connection from the app's strings, and how this phone tells the time. */
fun transitStyle(context: Context): TransitPlan.Style {
    val res = context.resources
    val words = TransitPlan.Words(
        summary = res.getString(R.string.online_transit_summary),
        minutes = res.getString(R.string.online_transit_minutes),
        hours = res.getString(R.string.online_transit_hours),
        wholeHours = res.getString(R.string.online_transit_whole_hours),
        changes = { n -> if (n == 0) res.getString(R.string.online_transit_no_changes) else res.getQuantityString(R.plurals.online_transit_changes, n, n) },
        stops = { n -> res.getQuantityString(R.plurals.online_transit_stops, n, n) },
        walk = res.getString(R.string.online_transit_walk),
        walkTo = res.getString(R.string.online_transit_walk_to),
        ride = res.getString(R.string.online_transit_ride),
        toward = res.getString(R.string.online_transit_toward),
        platform = res.getString(R.string.online_transit_platform),
        cancelled = res.getString(R.string.online_transit_cancelled),
        planned = res.getString(R.string.online_transit_planned),
        late = res.getString(R.string.online_transit_late),
        early = res.getString(R.string.online_transit_early),
        start = res.getString(R.string.online_transit_your_start),
        end = res.getString(R.string.online_transit_your_destination),
        zoneNote = res.getString(R.string.online_transit_zone_note),
        kind = { kind ->
            res.getString(
                when (kind) {
                    TransitPlan.Kind.WALK -> R.string.online_transit_kind_walk
                    TransitPlan.Kind.BUS -> R.string.online_transit_kind_bus
                    TransitPlan.Kind.COACH -> R.string.online_transit_kind_coach
                    TransitPlan.Kind.TRAM -> R.string.online_transit_kind_tram
                    TransitPlan.Kind.SUBWAY -> R.string.online_transit_kind_subway
                    TransitPlan.Kind.TRAIN -> R.string.online_transit_kind_train
                    TransitPlan.Kind.FERRY -> R.string.online_transit_kind_ferry
                    TransitPlan.Kind.FLIGHT -> R.string.online_transit_kind_flight
                    TransitPlan.Kind.FUNICULAR -> R.string.online_transit_kind_funicular
                    TransitPlan.Kind.CABLE -> R.string.online_transit_kind_cable
                    TransitPlan.Kind.OTHER -> R.string.online_transit_kind_other
                }
            )
        },
    )
    val zone = ZoneId.systemDefault()
    return TransitPlan.Style(words, DateFormat.is24HourFormat(context), Locale.getDefault(), zone, LocalDate.now(zone))
}

private fun failureWords(context: Context, result: TransitPlan.Result): String = when (result) {
    is TransitPlan.Result.NoNetwork -> context.getString(R.string.online_transit_no_network)
    is TransitPlan.Result.Unreachable -> context.getString(R.string.online_transit_unreachable)
    is TransitPlan.Result.ServerError -> context.getString(R.string.online_transit_server_error, result.what)
    is TransitPlan.Result.Unreadable -> context.getString(R.string.online_transit_unreadable)
    is TransitPlan.Result.Found -> ""
}

private val LIST_PADDING = PaddingValues(start = 20.dp, end = 12.dp)

@OptIn(ExperimentalMaterial3Api::class) // the house top bar is built on Material's
@Composable
fun TransitScreen(model: TransitModel, trip: TransitTrip, onMap: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val style = remember { transitStyle(context) }
    val listState = rememberLazyListState()
    var picking by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val open = model.open
    BackHandler(enabled = open != null) { model.open = null }
    BackHandler(enabled = open == null, onBack = onClose)

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).systemBarsPadding()) {
        TopAppBarMMD(title = { TextMMD(text = stringResource(R.string.online_transit_title)) })
        val room = Modifier.fillMaxWidth().weight(1f)
        if (open != null) {
            Legs(open, style, room, onWalk = { index ->
                OnlineTransit.walkOnMap(context, model, open, index)
                onMap()
            })
        } else {
            Connections(
                model, trip, style, listState, room,
                onPickTime = { picking = true },
                onSources = {
                    openLink(context, OnlineTransit.SOURCES, context.getString(R.string.about_no_browser_address, "transitous.org/sources")) { notice = it }
                },
            )
        }
        if (open != null) {
            // The connection's line on the map, in place of any shown before; the map then shows it, framed.
            HouseButton(
                label = stringResource(R.string.online_transit_show_on_map),
                onClick = {
                    OnlineTransit.showOnMap(model, open)
                    onMap()
                },
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp),
            )
        }
        HouseButton(
            label = stringResource(R.string.back),
            onClick = { if (open != null) model.open = null else onClose() },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }

    if (picking) {
        TimePicker(
            style,
            model.arriveBy,
            onPick = { at, arriveBy ->
                picking = false
                model.at = at
                model.arriveBy = arriveBy
                model.ask(context, trip, more = false)
            },
            onDismiss = { picking = false },
        )
    }
    notice?.let { words ->
        EInkDialog(onDismiss = { notice = null }) {
            TextMMD(text = words, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(14.dp))
            HouseButton(label = stringResource(R.string.close), onClick = { notice = null }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** The list: the trip, the time asked for, then what the server said. A content list, so the cut row shows. */
@Composable
private fun Connections(
    model: TransitModel,
    trip: TransitTrip,
    style: TransitPlan.Style,
    listState: LazyListState,
    modifier: Modifier,
    onPickTime: () -> Unit,
    onSources: () -> Unit,
) {
    val context = LocalContext.current
    val at = model.at
    val arriveBy = model.arriveBy
    val asking = model.asking
    val failed = model.failed
    val answered = model.answered
    val found = model.found
    val walk = model.walk
    val beyond = model.beyond
    val noneBeyond = model.noneBeyond
    val beginsLate = remember(found) { if (arriveBy) null else TransitPlan.beginsLate(found, model.asked, style) }
    val zoneNote = remember(found) { found.firstNotNullOfOrNull { TransitPlan.zoneNote(it, style) } }

    PagedColumn(modifier = modifier, state = listState, contentPadding = LIST_PADDING, showCutRow = true) {
        item {
            TextMMD(
                text = stringResource(R.string.online_transit_trip, trip.from, trip.to),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
        item {
            Column(Modifier.fillMaxWidth().clickable(enabled = !asking, onClick = onPickTime).padding(vertical = 12.dp)) {
                TextMMD(
                    text = if (at == null) stringResource(R.string.online_transit_leave_now)
                    else stringResource(
                        if (arriveBy) R.string.online_transit_arrive_by else R.string.online_transit_leave_at,
                        TransitPlan.clock(at, style.phoneZone, style),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                )
                TextMMD(text = stringResource(R.string.online_transit_change_time), style = MaterialTheme.typography.labelSmall)
            }
        }
        if (beginsLate != null) item { Paragraph(stringResource(R.string.online_transit_begins_late, beginsLate)) }
        if (zoneNote != null) item { Paragraph(zoneNote) }
        found.forEachIndexed { i, itinerary ->
            item {
                DottedRule(start = 0.dp, end = 0.dp)
                Column(Modifier.fillMaxWidth().clickable { model.open = itinerary }.padding(vertical = 12.dp)) {
                    TextMMD(text = TransitPlan.summary(itinerary, style), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    TextMMD(text = TransitPlan.outline(itinerary, style), style = MaterialTheme.typography.bodySmall)
                    TransitPlan.delays(itinerary, style)?.let { TextMMD(text = it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold) }
                }
                if (i == found.lastIndex) DottedRule(start = 0.dp, end = 0.dp)
            }
        }
        if (answered && found.isEmpty() && !asking && failed == null) {
            item {
                Paragraph(
                    if (walk == null) stringResource(R.string.online_transit_none)
                    else stringResource(R.string.online_transit_none_walk, TransitPlan.length(walk.seconds, style))
                )
            }
        }
        if (noneBeyond) item { Paragraph(stringResource(if (arriveBy) R.string.online_transit_none_earlier else R.string.online_transit_none_later)) }
        if (asking) item { Paragraph(stringResource(R.string.online_transit_asking)) }
        if (failed != null) {
            item {
                Paragraph(failureWords(context, failed))
                HouseButton(
                    label = stringResource(R.string.online_transit_try_again),
                    onClick = { model.ask(context, trip, more = answered) },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                )
            }
        } else if (answered && beyond.isNotEmpty() && !asking) {
            item {
                HouseButton(
                    label = stringResource(if (arriveBy) R.string.online_transit_earlier else R.string.online_transit_later),
                    onClick = { model.ask(context, trip, more = true) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                )
            }
        }
        if (answered) {
            item {
                Column(Modifier.fillMaxWidth().clickable(onClick = onSources).padding(vertical = 12.dp)) {
                    TextMMD(text = stringResource(R.string.online_transit_credit), style = MaterialTheme.typography.labelSmall)
                    TextMMD(text = "transitous.org/sources", style = MaterialTheme.typography.labelSmall, textDecoration = TextDecoration.Underline)
                }
            }
        }
    }
}

/** One connection, a line for each part of it. A walk opens its directions on the map. */
@Composable
private fun Legs(itinerary: TransitPlan.Itinerary, style: TransitPlan.Style, modifier: Modifier, onWalk: (Int) -> Unit) {
    val lines = remember(itinerary) { TransitPlan.legs(itinerary, style) }
    val zoneNote = remember(itinerary) { TransitPlan.zoneNote(itinerary, style) }
    PagedColumn(modifier = modifier, contentPadding = LIST_PADDING, showCutRow = true) {
        item {
            TextMMD(
                text = TransitPlan.summary(itinerary, style),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            )
        }
        lines.forEachIndexed { i, line ->
            item {
                DottedRule(start = 0.dp, end = 0.dp)
                if (TransitPlan.walkable(itinerary.legs[i])) {
                    Column(Modifier.fillMaxWidth().clickable { onWalk(i) }.padding(vertical = 12.dp)) {
                        TextMMD(text = line, style = MaterialTheme.typography.bodyMedium)
                        TextMMD(text = stringResource(R.string.online_transit_walk_directions), style = MaterialTheme.typography.labelSmall)
                    }
                } else {
                    Paragraph(line)
                }
            }
        }
        if (zoneNote != null) {
            item {
                DottedRule(start = 0.dp, end = 0.dp)
                Paragraph(zoneNote)
            }
        }
    }
}

@Composable
private fun Paragraph(words: String) {
    TextMMD(text = words, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
}

/**
 * When to leave or to be there: leaving now, or a day, an hour and a minute, each moved a step at a press. No wheels: a
 * press redraws one number. The time is the phone's own.
 */
@Composable
private fun TimePicker(style: TransitPlan.Style, arriveBy: Boolean, onPick: (Instant?, Boolean) -> Unit, onDismiss: () -> Unit) {
    var arrive by remember { mutableStateOf(arriveBy) }
    val now = remember { ZonedDateTime.now(style.phoneZone) }
    val first = remember { TransitPlan.pickerStart(now) }
    var days by remember { mutableIntStateOf(if (first.toLocalDate() == now.toLocalDate()) 0 else 1) }
    var hour by remember { mutableIntStateOf(first.hour) }
    var minute by remember { mutableIntStateOf(first.minute) }

    val day = when (days) {
        0 -> stringResource(R.string.online_transit_today)
        1 -> stringResource(R.string.online_transit_tomorrow)
        else -> DateTimeFormatter.ofPattern("EEE d MMM", style.locale).format(now.toLocalDate().plusDays(days.toLong()))
    }
    val hourWords = if (style.hours24) hour.toString() else DateTimeFormatter.ofPattern("h a", style.locale).format(LocalTime.of(hour, 0))

    EInkDialog(onDismiss = onDismiss) {
        TextMMD(text = stringResource(R.string.online_transit_pick_title), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(12.dp))
        HouseButton(label = stringResource(R.string.online_transit_leave_now), onClick = { onPick(null, false) }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        HouseChoiceRow(
            listOf(stringResource(R.string.online_transit_pick_leave), stringResource(R.string.online_transit_pick_arrive)),
            selected = if (arrive) 1 else 0,
            onSelect = { arrive = it == 1 },
        )
        Spacer(Modifier.height(8.dp))
        Stepper(day, onLess = { if (days > 0) days-- }, onMore = { if (days < 6) days++ })
        Stepper(stringResource(R.string.online_transit_pick_hour, hourWords), onLess = { hour = (hour + 23) % 24 }, onMore = { hour = (hour + 1) % 24 })
        Stepper(
            stringResource(R.string.online_transit_pick_minute, String.format(style.locale, "%02d", minute)),
            onLess = { minute = (minute + 55) % 60 },
            onMore = { minute = (minute + 5) % 60 },
        )
        Spacer(Modifier.height(14.dp))
        DialogButtons(
            cancel = stringResource(R.string.cancel),
            confirm = stringResource(R.string.online_transit_pick_use),
            onCancel = onDismiss,
            onConfirm = { onPick(TransitPlan.picked(ZonedDateTime.now(style.phoneZone), days, hour, minute), arrive) },
            confirmOn = true,
        )
    }
}

@Composable
private fun Stepper(words: String, onLess: () -> Unit, onMore: () -> Unit) {
    val less = stringResource(R.string.online_transit_pick_less)
    val more = stringResource(R.string.online_transit_pick_more)
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        HouseButton(label = "−", onClick = onLess, modifier = Modifier.width(64.dp).semantics { contentDescription = less })
        TextMMD(text = words, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        HouseButton(label = "+", onClick = onMore, modifier = Modifier.width(64.dp).semantics { contentDescription = more })
    }
}
