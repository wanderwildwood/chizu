package com.wanderwildwood.chizu

import java.net.URLEncoder
import java.util.Locale
import org.json.JSONObject

/**
 * Houses in the United States, found while their address is typed: "12 mil" gives 12 Mill Lane.
 *
 * They come from the National Address Database of the US Department of Transportation, which may be used without limits.
 * It answers quickly only for an area, so it is asked for the number and the first letters of the street in a square
 * around the rough position. What else was typed, such as the town, is compared here.
 */
object HouseSearch {
    private const val DATABASE =
        "https://services.arcgis.com/xOi1kZaI0eWDREZv/arcgis/rest/services/Address_Points_from_National_Address_Database_view/FeatureServer/0/query"

    /**
     * Half the side of the squares asked for, in degrees: about 8, 22 and 50 km. The database looks through every house in
     * a square, so in a city the small one answers in seconds and the large ones may not in time. The small one still
     * has the phone in it, as the position it is drawn around is rounded to a tenth of a degree.
     */
    @JvmField val SQUARES = listOf(0.07, 0.2, 0.45)
    private const val MOST_ASKED = 100

    private val TURNS = setOf("n", "s", "e", "w", "ne", "nw", "se", "sw", "north", "south", "east", "west")
    /** First words that are written out in one place and cut short in another; the word after them is asked for. */
    private val CUT_SHORT = setOf("st", "saint", "mt", "mount", "ft", "fort")
    private val SHORT = mapOf(
        "street" to "st", "avenue" to "ave", "av" to "ave", "road" to "rd", "drive" to "dr", "lane" to "ln", "court" to "ct",
        "circle" to "cir", "boulevard" to "blvd", "highway" to "hwy", "parkway" to "pkwy", "place" to "pl", "terrace" to "ter",
        "trail" to "trl", "square" to "sq", "cove" to "cv", "alley" to "aly", "plaza" to "plz", "crossing" to "xing",
        "mount" to "mt", "fort" to "ft", "saint" to "st", "north" to "n", "south" to "s", "east" to "e", "west" to "w",
        "northeast" to "ne", "northwest" to "nw", "southeast" to "se", "southwest" to "sw",
        "first" to "1st", "second" to "2nd", "third" to "3rd", "fourth" to "4th", "fifth" to "5th", "sixth" to "6th",
        "seventh" to "7th", "eighth" to "8th", "ninth" to "9th", "tenth" to "10th",
    )
    private val KINDS = setOf(
        "st", "ave", "rd", "dr", "ln", "ct", "cir", "blvd", "hwy", "pkwy", "pl", "ter", "trl", "sq", "cv", "aly", "plz",
        "xing", "way", "loop",
    )
    private val COUNTRY = Regex(",?\\s+(usa|u\\.s\\.a\\.?|united states)\\s*$", RegexOption.IGNORE_CASE)
    /** The end of a ZIP code of nine digits, as far as it was typed. */
    private val LAST_FOUR = Regex("(?<=[\\s,])(\\d{5})-\\d{0,4}\\s*$")
    private val STATES = (
        "AL Alabama,AK Alaska,AZ Arizona,AR Arkansas,CA California,CO Colorado,CT Connecticut,DE Delaware," +
            "DC District of Columbia,FL Florida,GA Georgia,HI Hawaii,ID Idaho,IL Illinois,IN Indiana,IA Iowa,KS Kansas," +
            "KY Kentucky,LA Louisiana,ME Maine,MD Maryland,MA Massachusetts,MI Michigan,MN Minnesota,MS Mississippi," +
            "MO Missouri,MT Montana,NE Nebraska,NV Nevada,NH New Hampshire,NJ New Jersey,NM New Mexico,NY New York," +
            "NC North Carolina,ND North Dakota,OH Ohio,OK Oklahoma,OR Oregon,PA Pennsylvania,PR Puerto Rico," +
            "RI Rhode Island,SC South Carolina,SD South Dakota,TN Tennessee,TX Texas,UT Utah,VT Vermont,VA Virginia," +
            "WA Washington,WV West Virginia,WI Wisconsin,WY Wyoming"
        ).split(",").associate { it.substringBefore(' ') to it.substringAfter(' ') }

    /** An address as far as it was typed. */
    class Asked(val house: String, val words: List<String>)

    /** What was typed without the country and the last four digits of a ZIP code, which most houses here do not have. */
    private fun bare(typed: String) = withoutFour(typed.trim().replace(COUNTRY, ""))

