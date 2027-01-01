package com.wanderwildwood.chizu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class TransitPlanTest {
    private val words = TransitPlan.Words(
        summary = "Leave %1\$s, arrive %2\$s (%3\$s, %4\$s)",
        minutes = "%1\$d min",
        hours = "%1\$d h %2\$d min",
        wholeHours = "%1\$d h",
        changes = { n -> if (n == 0) "no changes" else if (n == 1) "1 change" else "$n changes" },
        stops = { n -> if (n == 1) "1 stop" else "$n stops" },
        walk = "Walk %1\$s",
        walkTo = "Walk %1\$s to %2\$s",
        ride = "%1\$s from %2\$s at %3\$s to %4\$s at %5\$s (%6\$s)",
        toward = "%1\$s toward %2\$s",
        platform = "%1\$s (platform %2\$s)",
        cancelled = "Cancelled: %1\$s",
        planned = "%1\$s (planned %2\$s)",
        late = "%1\$s is %2\$s late",
        early = "%1\$s is %2\$s early",
        start = "your start",
        end = "your destination",
        zoneNote = "Times are the local time at each stop (%1\$s), not this phone's.",
        kind = { kind -> kind.name.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) } },
    )
    private val newYork = ZoneId.of("America/New_York")
    private val day = LocalDate.of(2026, 12, 16)

    private fun style(zone: ZoneId = newYork, hours24: Boolean = true, today: LocalDate = day) =
        TransitPlan.Style(words, hours24, Locale.US, zone, today)

    // Shaped like the server's answer; the stops and the line are made up. 14:06Z is 9:06 in New York in December.
    private val answer = """
        {"requestParameters":{},"debugOutput":{},
         "from":{"name":"START","lat":38.9,"lon":-77.03},"to":{"name":"END","lat":38.89,"lon":-77.02},
         "direct":[{"duration":2400,"startTime":"2026-12-16T14:00:00Z","endTime":"2026-12-16T14:40:00Z","transfers":0,"id":"d",
           "legs":[{"mode":"WALK","from":{"name":"START","lat":38.9,"lon":-77.03,"tz":"America/New_York"},
                    "to":{"name":"END","lat":38.89,"lon":-77.02,"tz":"America/New_York"},
                    "duration":2400,"startTime":"2026-12-16T14:00:00Z","endTime":"2026-12-16T14:40:00Z",
                    "legGeometry":{"points":"abc","precision":6,"length":2}}]}],
         "itineraries":[{"duration":2100,"startTime":"2026-12-16T14:06:00Z","endTime":"2026-12-16T14:41:00Z","transfers":1,"id":"a",
           "legs":[
            {"mode":"WALK","from":{"name":"START","lat":38.9,"lon":-77.03,"tz":"America/New_York"},
             "to":{"name":"Mill Lane","lat":38.901,"lon":-77.031,"tz":"America/New_York"},
             "duration":340,"startTime":"2026-12-16T14:06:00Z","endTime":"2026-12-16T14:12:00Z",
             "legGeometry":{"points":"_p~iF~ps|U","precision":6,"length":1}},
            {"mode":"BUS","from":{"name":"Mill Lane","lat":38.901,"lon":-77.031,"tz":"America/New_York","track":null},
             "to":{"name":"Quarry Road","lat":38.895,"lon":-77.025,"tz":"America/New_York"},
             "duration":1140,"startTime":"2026-12-16T14:12:00Z","endTime":"2026-12-16T14:31:00Z",
             "headsign":"Harbour","agencyName":"Ada Valley Transit","routeShortName":"52","displayName":"52","cancelled":false,
             "intermediateStops":[{"name":"a","lat":1,"lon":1},{"name":"b","lat":1,"lon":1},{"name":"c","lat":1,"lon":1},
                                  {"name":"d","lat":1,"lon":1},{"name":"e","lat":1,"lon":1},{"name":"f","lat":1,"lon":1}],
             "legGeometry":{"points":"xyz","precision":6,"length":40}},
            {"mode":"REGIONAL_RAIL","from":{"name":"Quarry Road","lat":38.895,"lon":-77.025,"tz":"America/New_York","track":"2"},
             "to":{"name":"Ferry Street","lat":38.89,"lon":-77.021,"tz":"America/New_York"},
             "duration":360,"startTime":"2026-12-16T14:33:00Z","endTime":"2026-12-16T14:39:00+00:00",
             "routeShortName":"R4","intermediateStops":[],
             "legGeometry":{"points":"q","precision":6,"length":2}},
            {"mode":"WALK","from":{"name":"Ferry Street","lat":38.89,"lon":-77.021,"tz":"America/New_York"},
             "to":{"name":"END","lat":38.89,"lon":-77.02,"tz":"America/New_York"},
             "duration":100,"startTime":"2026-12-16T14:39:00Z","endTime":"2026-12-16T14:41:00Z",
             "legGeometry":{"points":"r","precision":6,"length":2}}]}],
         "previousPageCursor":"EARLIER|1","nextPageCursor":"LATER|1797430620"}
    """.trimIndent()

    @Test
    fun theRequestNamesBothEndsAndTheTimeInUtc() {
        val leave = Instant.parse("2026-12-27T08:00:00.250Z")
        assertEquals(
            "https://api.transitous.org/api/v6/plan?fromPlace=38.90970,-77.03190&toPlace=38.89210,-77.02600&time=2026-12-27T08:00:00Z",
            TransitPlan.planUrl("", 38.9097, -77.0319, 38.8921, -77.026, leave, ""),
        )
        // A server of one's own, and the page after: the same request with the cursor added, encoded.
        assertEquals(
            "http://timetable.example:8080/api/v6/plan?fromPlace=-33.86882,151.20930&toPlace=-33.90000,151.10000&time=2026-12-27T08:00:00Z&pageCursor=LATER%7C1797430620",
            TransitPlan.planUrl("http://timetable.example:8080", -33.868821, 151.209296, -33.9, 151.1, leave, "LATER|1797430620"),
        )
        assertEquals(
            "https://api.transitous.org/api/v6/plan?fromPlace=38.90970,-77.03190&toPlace=38.89210,-77.02600&time=2026-12-27T08:00:00Z&arriveBy=true&pageCursor=EARLIER%7C1",
            TransitPlan.planUrl("", 38.9097, -77.0319, 38.8921, -77.026, leave, "EARLIER|1", arriveBy = true),
        )
    }

    @Test
    fun aLineIsReadFromItsEncoding() {
        // Google's own example, at five decimals.
        val points = TransitPlan.decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
        val expected = doubleArrayOf(38.5, -120.2, 40.7, -120.95, 43.252, -126.453)
        assertEquals(expected.size, points.size)
        expected.indices.forEach { assertEquals(expected[it], points[it], 1e-9) }
        // The same numbers at six decimals are ten times smaller.
        assertEquals(3.85, TransitPlan.decodePolyline("_p~iF~ps|U", 6)[0], 1e-9)
        // A text cut short keeps its whole points and drops the rest; nothing readable is no points.
        assertEquals(2, TransitPlan.decodePolyline("_p~iF~ps|U_ulL", 5).size)
        assertEquals(0, TransitPlan.decodePolyline("xyz", 6).size)
        assertEquals(0, TransitPlan.decodePolyline("", 6).size)
    }

    @Test
    fun theMapGetsEveryPartAndKnowsTheWalks() {
        val trip = TransitPlan.parse(answer).itineraries[0]
        val drawn = TransitPlan.drawing(trip)
        assertEquals(listOf(true, false, false, true), drawn.walks.toList())
        // None of these made-up lines has two points, so each part goes straight from stop to stop.
        assertEquals(listOf(2, 2, 2, 2), drawn.counts.toList())
        assertEquals(16, drawn.coords.size)
        assertEquals(38.901, drawn.coords[2], 1e-9) // the first walk ends at Mill Lane
        assertEquals(-77.02, drawn.coords[15], 1e-9) // and the last at the destination
    }

    @Test
    fun everyRequestSaysWhoAsks() {
        assertEquals("Atlas/0.1.21 (https://wanderthe.dev)", TransitPlan.userAgent("0.1.21"))
    }

    @Test
    fun readsTheAnswer() {
        val read = TransitPlan.parse(answer)
        assertEquals("LATER|1797430620", read.later)
        assertEquals("EARLIER|1", read.earlier)
        assertEquals(1, read.itineraries.size)
        assertEquals(1, read.direct.size)
        assertEquals(2400L, read.direct[0].seconds)
        val trip = read.itineraries[0]
        assertEquals(2100L, trip.seconds)
        assertEquals(1, trip.transfers)
        assertEquals(Instant.parse("2026-12-16T14:06:00Z"), trip.start)
        assertEquals(4, trip.legs.size)
        val bus = trip.legs[1]
        assertEquals("BUS", bus.mode)
        assertEquals("52", bus.line)
        assertEquals("Harbour", bus.headsign)
        assertEquals("Ada Valley Transit", bus.agency)
        assertEquals(6, bus.stops)
        assertEquals("Mill Lane", bus.from.name)
        assertEquals("", bus.from.track) // a null in the answer is no platform, not the word "null"
        assertEquals("America/New_York", bus.to.zone)
        assertEquals(38.895, bus.to.lat, 1e-9)
        assertEquals("xyz", bus.shape)
        assertEquals(6, bus.shapePrecision)
        val train = trip.legs[2]
        assertEquals("R4", train.line)
        assertEquals("2", train.from.track)
        assertEquals(Instant.parse("2026-12-16T14:39:00Z"), train.end) // an offset in place of Z reads the same
    }

    @Test
    fun whatTheAnswerAmountsTo() {
        assertTrue(TransitPlan.read(200, answer) is TransitPlan.Result.Found)
        val none = TransitPlan.read(200, """{"itineraries":[],"direct":[],"nextPageCursor":""}""")
        assertTrue(none is TransitPlan.Result.Found && none.answer.itineraries.isEmpty() && none.answer.later.isEmpty())
        // Not a list of connections: a page of words, an error with a good status, a leg without its times.
        assertTrue(TransitPlan.read(200, "<html>Bad gateway</html>") is TransitPlan.Result.Unreadable)
        assertTrue(TransitPlan.read(200, """{"error":"oops"}""") is TransitPlan.Result.Unreadable)
        assertTrue(TransitPlan.read(200, """{"itineraries":[{"duration":1,"legs":[]}]}""") is TransitPlan.Result.Unreadable)
        val refused = TransitPlan.read(400, """{"error":"invalid fromPlace"}""")
        assertEquals("400: invalid fromPlace", (refused as TransitPlan.Result.ServerError).what)
        assertEquals("503", (TransitPlan.read(503, "Service Unavailable") as TransitPlan.Result.ServerError).what)
    }

    @Test
    fun aModeIsNeverGuessed() {
        assertEquals(TransitPlan.Kind.BUS, TransitPlan.kind("BUS"))
        assertEquals(TransitPlan.Kind.TRAIN, TransitPlan.kind("REGIONAL_RAIL"))
        assertEquals(TransitPlan.Kind.TRAIN, TransitPlan.kind("SUBURBAN"))
        assertEquals(TransitPlan.Kind.SUBWAY, TransitPlan.kind("SUBWAY"))
        assertEquals(TransitPlan.Kind.WALK, TransitPlan.kind("WALK"))
        assertEquals(TransitPlan.Kind.OTHER, TransitPlan.kind("HOVERCRAFT"))
        assertEquals(TransitPlan.Kind.OTHER, TransitPlan.kind(""))
    }

    @Test
    fun aConnectionInWords() {
        val trip = TransitPlan.parse(answer).itineraries[0]
        assertEquals("Leave 9:06, arrive 9:41 (35 min, 1 change)", TransitPlan.summary(trip, style()))
        assertEquals("Leave 9:06 AM, arrive 9:41 AM (35 min, 1 change)", TransitPlan.summary(trip, style(hours24 = false)))
        assertEquals("Walk 6 min, Bus 52, Train R4, Walk 2 min", TransitPlan.outline(trip, style()))
        assertEquals(
            listOf(
                "Walk 6 min to Mill Lane",
                "Bus 52 toward Harbour from Mill Lane at 9:12 to Quarry Road at 9:31 (7 stops)",
                "Train R4 from Quarry Road (platform 2) at 9:33 to Ferry Street at 9:39 (1 stop)",
                "Walk 2 min to your destination",
            ),
            TransitPlan.legs(trip, style()),
        )
        assertNull(TransitPlan.zoneNote(trip, style()))
    }

    // The bus leaves 4 minutes after its time and makes one up; the train is a minute early; the last walk has no plan.
    private val running = answer
        .replace("\"headsign\":\"Harbour\"", "\"scheduledStartTime\":\"2026-12-16T14:08:00Z\",\"scheduledEndTime\":\"2026-12-16T14:28:20Z\",\"realTime\":true,\"headsign\":\"Harbour\"")
        .replace("\"routeShortName\":\"R4\"", "\"scheduledStartTime\":\"2026-12-16T14:34:00Z\",\"scheduledEndTime\":\"2026-12-16T14:39:00Z\",\"realTime\":true,\"routeShortName\":\"R4\"")

    @Test
    fun aDelayIsToldBesideThePlan() {
        val trip = TransitPlan.parse(running).itineraries[0]
        assertEquals("Bus 52 is 4 min late, Train R4 is 1 min early", TransitPlan.delays(trip, style()))
        val lines = TransitPlan.legs(trip, style())
        assertEquals("Bus 52 toward Harbour from Mill Lane at 9:12 (planned 9:08) to Quarry Road at 9:31 (planned 9:28) (7 stops)", lines[1])
        assertEquals("Train R4 from Quarry Road (platform 2) at 9:33 (planned 9:34) to Ferry Street at 9:39 (1 stop)", lines[2])
        assertEquals("Walk 2 min to your destination", lines[3])
    }

    @Test
    fun noDelayIsToldWithoutTheVehiclesOwnWord() {
        // No plan in the answer, a plan that cannot be read, or times that are the timetable's own.
        assertNull(TransitPlan.delays(TransitPlan.parse(answer).itineraries[0], style()))
        val odd = TransitPlan.parse(running.replace("2026-12-16T14:08:00Z", "soon").replace("2026-12-16T14:34:00Z", "")).itineraries[0]
        assertNull(TransitPlan.delays(odd, style()))
        val timetable = TransitPlan.parse(running.replace("\"realTime\":true", "\"realTime\":false")).itineraries[0]
        assertNull(TransitPlan.delays(timetable, style()))
        assertEquals(TransitPlan.legs(TransitPlan.parse(answer).itineraries[0], style()), TransitPlan.legs(timetable, style()))
    }

    @Test
    fun theWayIsAskedForAWalkAndNotForAFewSteps() {
        val legs = TransitPlan.parse(answer).itineraries[0].legs
        assertEquals(listOf(true, false, false, true), legs.map { TransitPlan.walkable(it) })
        val platform = TransitPlan.parse(answer.replace("\"name\":\"Mill Lane\",\"lat\":38.901,\"lon\":-77.031", "\"name\":\"Mill Lane\",\"lat\":38.9002,\"lon\":-77.03"))
        assertEquals(false, TransitPlan.walkable(platform.itineraries[0].legs[0]))
        assertEquals(1112.0, TransitPlan.meters(38.90, -77.0, 38.91, -77.0), 1.0)
        assertEquals(865.0, TransitPlan.meters(38.90, -77.00, 38.90, -77.01), 2.0)
    }

    @Test
    fun lengthsRoundUpAndPassTheHour() {
        assertEquals("1 min", TransitPlan.length(1, style()))
        assertEquals("6 min", TransitPlan.length(340, style()))
        assertEquals("59 min", TransitPlan.length(3540, style()))
        assertEquals("1 h", TransitPlan.length(3600, style()))
        assertEquals("2 h 5 min", TransitPlan.length(7441, style()))
        assertEquals("0 min", TransitPlan.length(-5, style()))
    }

    @Test
    fun timesAreTheStopsOwn() {
        val trip = TransitPlan.parse(answer).itineraries[0]
        // The phone is in Chicago, an hour behind the stops: the times stay New York's, and that is said.
        val chicago = style(zone = ZoneId.of("America/Chicago"))
        assertEquals("Leave 9:06, arrive 9:41 (35 min, 1 change)", TransitPlan.summary(trip, chicago))
        assertEquals("Times are the local time at each stop (America/New_York), not this phone's.", TransitPlan.zoneNote(trip, chicago))
        // Another name for the same clock is no difference worth saying.
        assertNull(TransitPlan.zoneNote(trip, style(zone = ZoneId.of("America/Toronto"))))

        val at = Instant.parse("2026-12-16T14:06:00Z")
        val berlin = TransitPlan.Place("Hauptbahnhof", 52.5, 13.4, "Europe/Berlin", "")
        assertEquals("15:06", TransitPlan.clock(at, berlin, style()))
        // A stop with no time zone, or one this phone does not know, is told in the phone's time.
        assertEquals("9:06", TransitPlan.clock(at, TransitPlan.Place("A", 0.0, 0.0, "", ""), style()))
        assertEquals("9:06", TransitPlan.clock(at, TransitPlan.Place("A", 0.0, 0.0, "Mars/Olympus", ""), style()))
        // Another day than today carries its weekday; just after midnight in Berlin is Thursday there.
        assertEquals("Wed 9:06", TransitPlan.clock(at, newYork, style(today = LocalDate.of(2026, 12, 15))))
        assertEquals("Thu 0:30", TransitPlan.clock(Instant.parse("2026-12-16T23:30:00Z"), berlin, style()))
        assertEquals("12:05 AM", TransitPlan.clock(Instant.parse("2026-12-16T05:05:00Z"), newYork, style(hours24 = false)))
    }

    @Test
    fun aFirstConnectionDaysAwayIsSaidWithItsDate() {
        val trips = TransitPlan.parse(answer).itineraries // the first leaves on Wednesday the 16th at 9:06
        assertEquals("Wednesday, December 16, 2026", TransitPlan.beginsLate(trips, Instant.parse("2026-12-13T22:20:00Z"), style()))
        // The last bus gone in the evening and the next one in the morning is an ordinary answer.
        assertNull(TransitPlan.beginsLate(trips, Instant.parse("2026-12-16T03:00:00Z"), style()))
        assertNull(TransitPlan.beginsLate(trips, Instant.parse("2026-12-16T14:00:00Z"), style()))
        assertNull(TransitPlan.beginsLate(emptyList(), Instant.parse("2026-12-13T22:20:00Z"), style()))
    }

    @Test
    fun aCancelledRideSaysSo() {
        val json = answer.replace("\"cancelled\":false", "\"cancelled\":true")
        val lines = TransitPlan.legs(TransitPlan.parse(json).itineraries[0], style())
        assertEquals("Cancelled: Bus 52 toward Harbour from Mill Lane at 9:12 to Quarry Road at 9:31 (7 stops)", lines[1])
    }

    @Test
    fun thePickerStartsOnAFiveMinuteMarkAndNeverPicksThePast() {
        val now = ZonedDateTime.of(2026, 12, 16, 9, 2, 30, 0, newYork)
        assertEquals(ZonedDateTime.of(2026, 12, 16, 9, 5, 0, 0, newYork), TransitPlan.pickerStart(now))
        assertEquals(ZonedDateTime.of(2026, 12, 16, 9, 5, 0, 0, newYork), TransitPlan.pickerStart(ZonedDateTime.of(2026, 12, 16, 9, 5, 0, 0, newYork)))
        assertEquals(ZonedDateTime.of(2026, 12, 16, 9, 10, 0, 0, newYork), TransitPlan.pickerStart(ZonedDateTime.of(2026, 12, 16, 9, 5, 1, 0, newYork)))
        // Five to midnight and a bit: the first mark is tomorrow's.
        assertEquals(ZonedDateTime.of(2026, 12, 17, 0, 0, 0, 0, newYork), TransitPlan.pickerStart(ZonedDateTime.of(2026, 12, 16, 23, 57, 0, 0, newYork)))

        assertEquals(Instant.parse("2026-12-16T22:15:00Z"), TransitPlan.picked(now, 0, 17, 15))
        assertEquals(Instant.parse("2026-12-17T12:00:00Z"), TransitPlan.picked(now, 1, 7, 0))
        assertEquals(now.toInstant(), TransitPlan.picked(now, 0, 8, 0))
    }
}
