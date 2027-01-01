package com.wanderwildwood.chizu

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Public transport connections as a timetable server (MOTIS, which Transitous runs) answers them:
 * the address that asks, the reading of the answer, and the words a connection is told in.
 *
 * Nothing here touches the network or the phone, so all of it is checked by unit tests. The asking
 * is [OnlineTransit]'s.
 */
object TransitPlan {
    const val SERVER = "https://api.transitous.org"
    private const val PATH = "/api/v6/plan"

    /** A stop, or one end of the trip. [zone] is the stop's own time zone, empty when the server named none. */
    class Place(
        @JvmField val name: String,
        @JvmField val lat: Double,
        @JvmField val lon: Double,
        @JvmField val zone: String,
        @JvmField val track: String,
    )

    /**
     * One part of a connection: a walk, or a ride on one vehicle. [stops] counts the stops passed
     * between boarding and getting off. [shape] is the line on the map (Google's polyline
     * encoding at [shapePrecision] decimals), kept for drawing.
     */
    class Leg(
        @JvmField val mode: String,
        @JvmField val from: Place,
        @JvmField val to: Place,
        @JvmField val start: Instant,
        @JvmField val end: Instant,
        @JvmField val seconds: Long,
        @JvmField val line: String,
        @JvmField val headsign: String,
        @JvmField val agency: String,
        @JvmField val stops: Int,
        @JvmField val cancelled: Boolean,
        @JvmField val shape: String,
        @JvmField val shapePrecision: Int,
        /** What the timetable says; [start] and [end] are what is expected now. */
        @JvmField val plannedStart: Instant = start,
        @JvmField val plannedEnd: Instant = end,
        /** True when the expected times come from the vehicle itself, not only from the timetable. */
        @JvmField val live: Boolean = false,
    )

    class Itinerary(
        @JvmField val seconds: Long,
        @JvmField val start: Instant,
        @JvmField val end: Instant,
        @JvmField val transfers: Int,
        @JvmField val legs: List<Leg>,
    )

    /** [direct] is the way without any vehicle (on foot); [later] and [earlier] ask for the connections after and before these, empty for none. */
    class Answer(
        @JvmField val itineraries: List<Itinerary>,
        @JvmField val direct: List<Itinerary>,
        @JvmField val later: String,
        @JvmField val earlier: String,
    )

    enum class Kind { WALK, BUS, COACH, TRAM, SUBWAY, TRAIN, FERRY, FLIGHT, FUNICULAR, CABLE, OTHER }

    /** What a leg's mode is to the person travelling. A mode this does not know is [Kind.OTHER], never a guess. */
    @JvmStatic
    fun kind(mode: String): Kind = when (mode) {
        "WALK" -> Kind.WALK
        "BUS" -> Kind.BUS
        "COACH" -> Kind.COACH
        "TRAM" -> Kind.TRAM
        "SUBWAY", "METRO" -> Kind.SUBWAY
        "RAIL", "HIGHSPEED_RAIL", "LONG_DISTANCE", "NIGHT_RAIL", "REGIONAL_FAST_RAIL", "REGIONAL_RAIL", "SUBURBAN" -> Kind.TRAIN
        "FERRY" -> Kind.FERRY
        "AIRPLANE" -> Kind.FLIGHT
        "FUNICULAR" -> Kind.FUNICULAR
        "AERIAL_LIFT", "AREAL_LIFT", "CABLE_CAR" -> Kind.CABLE
        else -> Kind.OTHER
    }

    /** Who is asking, as Transitous requires of every request: the app, its version and where to reach its maker. */
    @JvmStatic
    fun userAgent(version: String): String = "Atlas/$version (https://wanderthe.dev)"

    /**
     * The address that asks [server] (empty: Transitous) for connections leaving at [time] or after,
     * or with [arriveBy] for those there by then.
     * Positions go out to five decimals, about a metre. [cursor] is [Answer.later] or [Answer.earlier]
     * of the answer before, for the connections after or before it; the rest of the request then stays as it was.
     */
    @JvmStatic
    fun planUrl(server: String, fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, time: Instant, cursor: String, arriveBy: Boolean = false): String {
        val at = DateTimeFormatter.ISO_INSTANT.format(time.truncatedTo(ChronoUnit.SECONDS))
        val places = String.format(Locale.ROOT, "fromPlace=%.5f,%.5f&toPlace=%.5f,%.5f", fromLat, fromLon, toLat, toLon)
        val page = if (cursor.isEmpty()) "" else "&pageCursor=" + URLEncoder.encode(cursor, "UTF-8")
        return "${server.ifEmpty { SERVER }}$PATH?$places&time=$at${if (arriveBy) "&arriveBy=true" else ""}$page"
    }

