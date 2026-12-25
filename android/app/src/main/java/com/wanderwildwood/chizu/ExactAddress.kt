package com.wanderwildwood.chizu

import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot

/**
 * The surveyed point of a house whose place is only estimated.
 *
 * The Census geocoder works out where a number falls between the two ends of its street, which is often a few
 * doors off. OpenStreetMap (through Photon) has many houses as points of their own, and so has the National Address
 * Database of the US Department of Transportation, put together from what states and counties publish. Its server
 * answers quickly only for a small area, so it is asked for the number around the estimated spot.
 */
object ExactAddress {
    /** A house in the database: its number, its street and where it stands. */
    class Point(
        @JvmField val house: String, @JvmField val street: String, @JvmField val lat: Double, @JvmField val lon: Double,
        /** Its ZIP code and, in the few places that give them, the last four digits. */
        @JvmField val zip: String = "", @JvmField val four: String = "",
    )

    private const val DATABASE =
        "https://services.arcgis.com/xOi1kZaI0eWDREZv/arcgis/rest/services/Address_Points_from_National_Address_Database_view/FeatureServer/0/query"

    /** How far from the estimate a house may stand, in metres. Farther away it is more likely another house. */
    private const val REACH = 1000

    private val TURNS = mapOf(
        "n" to "north", "s" to "south", "e" to "east", "w" to "west",
        "ne" to "northeast", "nw" to "northwest", "se" to "southeast", "sw" to "southwest",
    )
    private val KINDS = mapOf(
        "aly" to "alley", "ave" to "avenue", "av" to "avenue", "blvd" to "boulevard", "cir" to "circle", "ct" to "court",
        "cv" to "cove", "dr" to "drive", "expy" to "expressway", "hwy" to "highway", "ln" to "lane", "loop" to "loop",
        "pkwy" to "parkway", "pl" to "place", "plz" to "plaza", "rd" to "road", "sq" to "square", "st" to "street",
        "ter" to "terrace", "trl" to "trail", "tpke" to "turnpike", "way" to "way", "xing" to "crossing",
    )
    private val NUMBERS = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth")
        .mapIndexed { i, word -> word to listOf("1st", "2nd", "3rd").getOrElse(i) { "${i + 1}th" } }.toMap()

    private class Street(val name: List<String>, val turns: Set<String>, val kind: String)

    private fun read(street: String): Street {
        val words = street.lowercase(Locale.ROOT).replace(".", "").replace("'", "").replace("’", "")
            .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toMutableList()
        // The kind of street is its last word, or the last but one in "Mill Ln NW".
        val turns = LinkedHashSet<String>()
        fun turn(word: String) = TURNS[word] ?: word.takeIf { it in TURNS.values }
        while (words.size > 1 && turn(words.last()) != null) turns.add(turn(words.removeAt(words.size - 1))!!)
        var kind = ""
        if (words.size > 1) {
            val last = words.last()
            kind = KINDS[last] ?: last.takeIf { it in KINDS.values }.orEmpty()
            if (kind.isNotEmpty()) words.removeAt(words.size - 1)
        }
        while (words.size > 1 && turn(words.first()) != null) turns.add(turn(words.removeAt(0))!!)
        val name = words.mapIndexed { i, word ->
            when {
                i == 0 && word == "st" && words.size > 1 -> "saint" // "St Marys Rd"
                else -> NUMBERS[word] ?: TURNS[word] ?: word
            }
        }
        return Street(name, turns, kind)
    }

    /**
     * Whether [one] and [other] name the same street: "MILL LN" and "Mill Lane". What one of them leaves out (North,
     * Road) counts as the same; what they say differently does not, as 12 North Main and 12 South Main are two houses.
     */
    @JvmStatic
    fun sameStreet(one: String, other: String): Boolean {
        val a = read(one)
        val b = read(other)
        if (a.name.isEmpty() || a.name != b.name) return false
        if (a.turns.isNotEmpty() && b.turns.isNotEmpty() && a.turns != b.turns) return false
        return a.kind.isEmpty() || b.kind.isEmpty() || a.kind == b.kind
    }

    /** Metres between two places close to each other. */
    @JvmStatic
    fun metres(lat: Double, lon: Double, otherLat: Double, otherLon: Double): Double =
        hypot((lat - otherLat) * 110_540, (lon - otherLon) * 111_320 * cos(Math.toRadians(lat)))

    /** What to ask the database for: the points with the number [house] around the estimate; null without a number. */
    @JvmStatic
    fun url(house: String, lat: Double, lon: Double): String? {
        // "12-34" is kept there as a 34 with "12-" before it, "221b" as a 221 with a "b" after it.
        val number = Regex("\\d+").findAll(house).lastOrNull()?.value?.toIntOrNull() ?: return null
        val spot = String.format(Locale.ROOT, "%.5f,%.5f", lon, lat)
        return "$DATABASE?where=${URLEncoder.encode("Add_Number=$number", "UTF-8")}&geometry=${URLEncoder.encode(spot, "UTF-8")}" +
            "&geometryType=esriGeometryPoint&inSR=4326&distance=$REACH&units=esriSRUnit_Meter" +
            "&spatialRel=esriSpatialRelIntersects&outFields=AddNo_Full,Add_Number,StNam_Full,Zip_Code,Plus_4&outSR=4326&resultRecordCount=100&f=json"
    }

    /** The points in the database's answer. An answer that says it failed has none. */
    @JvmStatic
    fun parse(json: String): List<Point> {
        val features = JSONObject(json).optJSONArray("features") ?: return emptyList()
        val points = ArrayList<Point>()
        for (i in 0 until features.length()) {
            val feature = features.optJSONObject(i) ?: continue
            val a = feature.optJSONObject("attributes") ?: continue
            val at = feature.optJSONObject("geometry") ?: continue
            if (!at.has("x") || !at.has("y")) continue
            fun text(key: String) = if (a.isNull(key)) "" else a.optString(key).trim()
            points.add(
                Point(
                    text("AddNo_Full").ifEmpty { text("Add_Number") }, text("StNam_Full"), at.getDouble("y"), at.getDouble("x"),
                    text("Zip_Code").take(5), HouseSearch.lastFour(text("Plus_4"), text("Zip_Code").take(5)),
                ),
            )
        }
        return points
    }

    /** The point of [points] that is the house [house] on [street], the nearest to the estimate; null when none is. */
    @JvmStatic
    fun pick(points: List<Point>, house: String, street: String, lat: Double, lon: Double): Point? =
        points.filter { it.house.replace(" ", "").equals(house, true) && sameStreet(it.street, street) }
            .map { it to metres(lat, lon, it.lat, it.lon) }
            .filter { it.second <= REACH }
            .minByOrNull { it.second }?.first

    /** [name] with the last four digits of its ZIP code, when all entries of [house] in [points] have the same; else as it is. */
    @JvmStatic
    fun withFour(name: String, points: List<Point>, house: Point): String {
        if (house.zip.length != 5 || !name.endsWith(house.zip)) return name
        val same = points.filter { it.zip == house.zip && it.house.equals(house.house, true) && sameStreet(it.street, house.street) }
        return name + HouseSearch.agreed(same.map { it.four }.toSet())
    }
}
