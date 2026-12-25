package com.wanderwildwood.chizu

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.FeatureId
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.search.SearchActivity
import app.organicmaps.util.Utils
import com.wanderwildwood.chizu.ui.DarkAlertDialogBuilder
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Consumer

/**
 * An address or a place looked up online, for what the maps on the phone do not have.
 *
 * While an address in the United States is typed, the National Address Database (HouseSearch) and, once a town is typed,
 * the geocoder of the US Census Bureau are asked at each pause. Both are open to any use. Photon (Komoot, from
 * OpenStreetMap data) is a free server whose owner asks for very occasional use, so it is asked only on a press.
 *
 * That press is on the row "Look it up online" in Search. In the United States an address goes to the Census and the
 * National Address Database first, and to Photon only when they do not have it; places by name and addresses anywhere
 * else go to Photon. The Census only estimates where on its street a house stands, so the house's own point is taken
 * from the National Address Database or Photon (ExactAddress); without one the answer says it is an estimate.
 *
 * With a HERE key of the person's own in Settings, HERE is asked before all of them (HereAddress), and with a Photon
 * server of one's own only that one is asked, both also while typing. Settings holds a switch for each of these. What
 * came back from a press is kept while the app runs, so the same address is not asked for twice.
 */
object OnlineAddress {
    class Found(
        @JvmField val name: String,
        @JvmField val lat: Double,
        @JvmField val lon: Double,
        /** "Ada, Ohio" for a place in the United States whose town is known, else empty. */
        @JvmField val town: String = "",
        /** The house number, empty for a street or a whole place. */
        @JvmField val house: String = "",
        /** The street alone, when it is known. */
        @JvmField val street: String = "",
        /** Whether the spot is worked out from the numbers along the street, so that it may be a few doors off. */
        @JvmField val estimated: Boolean = false,
        /** Whether HERE found it, which has to be said where it is shown. */
        @JvmField val here: Boolean = false,
    ) {
        fun at(lat: Double, lon: Double) = Found(name, lat, lon, town, house, street, false)

        fun named(name: String) = Found(name, lat, lon, town, house, street, estimated, here)
    }

    private const val PREFS = "atlas.online"
    private const val KEY_ON = "address.on" // Each of these is on until the person switches it off.
    private const val KEY_NEAR = "address.near"
    private const val KEY_EXACT = "address.exact"
    private const val KEY_TYPING = "address.typing"
    private const val KEY_HERE = "address.here"
    private const val KEY_SERVER = "address.server"
    private const val CENSUS = "https://geocoding.geo.census.gov/geocoder/locations/onelineaddress"
    const val PHOTON = "https://photon.komoot.io/api"
    private const val USER_AGENT = "Atlas (com.wanderwildwood.chizu; https://github.com/wanderwildwood/chizu)"
    private const val UNITED_STATES = "United States of America"
    private const val MOST = 3
    private const val MOST_STREETS = 10
    private const val MOST_TOWNS = 6
    private const val MOST_SHOWN = 5
    private const val MOST_NAMED = 10
    private const val MOST_OFFERED = 4
    private const val PAUSE_MS = 600L // Not at every letter: the servers are shared, and the display is slow anyway.

    /** Where the house number comes before the street, as the maps on the phone write it (reverse_geocoder.cpp). */
    private val NUMBER_FIRST = setOf("US", "CA", "GB", "IE", "AU", "NZ")