    private fun short(word: String) = SHORT[word] ?: word

    /** The number and the words after it; null when [typed] does not start with a number and some letters of a street. */
    @JvmStatic
    fun read(typed: String): Asked? {
        val house = OnlineAddress.houseNumber(typed)
        if (house.isEmpty()) return null
        val words = SearchWords.words(bare(typed).removePrefix(house))
        return if (condition(house, words) == null) null else Asked(house, words)
    }

    /** What the database is asked: the number, and how the name of the street begins. */
    private fun condition(house: String, words: List<String>): String? {
        val number = Regex("\\d+").findAll(house).lastOrNull()?.value?.toIntOrNull() ?: return null
        var at = 0
        if (words.size > 1 && words[0] in TURNS && short(words[1]) !in KINDS) at = 1
        val first = words.getOrNull(at) ?: return null
        val next = words.getOrNull(at + 1)
        val like = when {
            first in CUT_SHORT -> if (next != null && next.length >= 3) "%$next%" else return null
            short(first) != first && short(first)[0].isDigit() -> return "Add_Number=$number AND (St_Name LIKE '$first%' OR St_Name LIKE '${short(first)}%')"
            first.length >= 3 || (next != null && first.isNotEmpty()) -> "$first%"
            else -> return null
        }
        return "Add_Number=$number AND St_Name LIKE '$like'" // Letters and digits only: SearchWords.words left no quote in it.
    }

    /** The question for the square of [half] degrees around the rough position; the longitude is widened to make it square. */
    @JvmStatic
    fun url(asked: Asked, lat: Double, lon: Double, half: Double): String? {
        val where = condition(asked.house, asked.words) ?: return null
        val wide = half / Math.cos(Math.toRadians(lat)).coerceAtLeast(0.2)
        val square = String.format(Locale.ROOT, "%.2f,%.2f,%.2f,%.2f", lon - wide, lat - half, lon + wide, lat + half)
        fun encode(text: String) = URLEncoder.encode(text, "UTF-8")
        return "$DATABASE?where=${encode(where)}&geometry=${encode(square)}&geometryType=esriGeometryEnvelope&inSR=4326" +
            "&spatialRel=esriSpatialRelIntersects&outFields=AddNo_Full,Add_Number,StNam_Full,Post_City,Inc_Muni,State,Zip_Code,Plus_4" +
            "&outSR=4326&resultRecordCount=$MOST_ASKED&f=json"
    }

    /** The houses in the database's answer that fit [asked], the nearest first. An answer that says it failed has none. */
    @JvmStatic
    fun parse(json: String, asked: Asked, lat: Double, lon: Double): List<OnlineAddress.Found> {
        val features = JSONObject(json).optJSONArray("features") ?: return emptyList()
        val found = ArrayList<OnlineAddress.Found>()
        val ends = HashMap<String, MutableSet<String>>()
        for (i in 0 until features.length()) {
            val feature = features.optJSONObject(i) ?: continue
            val a = feature.optJSONObject("attributes") ?: continue
            val at = feature.optJSONObject("geometry") ?: continue
            fun text(key: String) = if (a.isNull(key)) "" else a.optString(key).trim()
            val house = text("AddNo_Full").ifEmpty { text("Add_Number") }
            val street = OnlineAddress.tidyCapitals(text("StNam_Full"))
            if (street.isEmpty() || !at.has("x") || !at.has("y") || !house.replace(" ", "").equals(asked.house, true)) continue
            val town = listOf(text("Post_City"), text("Inc_Muni"))
                .firstOrNull { it.isNotEmpty() && !it.startsWith("Uninc", true) && !it.equals("Not stated", true) }.orEmpty()
            val state = text("State").uppercase(Locale.ROOT)
            val zip = text("Zip_Code").take(5).takeIf { z -> z.length == 5 && z.all { it.isDigit() } }.orEmpty()
            if (!fits(asked.words, "$street $town ${text("Inc_Muni")} $state ${STATES[state].orEmpty()} $zip")) continue
            val city = OnlineAddress.tidyCapitals(town)
            val end = listOf(state, zip).filter { it.isNotEmpty() }.joinToString(" ")
            val name = listOf("$house $street", city, end).filter { it.isNotEmpty() }.joinToString(", ")
            val where = if (city.isEmpty() || state.isEmpty()) "" else "$city, $state"
            found.add(OnlineAddress.Found(name, at.getDouble("y"), at.getDouble("x"), where, house, street))
            if (zip.isNotEmpty()) ends.getOrPut(name) { HashSet() }.add(lastFour(text("Plus_4"), zip))
        }
        return nearestFirst(found, lat, lon).distinctBy { it.name }.map { it.named(it.name + agreed(ends[it.name].orEmpty())) }
    }