    /** How a request ended. Only [Found] is an answer; each of the others is said in its own words. */
    sealed class Result {
        class Found(@JvmField val answer: Answer) : Result()

        /** The phone had no network, so nothing was sent. */
        object NoNetwork : Result()

        /** Sent, and no answer came back. */
        object Unreachable : Result()

        /** The server answered with an error; [what] is its status and, when it gave one, its message. */
        class ServerError(@JvmField val what: String) : Result()

        /** An answer came that is not a list of connections. */
        object Unreadable : Result()
    }

    /** What the server's answer amounts to: its HTTP status [code] and its [body]. */
    @JvmStatic
    fun read(code: Int, body: String): Result {
        if (code !in 200..299) {
            val message = errorIn(body)
            return Result.ServerError(if (message.isEmpty()) code.toString() else "$code: $message")
        }
        return try {
            Result.Found(parse(body))
        } catch (e: Exception) {
            Result.Unreadable
        }
    }

    /** The message in the server's answer when it is an error, empty when it has none. */
    @JvmStatic
    fun errorIn(json: String): String = try {
        text(JSONObject(json), "error")
    } catch (e: Exception) {
        ""
    }

    /** Reads the server's answer. Throws when it is not an answer to a connection request. */
    @JvmStatic
    fun parse(json: String): Answer {
        val root = JSONObject(json)
        val found = root.optJSONArray("itineraries") ?: throw IllegalArgumentException("no itineraries in the answer")
        return Answer(itineraries(found), itineraries(root.optJSONArray("direct")), text(root, "nextPageCursor"), text(root, "previousPageCursor"))
    }

    private fun itineraries(list: JSONArray?): List<Itinerary> {
        if (list == null) return emptyList()
        val all = ArrayList<Itinerary>()
        for (i in 0 until list.length()) {
            val trip = list.getJSONObject(i)
            val legs = trip.getJSONArray("legs")
            all.add(
                Itinerary(
                    trip.getLong("duration"),
                    instant(trip.getString("startTime")),
                    instant(trip.getString("endTime")),
                    trip.optInt("transfers", 0),
                    (0 until legs.length()).map { n -> leg(legs.getJSONObject(n)) },
                )
            )
        }
        return all
    }

    private fun leg(o: JSONObject): Leg {
        val shape = o.optJSONObject("legGeometry")
        // The name on the vehicle: the server's own choice first, then the line's number, then its name.
        val line = listOf("displayName", "routeShortName", "tripShortName", "routeLongName").map { text(o, it) }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val start = instant(o.getString("startTime"))
        val end = instant(o.getString("endTime"))
        return Leg(
            o.getString("mode"),
            place(o.getJSONObject("from")),
            place(o.getJSONObject("to")),
            start,
            end,
            o.getLong("duration"),
            line,
            text(o, "headsign"),
            text(o, "agencyName"),
            o.optJSONArray("intermediateStops")?.length() ?: 0,
            o.optBoolean("cancelled", false),
            if (shape == null) "" else text(shape, "points"),
            shape?.optInt("precision", 6) ?: 6,
            planned(o, "scheduledStartTime", start),
            planned(o, "scheduledEndTime", end),
            o.optBoolean("realTime", false),
        )
    }

    private fun place(o: JSONObject) = Place(text(o, "name"), o.getDouble("lat"), o.getDouble("lon"), text(o, "tz"), text(o, "track"))

    // Android's optString gives the word "null" for a null in the answer.
    private fun text(o: JSONObject, key: String): String = if (o.isNull(key)) "" else o.optString(key).trim()

    // The timetable's own time, or [expected] where the server gave none that can be read: no delay is then told.
    private fun planned(o: JSONObject, key: String, expected: Instant): Instant = try {
        text(o, key).let { if (it.isEmpty()) expected else instant(it) }
    } catch (e: Exception) {
        expected
    }