    private val kept = HashMap<String, List<Found>>()
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    }

    /** While typing nobody waits for an answer, and typing on ends the question, so a slow server gets longer. */
    private val patient by lazy { client.newBuilder().readTimeout(30, TimeUnit.SECONDS).build() }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic
    fun isOn(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, true)

    @JvmStatic
    fun setOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_ON, on).apply()

    /** Whether Photon also gets a rough position, to put what is nearby first. */
    @JvmStatic
    fun isNear(context: Context): Boolean = prefs(context).getBoolean(KEY_NEAR, true)

    @JvmStatic
    fun setNear(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_NEAR, on).apply()

    /** Whether the house's own point is asked for in the United States, instead of leaving it at the estimate. */
    @JvmStatic
    fun isExact(context: Context): Boolean = prefs(context).getBoolean(KEY_EXACT, true)

    @JvmStatic
    fun setExact(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_EXACT, on).apply()

    /**
     * Whether an address is looked up while it is typed. With a HERE key it is off until it is switched on, as each
     * pause then counts toward what the key may ask.
     */
    @JvmStatic
    fun isTyping(context: Context): Boolean = prefs(context).getBoolean(KEY_TYPING, hereKey(context).isEmpty())

    @JvmStatic
    fun setTyping(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_TYPING, on).apply()

    /** The person's own HERE key; empty when HERE is not used. */
    @JvmStatic
    fun hereKey(context: Context): String = prefs(context).getString(KEY_HERE, "").orEmpty()

    @JvmStatic
    fun setHereKey(context: Context, key: String) {
        val clean = HereAddress.cleanKey(key)
        prefs(context).edit().apply { if (clean.isEmpty()) remove(KEY_HERE) else putString(KEY_HERE, clean) }.apply()
        synchronized(kept) { kept.clear() }
    }

    /** The address of a Photon server of one's own; empty means the default servers. */
    @JvmStatic
    fun server(context: Context): String = prefs(context).getString(KEY_SERVER, "").orEmpty()

    @JvmStatic
    fun setServer(context: Context, address: String) {
        val clean = OnlineRoutes.cleanServer(address)
        prefs(context).edit().apply { if (clean.isEmpty()) remove(KEY_SERVER) else putString(KEY_SERVER, clean) }.apply()
    }

    /** True when Search should offer the row: for an address or a name, unless the lookup is switched off. */
    @JvmStatic
    fun offers(context: Context, typed: String?): Boolean = isOn(context) && isAskable(typed)

    /** An address, or a name of at least three letters. A kind of place, such as "gas station", is no name. */
    @JvmStatic
    fun isAskable(typed: String?): Boolean =
        looksLikeAddress(typed) || (typed.orEmpty().count { it.isLetter() } >= 3 && !SearchWords.isKind(typed.orEmpty()))

    /** An address has a number in it and a word beside it: "12 Mill Lane", "Hauptstraße 5", not "cafe" or "95928". */
    @JvmStatic
    fun looksLikeAddress(typed: String?): Boolean {
        val words = typed?.trim().orEmpty().split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
        if (words.size < 2) return false
        return words.any { w -> w.any { it.isDigit() } } && words.any { w -> w.count { it.isLetter() } >= 2 }
    }

    @JvmStatic
    fun censusUrl(typed: String): String =
        "$CENSUS?address=${encode(typed)}&benchmark=Public_AR_Current&format=json"

    @JvmStatic
    @JvmOverloads
    fun photonUrl(server: String, typed: String, language: String, near: String = "", most: Int = MOST): String {
        // Photon answers in these languages only; any other gets the names as they are written locally.
        val lang = if (language in setOf("en", "de", "fr")) "&lang=$language" else ""
        return "${server.ifEmpty { PHOTON }}?q=${encode(typed)}&limit=$most$lang$near"
    }

    /** The rough position as Photon takes it: one decimal, so a square about 11 km high. */
    @JvmStatic
    fun roughly(lat: Double, lon: Double): String = String.format(Locale.ROOT, "&lat=%.1f&lon=%.1f", lat, lon)

    /** The same rough position as HERE takes it. */
    @JvmStatic
    fun roughSpot(lat: Double, lon: Double): String = String.format(Locale.ROOT, "%.1f,%.1f", lat, lon)

    /** The house number [typed] starts with ("12", "221b", "12-34"), or empty. */
    @JvmStatic
    fun houseNumber(typed: String): String =
        Regex("^(\\d+[A-Za-z]?(?:-\\d+)?)[\\s,]+\\S").find(typed.trim())?.groupValues?.get(1).orEmpty()

    /** The street of [address] when it starts with a house number: "12 Mill Lane, Ada" and "12, Mill Lane" give "Mill Lane". */
    @JvmStatic
    fun street(address: String): String {
        val house = houseNumber(address)
        return if (house.isEmpty()) "" else address.trim().removePrefix(house).trimStart(' ', ',').substringBefore(',').trim()
    }

    /** What to ask the Census for: the number and street of [typed] in each town of [places], the nearest first. */
    @JvmStatic
    fun inTowns(typed: String, places: List<Found>): List<String> {
        val house = houseNumber(typed)
        val street = street(typed)
        if (house.isEmpty() || street.isEmpty()) return emptyList()
        return places.map { it.town }.filter { it.isNotEmpty() }.distinct().take(MOST_TOWNS).map { "$house $street, $it" }
    }

    /**
     * The houses the Census confirmed, then what Photon found. A street or house of Photon's in a town with a
     * confirmed house is left out: the confirmed one says the same and better. Houses of the number typed come
     * before streets: with a ZIP code typed as well, Photon puts the streets of that ZIP code first.
     */
    @JvmStatic
    fun together(confirmed: List<Found>, photon: List<Found>, house: String): List<Found> {
        val towns = confirmed.map { it.town }.toSet()
        val rest = photon.filter { it.town !in towns || (it.house.isNotEmpty() && !it.house.equals(house, true)) }
        return (confirmed + houseFirst(rest, house)).distinctBy { it.name }.take(MOST_SHOWN)
    }

    private fun encode(text: String) = URLEncoder.encode(text.trim(), "UTF-8")

    /** The matches in the Census geocoder's answer. */
    @JvmStatic
    @JvmOverloads
    fun parseCensus(json: String, town: String = ""): List<Found> {
        val matches = JSONObject(json).optJSONObject("result")?.optJSONArray("addressMatches") ?: return emptyList()
        val found = ArrayList<Found>()
        for (i in 0 until minOf(matches.length(), MOST)) {
            val match = matches.optJSONObject(i) ?: continue
            val at = match.optJSONObject("coordinates") ?: continue
            val name = tidyCapitals(match.optString("matchedAddress").trim())
            if (name.isEmpty() || !at.has("x") || !at.has("y")) continue
            found.add(Found(name, at.getDouble("y"), at.getDouble("x"), town, houseNumber(name), street(name), estimated = true))
        }
        return found
    }

    /**
     * "12 MILL LN NW, ADA, DC, 20233" as "12 Mill Ln NW, Ada, DC, 20233": the Census writes in capitals. The state
     * (the third part) and compass points keep theirs.
     */
    @JvmStatic
    fun tidyCapitals(address: String): String =
        address.split(", ").mapIndexed { part, text ->
            if (part == 2 && text.length == 2) text
            else text.split(" ").joinToString(" ") { word ->
                if (word in setOf("NE", "NW", "SE", "SW") || word.any { it.isLowerCase() }) word
                else word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
            }
        }.joinToString(", ")

    /** The places in a Photon answer (GeoJSON), each named by what it is and where. */
    @JvmStatic
    fun parsePhoton(json: String): List<Found> {
        val features = JSONObject(json).optJSONArray("features") ?: return emptyList()
        val found = ArrayList<Found>()
        for (i in 0 until features.length()) { // As many as were asked for.
            val feature = features.optJSONObject(i) ?: continue
            val at = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            val p = feature.optJSONObject("properties") ?: continue
            val house = p.optString("housenumber")
            val numberFirst = p.optString("countrycode") in NUMBER_FIRST
            val street = (if (numberFirst) listOf(house, p.optString("street")) else listOf(p.optString("street"), house))
                .filter { it.isNotEmpty() }.joinToString(" ")
            val where = if (numberFirst) listOf("city", "state", "postcode", "country") else listOf("postcode", "city", "state", "country")
            val parts = (listOf(p.optString("name"), street) + where.map { p.optString(it) })
                .filter { it.isNotEmpty() }.distinct()
            if (parts.isEmpty() || at.length() < 2) continue
            val city = p.optString("city")
            val state = p.optString("state")
            val town = if (p.optString("countrycode") == "US" && city.isNotEmpty() && state.isNotEmpty()) "$city, $state" else ""
            // A street has its name as the name; a house has it as the street.
            val onStreet = p.optString("street").ifEmpty { if (p.optString("type") == "street") p.optString("name") else "" }
            found.add(Found(parts.joinToString(", "), at.getDouble(1), at.getDouble(0), town, house, onStreet))
        }
        return found
    }

    /** A press on the row in Search: looks [typed] up and shows what was found. */
    @JvmStatic
    fun lookUp(activity: Activity, typed: String) = fetch(activity, typed.trim())

    /**
     * Where the phone was last while the map shows that spot, or else the middle of the map, as the search in the maps on
     * the phone has it; with the whole world on the screen the phone's spot, or null without one.
     */
    private fun position(activity: Activity): Pair<Double, Double>? {
        val here = MwmApplication.from(activity).locationHelper.savedLocation?.let { Pair(it.latitude, it.longitude) }
        if (Framework.nativeGetDrawScale() == 0) return here
        val view = Framework.nativeGetViewport()
        val screen = activity.window.decorView
        if (here != null && isOnScreen(view, screen.width, screen.height, here.first, here.second)) return here
        return Pair(view[0], view[1])
    }

    /** Whether a spot is on a screen of [wide] by [high] pixels that shows [view], as Framework.nativeGetViewport gives it. */
    @JvmStatic
    fun isOnScreen(view: DoubleArray, wide: Int, high: Int, lat: Double, lon: Double): Boolean {
        fun north(degrees: Double) = Math.toDegrees(Math.log(Math.tan(Math.PI / 4 + Math.toRadians(degrees) / 2)))
        val east = Math.IEEEremainder(lon - view[1], 360.0) / view[2]
        val up = (north(lat) - north(view[0])) / view[2]
        val turn = Math.toRadians(view[3]) // The bearing that points up the screen.
        val x = east * Math.cos(turn) - up * Math.sin(turn)
        val y = east * Math.sin(turn) + up * Math.cos(turn)
        return Math.abs(x) <= wide / 2.0 && Math.abs(y) <= high / 2.0
    }

    /** Whether [typed] is looked for in the United States: it says so itself, or the phone or the map is there. */
    private fun inUnitedStates(activity: Activity, typed: String): Boolean {
        if (HouseSearch.namesState(typed)) return true
        fun there(lat: Double, lon: Double): Boolean {
            // Empty out at sea, where no map file covers the spot: the map engine stops the app when
            // asked about a map it has no name for.
            val id = MapManager.nativeFindCountry(lat, lon)
            if (id.isNullOrEmpty()) return false
            return id == UNITED_STATES || CountryItem.fill(id).topmostParentId == UNITED_STATES
        }
        val here = MwmApplication.from(activity).locationHelper.savedLocation
        if (here != null && there(here.latitude, here.longitude)) return true
        // Nothing to go by but the whole world: the country the phone is set to.
        if (Framework.nativeGetDrawScale() == 0) return here == null && Locale.getDefault().country == "US"
        val view = Framework.nativeGetViewport()
        return there(view[0], view[1])
    }

    private fun fetch(activity: Activity, typed: String) {
        val own = server(activity)
        val here = if (isNear(activity)) position(activity) else null
        val near = here?.let { roughly(it.first, it.second) }.orEmpty()
        val spot = here?.let { roughSpot(it.first, it.second) }.orEmpty()
        val hereKey = hereKey(activity)
        val exact = isExact(activity)
        val key = "$typed\n$own$near\n$exact"
        synchronized(kept) { kept[key] }?.let { return show(activity, typed, it) }
        val isAddress = looksLikeAddress(typed)
        val american = isAddress && own.isEmpty() && inUnitedStates(activity, typed)
        val language = Locale.getDefault().language
        Thread {
            if (hereKey.isNotEmpty()) {
                val byHere = try {
                    houseFirst(HereAddress.parse(get(hereUrl(hereKey, typed, language, spot))), houseNumber(typed))
                } catch (e: Refused) {
                    // Said, not passed over: without a word the person would take the free servers' answer for HERE's.
                    val words = when (e.code) {
                        401, 403 -> R.string.online_address_here_refused
                        429 -> R.string.online_address_here_limit
                        else -> 0
                    }
                    if (words != 0) {
                        main.post { if (!activity.isFinishing && !activity.isDestroyed) say(activity, words) }
                        return@Thread
                    }
                    emptyList()
                } catch (e: Exception) {
                    emptyList()
                }
                if (HereAddress.isEnough(typed, byHere)) {
                    main.post {
                        if (activity.isFinishing || activity.isDestroyed) return@post
                        synchronized(kept) { kept[key] = byHere }
                        show(activity, typed, byHere)
                    }
                    return@Thread
                }
            }
            var found: List<Found>? = null
            // The Census out of reach, or its answer unreadable, is as if it found nothing: Photon is asked.
            if (american) found = try {
                parseCensus(get(censusUrl(typed))).map { HouseSearch.fromCensus(it) }
            } catch (e: Exception) {
                null
            }
            if (!found.isNullOrEmpty() && exact) {
                found = exactly(found, emptyList())
                if (found.any { it.estimated }) {
                    val photon = try {
                        parsePhoton(get(photonUrl("", typed, language, near, MOST_STREETS)))
                    } catch (e: Exception) {
                        emptyList()
                    }
                    found = found.map { surveyed(it, photon) ?: it }
                }
            }
            // The house without its town: the ones nearby.
            if (american && found.isNullOrEmpty() && here != null) found = nearby(typed, here).take(MOST_SHOWN)
            val most = if (!isAddress) MOST_NAMED else if (houseNumber(typed).isEmpty()) MOST else MOST_STREETS
            try {
                if (found.isNullOrEmpty()) {
                    val confirmed = if (american) confirmed(typed, language, near) else emptyList()
                    val photon = try {
                        parsePhoton(get(photonUrl(own, if (isAddress) typed else SearchWords.asName(typed, language), language, near, most)))
                    } catch (e: Exception) {
                        if (confirmed.isEmpty()) throw e
                        emptyList()
                    }
                    found = if (isAddress) together(if (exact) exactly(confirmed, photon) else confirmed, photon, houseNumber(typed))
                    else photon.distinctBy { it.name }
                }
            } catch (e: Exception) {
                // No answer, or one that cannot be read: said below.
                found = null
            }
            val result = found
            Handler(Looper.getMainLooper()).post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                if (result == null) return@post say(activity, R.string.online_address_failed)
                synchronized(kept) { kept[key] = result }
                show(activity, typed, result)
            }
        }.start()
    }

    /** The house among [photon] that [estimate] is about, the nearest to the estimated spot; null when it is not there. */
    @JvmStatic
    fun surveyed(estimate: Found, photon: List<Found>): Found? =
        ExactAddress.pick(
            photon.filter { it.house.isNotEmpty() }.map { ExactAddress.Point(it.house, it.street, it.lat, it.lon) },
            estimate.house, estimate.street, estimate.lat, estimate.lon,
        )?.let { estimate.at(it.lat, it.lon) }

    /** [estimate] moved to the house's own point, from what Photon sent or else the National Address Database; itself without one. */
    private fun exactly(estimate: Found, photon: List<Found>): Found {
        surveyed(estimate, photon)?.let { return it }
        val url = ExactAddress.url(estimate.house, estimate.lat, estimate.lon) ?: return estimate
        val points = try {
            ExactAddress.parse(get(url))
        } catch (e: Exception) {
            return estimate
        }
        val point = ExactAddress.pick(points, estimate.house, estimate.street, estimate.lat, estimate.lon) ?: return estimate
        return estimate.at(point.lat, point.lon).named(ExactAddress.withFour(estimate.name, points, point))
    }

    /** All of [estimates] at once, as each may take a question of its own. */
    private fun exactly(estimates: List<Found>, photon: List<Found>): List<Found> {
        if (estimates.isEmpty()) return estimates
        val pool = Executors.newFixedThreadPool(3)
        try {
            return estimates.map { pool.submit(Callable { exactly(it, photon) }) }.map { it.get() }
        } finally {
            pool.shutdown()
        }
    }

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var waiting: Runnable? = null
    private var round: Round? = null

    /** What is asked at one pause in the typing; it is over once more is typed. */
    private class Round {
        private val calls = ArrayList<Call>()
        @Volatile var isOver = false
            private set

        @Synchronized
        fun add(call: Call) {
            if (isOver) call.cancel() else calls.add(call)
        }

        @Synchronized
        fun end() {
            isOver = true
            calls.forEach { it.cancel() }
        }
    }

    /** [places] in their order, but for the houses of the number [house], which come first. */
    @JvmStatic
    fun houseFirst(places: List<Found>, house: String): List<Found> =
        if (house.isEmpty()) places else places.sortedBy { !it.house.equals(house, true) }

    /** Whether [typed] may be looked up as it stands: an address with at least three letters of its street. */
    @JvmStatic
    fun isWorthAsking(typed: String): Boolean = looksLikeAddress(typed) && typed.count { it.isLetter() } >= 3

    /**
     * What to offer for [typed] from Photon's answer: the houses of that number, then the streets. A house of another
     * number is not what was typed.
     */
    @JvmStatic
    fun offered(typed: String, photon: List<Found>): List<Found> {
        val house = houseNumber(typed)
        val fitting = if (house.isEmpty()) photon else photon.filter { it.house.isEmpty() || it.house.equals(house, true) }
        return fitting.sortedBy { it.house.isEmpty() }.distinctBy { it.name }.take(MOST_OFFERED)
    }

    /** Stops what [suggest] is about to ask or is asking. */
    @JvmStatic
    fun stopSuggesting() {
        waiting?.let { main.removeCallbacks(it) }
        waiting = null
        round?.end()
        round = null
    }

    /**
     * Unless the switch in Settings is off, looks [typed] up once the typing pauses, and gives [then] what to offer: again
     * each time there is more. Without an answer nothing is said: the row that looks it up on a press is still there.
     */
    @JvmStatic
    fun suggest(activity: Activity, typed: String, then: Consumer<List<Found>>) {
        stopSuggesting()
        if (!isOn(activity) || !isTyping(activity)) return
        val key = hereKey(activity)
        val own = server(activity)
        if (if (key.isEmpty()) !isWorthAsking(typed) else !isAskable(typed)) return
        val later = Runnable {
            waiting = null
            val here = if (isNear(activity)) position(activity) else null
            val asked = Round()
            round = asked
            val give = { places: List<Found> ->
                main.post { if (!asked.isOver && !activity.isFinishing && !activity.isDestroyed) then.accept(places) }
                Unit
            }
            if (key.isEmpty() && own.isEmpty()) {
                if (inUnitedStates(activity, typed)) offerHouses(asked, typed, here, isExact(activity), give)
                return@Runnable
            }
            val language = Locale.getDefault().language
            Thread {
                try {
                    val found =
                        if (key.isNotEmpty()) HereAddress.parse(get(hereUrl(key, typed, language, here?.let { roughSpot(it.first, it.second) }.orEmpty()), asked))
                        else parsePhoton(get(photonUrl(own, typed, language, here?.let { roughly(it.first, it.second) }.orEmpty(), MOST_STREETS), asked))
                    give(offered(typed, found))
                } catch (e: Exception) {
                    // Nothing to offer.
                }
            }.start()
        }
        waiting = later
        main.postDelayed(later, PAUSE_MS)
    }

    /** Asks for the houses near [here] in each square, and the Census when a town was typed, all at once. */
    private fun offerHouses(round: Round, typed: String, here: Pair<Double, Double>?, exact: Boolean, give: (List<Found>) -> Unit) {
        var surveyed = emptyList<Found>()
        var estimates = emptyList<Found>()
        var given = emptyList<String>()
        val lock = Any()
        fun tell(change: () -> Unit) = synchronized(lock) {
            change()
            val offer = HouseSearch.together(surveyed, estimates, MOST_OFFERED)
            val names = offer.map { it.name + it.estimated }
            if (names != given) {
                given = names
                give(offer)
            }
        }
        fun ask(question: () -> Unit) = Thread {
            try {
                question()
            } catch (e: Exception) {
                // The others may still answer.
            }
        }.start()
        val asked = HouseSearch.read(typed)
        if (asked != null && here != null) for (half in HouseSearch.SQUARES) ask {
            val found = inSquare(asked, here, half, round)
            tell { surveyed = HouseSearch.nearestFirst(surveyed + found, here.first, here.second).distinctBy { HouseSearch.withoutFour(it.name) } }
        }
        if (HouseSearch.hasTown(typed)) ask {
            val found = parseCensus(get(censusUrl(typed), round)).map { HouseSearch.fromCensus(it) }
            tell { estimates = found }
            if (exact && found.isNotEmpty()) exactly(found, emptyList()).let { tell { estimates = it } }
        }
    }

    /** The houses of [asked] in the square of [half] degrees around the rough position [here]. */
    private fun inSquare(asked: HouseSearch.Asked, here: Pair<Double, Double>, half: Double, round: Round? = null): List<Found> {
        // Rounded to about 11 km, as it is for Photon.
        val lat = Math.round(here.first * 10) / 10.0
        val lon = Math.round(here.second * 10) / 10.0
        val url = HouseSearch.url(asked, lat, lon, half) ?: return emptyList()
        return HouseSearch.parse(get(url, round), asked, here.first, here.second)
    }

    /** The houses [typed] may mean around [here]: those close by, or else those farther out. */
    private fun nearby(typed: String, here: Pair<Double, Double>): List<Found> {
        val asked = HouseSearch.read(typed) ?: return emptyList()
        for (half in HouseSearch.SQUARES) {
            val found = try {
                inSquare(asked, here, half)
            } catch (e: Exception) {
                emptyList()
            }
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    /** An address is geocoded; a name needs HERE's search for places, which wants a position. */
    private fun hereUrl(key: String, typed: String, language: String, spot: String): String =
        if (looksLikeAddress(typed) || spot.isEmpty()) HereAddress.url(key, typed, language, spot, MOST_SHOWN)
        else HereAddress.placesUrl(key, typed, language, spot, MOST_NAMED)

    /** A press on a suggestion: a house is shown; for a street with a number typed, the house is looked up there. */
    @JvmStatic
    fun choose(activity: Activity, typed: String, place: Found) {
        val house = houseNumber(typed)
        if (house.isNotEmpty() && place.house.isEmpty() && place.street.isNotEmpty() && place.town.isNotEmpty())
            return lookUp(activity, "$house ${place.street}, ${place.town}")
        open(activity, place)
    }

    /**
     * The house in each town that has such a street, as the Census knows it. Photon is asked for the street without
     * its number: with it, houses of that number far away crowd out the street nearby.
     */
    private fun confirmed(typed: String, language: String, near: String): List<Found> {
        val house = houseNumber(typed)
        if (house.isEmpty()) return emptyList()
        val street = typed.trim().removePrefix(house).trimStart(' ', ',') // With the town, if one was typed.
        val places = try {
            parsePhoton(get(photonUrl("", street, language, near, MOST_STREETS)))
        } catch (e: Exception) {
            return emptyList()
        }
        val asked = inTowns(typed, places)
        if (asked.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(3)
        try {
            return asked.map { address ->
                pool.submit(Callable {
                    try {
                        parseCensus(get(censusUrl(address)), address.substringAfter(", ")).filter { it.house.equals(house, true) }
                    } catch (e: Exception) {
                        emptyList()
                    }
                })
            }.flatMap { it.get() }
        } finally {
            pool.shutdown()
        }
    }

    /** An answer that is a refusal. The address asked is left out of it, as it may hold a key. */
    private class Refused(val code: Int) : IOException("HTTP $code")

    private fun get(url: String, round: Round? = null): String =
        (if (round == null) client else patient).newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).also { round?.add(it) }.execute().use { answer ->
            if (!answer.isSuccessful) throw Refused(answer.code)
            answer.body?.string().orEmpty()
        }

    /** [place] as a row: its name, and a line that says so when its spot is an estimate. */
    @JvmStatic
    fun label(context: Context, place: Found): String =
        if (place.estimated) context.getString(R.string.online_address_estimated, place.name) else place.name

    private fun show(activity: Activity, typed: String, found: List<Found>) {
        if (found.isEmpty()) return say(activity, R.string.online_address_none)
        DarkAlertDialogBuilder(activity, R.style.MwmTheme_M3_AlertDialog)
            .setTitle(if (found.any { it.here }) R.string.online_address_found_here else R.string.online_address_found)
            .setItems(found.map { label(activity, it) }.toTypedArray()) { _, which -> open(activity, found[which]) }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun say(activity: Activity, words: Int) {
        DarkAlertDialogBuilder(activity, R.style.MwmTheme_M3_AlertDialog)
            .setMessage(words)
            .setPositiveButton(R.string.close, null)
            .show()
    }

    private val HOUSE = Regex("\\d+\\S*\\s+\\S.*|.*\\S\\s+\\d+\\S{0,3}")

    /**
     * The title of a place's card in two: "12 Mill Lane" and "Ada, OH 45810" for an address, as three lines of the large
     * letters cut the ZIP code off; any other title whole, with nothing after it.
     */
    @JvmStatic
    fun titleLines(title: String): Array<String> {
        val street = title.substringBefore(',').trim()
        val rest = title.substringAfter(',', "").trim()
        return if (rest.isNotEmpty() && HOUSE.matches(street)) arrayOf(street, rest) else arrayOf(title, "")
    }

    /** The link that shows [place] on the map under its own name, the way a map link from another app does. */
    @JvmStatic
    fun link(place: Found): String =
        String.format(Locale.ROOT, "cm://map?v=1&ll=%.6f,%.6f&n=%s&z=17", place.lat, place.lon, encode(place.name).replace("+", "%20"))

    /** Shows [place] on the map, or makes it the point of a route when search was opened to pick one. */
    private fun open(activity: Activity, place: Found) {
        val routes = RoutingController.get()
        if (routes.isWaitingPoiPick) {
            routes.onPoiSelected(
                MapObject.createMapObject(FeatureId.EMPTY, MapObject.SEARCH, place.name, "", place.lat, place.lon))
            if (activity is SearchActivity) Utils.navigateToParent(activity)
            return
        }
        val link = link(place)
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(activity.packageName))
        } catch (e: ActivityNotFoundException) {
            say(activity, R.string.online_address_failed)
        }
    }
}