    /**
     * The last four digits of the nine of a ZIP code as the database has them, which is in few places; empty when it does
     * not. Some places fill in the end of [zip] itself, 5810 for 45810, which means nothing.
     */
    @JvmStatic
    fun lastFour(text: String, zip: String): String =
        text.takeIf { t -> t.length == 4 && t.all { it in '0'..'9' } && t != "0000" && t != zip.drop(1) }.orEmpty()

    /** "-1234" when all the entries of a house have the same last four; the flats of one building may have their own. */
    @JvmStatic
    fun agreed(ends: Set<String>): String = ends.singleOrNull()?.takeIf { it.isNotEmpty() }?.let { "-$it" }.orEmpty()

    /** An address without the last four digits of its ZIP code, by which the same house is known. */
    @JvmStatic
    fun withoutFour(name: String): String = name.replace(LAST_FOUR, "$1")

    @JvmStatic
    fun nearestFirst(found: List<OnlineAddress.Found>, lat: Double, lon: Double): List<OnlineAddress.Found> =
        found.sortedBy { ExactAddress.metres(lat, lon, it.lat, it.lon) }

    /** Whether [address] has every one of [words]; the last may still be half typed. */
    private fun fits(words: List<String>, address: String): Boolean {
        val own = SearchWords.words(address)
        return words.withIndex().all { (at, word) ->
            own.any { short(it) == short(word) || (at == words.lastIndex && it.startsWith(word)) }
        }
    }

    /** Whether a town or ZIP code was typed after the street, without which the Census finds nothing. */
    @JvmStatic
    fun hasTown(typed: String): Boolean {
        val house = OnlineAddress.houseNumber(typed)
        if (house.isEmpty()) return false
        val rest = bare(typed).removePrefix(house).trimStart(' ', ',')
        if (',' in rest) return rest.substringAfter(',').count { it.isLetterOrDigit() } >= 3
        val words = SearchWords.words(rest)
        if (words.size > 1 && words.last().length == 5 && words.last().all { it.isDigit() }) return true
        val kind = words.withIndex().indexOfFirst { (at, word) -> at > 0 && short(word) in KINDS }
        return kind > 0 && words.drop(kind + 1).sumOf { it.length } >= 3
    }

    /** Whether [typed] is a house whose town is followed by a state, "12 Mill Ln, Ada, OH" or "... Ohio 45810": it is American wherever the phone is. */
    @JvmStatic
    fun namesState(typed: String): Boolean {
        if (!hasTown(typed)) return false
        var words = SearchWords.words(bare(typed))
        if (words.last().length == 5 && words.last().all { it.isDigit() }) words = words.dropLast(1)
        return STATES.any { (code, name) ->
            val named = name.lowercase(Locale.ROOT).split(' ')
            words.lastOrNull() == code.lowercase(Locale.ROOT) || words.takeLast(named.size) == named
        }
    }

    /** What the Census found, written like the houses here: "OH 45810", not "OH, 45810". */
    @JvmStatic
    fun fromCensus(place: OnlineAddress.Found): OnlineAddress.Found {
        val end = Regex(", ([^,]+), ([A-Z]{2}), (\\d{5})$").find(place.name) ?: return place
        val (city, state, zip) = end.destructured
        return OnlineAddress.Found(
            place.name.substring(0, end.range.first) + ", $city, $state $zip", place.lat, place.lon, "$city, $state",
            place.house, place.street, place.estimated,
        )
    }

    /** [surveyed] and those of [estimates] that are about another house, at most [most]. */
    @JvmStatic
    fun together(surveyed: List<OnlineAddress.Found>, estimates: List<OnlineAddress.Found>, most: Int): List<OnlineAddress.Found> {
        val others = estimates.filter { e ->
            surveyed.none {
                it.house.equals(e.house, true) && ExactAddress.sameStreet(it.street, e.street) &&
                    ExactAddress.metres(it.lat, it.lon, e.lat, e.lon) < 1000
            }
        }
        // The Census answers only a town that was typed, so what it alone has is what was asked for.
        return (others + surveyed).distinctBy { withoutFour(it.name) }.take(most)
    }
}