    private fun instant(text: String): Instant = OffsetDateTime.parse(text).toInstant()

    /**
     * The words, and how this phone tells a time. [changes] and [stops] say a count in words
     * ("1 change", "7 stops"); the others are templates filled in order.
     */
    class Words(
        @JvmField val summary: String, // Leave %1$s, arrive %2$s (%3$s, %4$s)
        @JvmField val minutes: String, // %1$d min
        @JvmField val hours: String, // %1$d h %2$d min
        @JvmField val wholeHours: String, // %1$d h
        @JvmField val changes: (Int) -> String,
        @JvmField val stops: (Int) -> String,
        @JvmField val walk: String, // Walk %1$s
        @JvmField val walkTo: String, // Walk %1$s to %2$s
        @JvmField val ride: String, // %1$s from %2$s at %3$s to %4$s at %5$s (%6$s)
        @JvmField val toward: String, // %1$s toward %2$s
        @JvmField val platform: String, // %1$s (platform %2$s)
        @JvmField val cancelled: String, // Cancelled: %1$s
        @JvmField val planned: String, // %1$s (planned %2$s)
        @JvmField val late: String, // %1$s is %2$s late
        @JvmField val early: String, // %1$s is %2$s early
        @JvmField val start: String, // your start
        @JvmField val end: String, // your destination
        @JvmField val zoneNote: String, // Times are the local time at each stop (%1$s).
        @JvmField val kind: (Kind) -> String,
    )

    /** [today] is the date on the phone: a time on another day is told with its weekday. */
    class Style(
        @JvmField val words: Words,
        @JvmField val hours24: Boolean,
        @JvmField val locale: Locale,
        @JvmField val phoneZone: ZoneId,
        @JvmField val today: LocalDate,
    )

    private fun fill(style: Style, template: String, vararg parts: Any): String = String.format(style.locale, template, *parts)

    /** The stop's own time zone, or the phone's where the server named none it knows. */
    @JvmStatic
    fun zoneOf(place: Place, phoneZone: ZoneId): ZoneId = try {
        if (place.zone.isEmpty()) phoneZone else ZoneId.of(place.zone)
    } catch (e: Exception) {
        phoneZone
    }

    /** [at] as a clock at [place] reads it: "9:06", "9:06 AM", and "Wed 9:06" on another day than today. */
    @JvmStatic
    fun clock(at: Instant, place: Place, style: Style): String = clock(at, zoneOf(place, style.phoneZone), style)

    @JvmStatic
    fun clock(at: Instant, zone: ZoneId, style: Style): String {
        val there = at.atZone(zone)
        val time = DateTimeFormatter.ofPattern(if (style.hours24) "H:mm" else "h:mm a", style.locale).format(there)
        if (there.toLocalDate() == style.today) return time
        return DateTimeFormatter.ofPattern("EEE", style.locale).format(there) + " " + time
    }

    // A wait this long is not a wait for the next bus: the last one in the evening to the first in the morning is shorter.
    private const val GAP_HOURS = 12L

    /**
     * The day the first of [trips] leaves, when that is long after [asked]; null when they begin soon
     * enough or there are none. A server without an area's timetable for the coming days answers with
     * the first day it does have, and that must be said: the times alone look like a wrong clock.
     */
    @JvmStatic
    fun beginsLate(trips: List<Itinerary>, asked: Instant, style: Style): String? {
        val first = trips.minByOrNull { it.start } ?: return null
        if (ChronoUnit.HOURS.between(asked, first.start) < GAP_HOURS) return null
        val zone = first.legs.firstOrNull()?.let { zoneOf(it.from, style.phoneZone) } ?: style.phoneZone
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(style.locale).format(first.start.atZone(zone))
    }

    /** "35 min", "1 h 5 min", "2 h". Seconds round up: a connection is never told shorter than it is. */
    @JvmStatic
    fun length(seconds: Long, style: Style): String {
        val minutes = (maxOf(seconds, 0L) + 59) / 60
        return when {
            minutes < 60 -> fill(style, style.words.minutes, minutes)
            minutes % 60 == 0L -> fill(style, style.words.wholeHours, minutes / 60)
            else -> fill(style, style.words.hours, minutes / 60, minutes % 60)
        }
    }

    /** "Leave 9:06, arrive 9:41 (35 min, 1 change)". */
    @JvmStatic
    fun summary(trip: Itinerary, style: Style): String {
        val leave = trip.legs.firstOrNull()?.let { clock(trip.start, it.from, style) } ?: clock(trip.start, style.phoneZone, style)
        val arrive = trip.legs.lastOrNull()?.let { clock(trip.end, it.to, style) } ?: clock(trip.end, style.phoneZone, style)
        return fill(style, style.words.summary, leave, arrive, length(trip.seconds, style), style.words.changes(trip.transfers))
    }

    /** The parts of a connection in a few words, for its row in the list: "Walk 6 min, Bus 52, Walk 3 min". */
    @JvmStatic
    fun outline(trip: Itinerary, style: Style): String = trip.legs.joinToString(", ") { leg ->
        if (kind(leg.mode) == Kind.WALK) fill(style, style.words.walk, length(leg.seconds, style)) else vehicle(leg, style)
    }

    private fun vehicle(leg: Leg, style: Style): String = (style.words.kind(kind(leg.mode)) + " " + leg.line).trim()

    /**
     * What is known to run late or early, for the connection's row in the list: "Bus 52 is 4 min late".
     * Told from the clock times shown, where the vehicle boards; null when nothing is.
     */
    @JvmStatic
    fun delays(trip: Itinerary, style: Style): String? = trip.legs.filter { it.live && !it.cancelled && kind(it.mode) != Kind.WALK }
        .mapNotNull { leg ->
            val late = ChronoUnit.MINUTES.between(leg.plannedStart.truncatedTo(ChronoUnit.MINUTES), leg.start.truncatedTo(ChronoUnit.MINUTES))
            when {
                late > 0 -> fill(style, style.words.late, vehicle(leg, style), length(late * 60, style))
                late < 0 -> fill(style, style.words.early, vehicle(leg, style), length(-late * 60, style))
                else -> null
            }
        }.joinToString(", ").ifEmpty { null }

    // The time expected, and beside it the timetable's where the two differ.
    private fun told(expected: Instant, planned: Instant, live: Boolean, place: Place, style: Style): String {
        val now = clock(expected, place, style)
        val before = clock(planned, place, style)
        return if (!live || now == before) now else fill(style, style.words.planned, now, before)
    }

    // A walk shorter than this is a change of platform or of the side of the street.
    private const val SHORT_WALK_METERS = 60.0

    /** True for a walk long enough to ask the map the way: not a ride, and not a few steps between platforms. */
    @JvmStatic
    fun walkable(leg: Leg): Boolean = kind(leg.mode) == Kind.WALK && meters(leg.from.lat, leg.from.lon, leg.to.lat, leg.to.lon) >= SHORT_WALK_METERS

    /** How far apart two points are, in a straight line. */
    @JvmStatic
    fun meters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val north = Math.toRadians(lat2 - lat1)
        val east = Math.toRadians(lon2 - lon1) * Math.cos(Math.toRadians((lat1 + lat2) / 2))
        return Math.hypot(north, east) * 6371000.0
    }

    /** One line for each part: "Walk 6 min to Mill Lane", "Bus 52 from Mill Lane at 9:12 to Quarry Road at 9:31 (7 stops)". */
    @JvmStatic
    fun legs(trip: Itinerary, style: Style): List<String> = trip.legs.mapIndexed { i, leg ->
        val words = style.words
        // The two ends of the trip are points, not stops; the server calls them START and END.
        val from = if (i == 0 && leg.from.name == "START") words.start else leg.from.name
        val to = if (i == trip.legs.lastIndex && leg.to.name == "END") words.end else leg.to.name
        if (kind(leg.mode) == Kind.WALK) {
            val time = length(leg.seconds, style)
            return@mapIndexed if (to.isEmpty()) fill(style, words.walk, time) else fill(style, words.walkTo, time, to)
        }
        var name = vehicle(leg, style)
        if (leg.headsign.isNotEmpty()) name = fill(style, words.toward, name, leg.headsign)
        val board = if (leg.from.track.isEmpty()) from else fill(style, words.platform, from, leg.from.track)
        val ride = fill(style, words.ride, name, board, told(leg.start, leg.plannedStart, leg.live, leg.from, style), to, told(leg.end, leg.plannedEnd, leg.live, leg.to, style), words.stops(leg.stops + 1))
        if (leg.cancelled) fill(style, words.cancelled, ride) else ride
    }

    /**
     * Said under a connection whose stops keep another time than the phone does, naming their
     * time zones; null when every time shown is also the phone's time.
     */
    @JvmStatic
    fun zoneNote(trip: Itinerary, style: Style): String? {
        val other = LinkedHashSet<String>()
        for (leg in trip.legs) {
            for ((place, at) in listOf(leg.from to leg.start, leg.to to leg.end)) {
                val zone = zoneOf(place, style.phoneZone)
                if (zone.rules.getOffset(at) != style.phoneZone.rules.getOffset(at)) other.add(zone.id)
            }
        }
        return if (other.isEmpty()) null else fill(style, style.words.zoneNote, other.joinToString(", "))
    }

    /**
     * A line in Google's polyline encoding, as latitude, longitude pairs; [precision] is its number
     * of decimals (MOTIS sends 6 or 7, Google's own maps 5). A text cut short ends at its last whole point.
     */
    @JvmStatic
    fun decodePolyline(encoded: String, precision: Int): DoubleArray {
        val factor = Math.pow(10.0, precision.toDouble())
        val out = ArrayList<Double>()
        var i = 0
        var lat = 0L
        var lon = 0L
        while (i < encoded.length) {
            val dLat = nextValue(encoded, i) ?: break
            val dLon = nextValue(encoded, dLat.second) ?: break
            i = dLon.second
            lat += dLat.first
            lon += dLon.first
            out.add(lat / factor)
            out.add(lon / factor)
        }
        return out.toDoubleArray()
    }

    // One signed number of the encoding and where the next starts; null when the text ends inside it.
    private fun nextValue(text: String, from: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var i = from
        while (i < text.length) {
            val b = text[i++].code - 63
            result = result or ((b and 0x1f).toLong() shl shift)
            shift += 5
            if (b < 0x20) return Pair(if (result and 1L != 0L) (result shr 1).inv() else result shr 1, i)
        }
        return null
    }

    /**
     * What the map draws for a connection: [coords] holds every part's points in turn as latitude,
     * longitude pairs, [counts] the number of points in each part, [walks] which parts are on foot.
     */
    class Drawing(@JvmField val coords: DoubleArray, @JvmField val counts: IntArray, @JvmField val walks: BooleanArray)

    /** Each part of [trip] as the server drew it, or straight from stop to stop when it sent no line. */
    @JvmStatic
    fun drawing(trip: Itinerary): Drawing {
        val parts = trip.legs.map { leg ->
            val shape = if (leg.shape.isEmpty()) DoubleArray(0) else decodePolyline(leg.shape, leg.shapePrecision)
            if (shape.size >= 4) shape else doubleArrayOf(leg.from.lat, leg.from.lon, leg.to.lat, leg.to.lon)
        }
        return Drawing(
            parts.fold(DoubleArray(0)) { all, part -> all + part },
            IntArray(parts.size) { parts[it].size / 2 },
            BooleanArray(trip.legs.size) { kind(trip.legs[it].mode) == Kind.WALK },
        )
    }

    /** Where the time picker opens: the next five-minute mark at or after [now]. */
    @JvmStatic
    fun pickerStart(now: ZonedDateTime): ZonedDateTime {
        val minute = now.truncatedTo(ChronoUnit.MINUTES)
        val over = minute.minute % 5
        return if (over == 0 && minute == now) minute else minute.plusMinutes((5 - over).toLong())
    }

    /**
     * The moment picked: [days] after today, at [hour]:[minute] by the phone's clock. A time
     * already past is now.
     */
    @JvmStatic
    fun picked(now: ZonedDateTime, days: Int, hour: Int, minute: Int): Instant {
        val at = now.toLocalDate().plusDays(days.toLong()).atTime(hour, minute).atZone(now.zone).toInstant()
        return if (at.isBefore(now.toInstant())) now.toInstant() else at
    }
}
