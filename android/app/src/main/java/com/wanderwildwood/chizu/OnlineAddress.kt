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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wanderwildwood.chizu.ui.DarkAlertDialogBuilder
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Consumer

/**
 * An address looked up on an address server, for a house number the maps on the phone do not have.
 *
 * Nothing is sent while typing. Search shows a row "Look it up online" under an address; a press on
 * it asks once whether the typed address may be sent, and after a yes sends it: to the geocoder of
 * the US Census Bureau when the phone or the map is in the United States, to Photon (Komoot, from
 * OpenStreetMap data) anywhere else and when the first finds nothing. The Census needs a town, so for
 * "12 Mill Lane" alone Photon is asked which towns have such a street, and the Census then whether
 * the house is there. With a yes to that, Photon also gets a rough position, to put streets nearby
 * first. The Census only estimates where on its street a house stands, so with a yes to that too, the house's own
 * point is taken from Photon or the National Address Database (ExactAddress); without one the answer says it is an
 * estimate. A switch in Settings, off at first, has Photon asked while an address is typed, and the Census then for the
 * ZIP code of a house Photon has without one (ZipCode).
 * With a HERE key of the person's own in Settings, HERE is asked before all of them (HereAddress). Settings holds the switches and the address of a Photon server of one's own. What came back is kept while the app runs, so the
 * same address is not asked for twice.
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
        /** The postcode, when Photon has it or the Census gave it (ZipCode). */
        @JvmField val postcode: String = "",
    ) {
        fun at(lat: Double, lon: Double) = Found(name, lat, lon, town, house, street, false, postcode = postcode)

        fun withPostcode(name: String, postcode: String) = Found(name, lat, lon, town, house, street, estimated, here, postcode)
    }

    private const val PREFS = "atlas.online"
    private const val KEY_ON = "address.on" // Absent until the person has answered the question.
    private const val KEY_NEAR = "address.near" // Absent until the person has answered that question.
    private const val KEY_EXACT = "address.exact" // Absent until the person has answered that question.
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
    private const val MOST_OFFERED = 3
    private const val PAUSE_MS = 600L // Komoot asks for restraint with its free server, and the display is slow anyway.

    /** Where the house number comes before the street, as the maps on the phone write it (reverse_geocoder.cpp). */
    private val NUMBER_FIRST = setOf("US", "CA", "GB", "IE", "AU", "NZ")

    private val kept = HashMap<String, List<Found>>()
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic
    fun isOn(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, false)

    @JvmStatic
    fun setOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_ON, on).apply()

    private fun wasAsked(context: Context): Boolean = prefs(context).contains(KEY_ON)

    /** Whether Photon also gets a rough position, to put what is nearby first. */
    @JvmStatic
    fun isNear(context: Context): Boolean = prefs(context).getBoolean(KEY_NEAR, false)

    @JvmStatic
    fun setNear(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_NEAR, on).apply()

    /** Whether the house's own point is asked for in the United States, instead of leaving it at the estimate. */
    @JvmStatic
    fun isExact(context: Context): Boolean = prefs(context).getBoolean(KEY_EXACT, false)

    @JvmStatic
    fun setExact(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_EXACT, on).apply()

    /** Whether an address is looked up while it is typed. */
    @JvmStatic
    fun isTyping(context: Context): Boolean = prefs(context).getBoolean(KEY_TYPING, false)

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

    /** True when Search should offer the row: the words look like an address and the lookup is not switched off. */
    @JvmStatic
    fun offers(context: Context, typed: String?): Boolean =
        looksLikeAddress(typed) && (!wasAsked(context) || isOn(context))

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
            found.add(Found(parts.joinToString(", "), at.getDouble(1), at.getDouble(0), town, house, onStreet, postcode = p.optString("postcode")))
        }
        return found
    }

    /** A press on the row in Search: asks the first time, then looks [typed] up and shows what was found. */
    @JvmStatic
    fun lookUp(activity: Activity, typed: String) {
        if (isOn(activity)) {
            // A yes from before the rough position, or the exact point, was part of the question does not cover it.
            if (!prefs(activity).contains(KEY_NEAR)) return askNear(activity, typed)
            if (!prefs(activity).contains(KEY_EXACT) && server(activity).isEmpty() && hereKey(activity).isEmpty() && houseNumber(typed).isNotEmpty() && inUnitedStates(activity))
                return askExact(activity, typed)
            return fetch(activity, typed.trim())
        }
        DarkAlertDialogBuilder(activity, R.style.MwmTheme_M3_AlertDialog)
            .setTitle(R.string.online_address_ask_title)
            .setMessage(R.string.online_address_ask_body)
            .setPositiveButton(R.string.online_address_use) { _, _ ->
                setOn(activity, true)
                if (!prefs(activity).contains(KEY_NEAR)) setNear(activity, true) // The question names it; a no in Settings stands.
                if (!prefs(activity).contains(KEY_EXACT)) setExact(activity, true)
                fetch(activity, typed.trim())
            }
            .setNegativeButton(R.string.online_address_not_now, null)
            .show()
    }

    private fun askNear(activity: Activity, typed: String) {
        fun answer(near: Boolean) {
            setNear(activity, near)
            lookUp(activity, typed)
        }
        DarkAlertDialogBuilder(activity, R.style.MwmTheme_M3_AlertDialog)
            .setTitle(R.string.online_address_near_ask_title)
            .setMessage(R.string.online_address_near_ask_body)
            .setPositiveButton(R.string.online_address_near_use) { _, _ -> answer(true) }
            .setNegativeButton(R.string.online_address_near_no) { _, _ -> answer(false) }
            .show()
    }

    private fun askExact(activity: Activity, typed: String) {
        fun answer(exact: Boolean) {
            setExact(activity, exact)
            fetch(activity, typed.trim())
        }
        DarkAlertDialogBuilder(activity, R.style.MwmTheme_M3_AlertDialog)
            .setTitle(R.string.online_address_exact_ask_title)
            .setMessage(R.string.online_address_exact_ask_body)
            .setPositiveButton(R.string.online_address_exact_use) { _, _ -> answer(true) }
            .setNegativeButton(R.string.online_address_exact_no) { _, _ -> answer(false) }
            .show()
    }

    /** Where the phone was last, or else the middle of the map; null when the map shows the whole world. */
    private fun position(activity: Activity): Pair<Double, Double>? {
        val here = MwmApplication.from(activity).locationHelper.savedLocation
        if (here != null) return Pair(here.latitude, here.longitude)
        if (Framework.nativeGetDrawScale() == 0) return null
        val view = Framework.nativeGetViewport()
        return Pair(view[0], view[1])
    }

    private fun inUnitedStates(activity: Activity): Boolean {
        fun there(lat: Double, lon: Double): Boolean {
            // Empty out at sea, where no map file covers the spot: the map engine stops the app when
            // asked about a map it has no name for.
            val id = MapManager.nativeFindCountry(lat, lon)
            if (id.isNullOrEmpty()) return false
            return id == UNITED_STATES || CountryItem.fill(id).topmostParentId == UNITED_STATES
        }
        val here = MwmApplication.from(activity).locationHelper.savedLocation
        if (here != null && there(here.latitude, here.longitude)) return true
        if (Framework.nativeGetDrawScale() == 0) return false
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
        val american = own.isEmpty() && inUnitedStates(activity)
        val language = Locale.getDefault().language
        Thread {
            if (hereKey.isNotEmpty()) {
                val byHere = try {
                    houseFirst(HereAddress.parse(get(HereAddress.url(hereKey, typed, language, spot, MOST_SHOWN))), houseNumber(typed))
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
                parseCensus(get(censusUrl(typed)))
            } catch (e: Exception) {
                null
            }
            if (!found.isNullOrEmpty() && exact) {
                val photon = try {
                    parsePhoton(get(photonUrl("", typed, language, near, MOST_STREETS)))
                } catch (e: Exception) {
                    emptyList()
                }
                found = exactly(found, photon)
            }
            try {
                if (found.isNullOrEmpty()) {
                    // Null here: the Census did not answer, so there is no use in asking it again.
                    val confirmed = if (american && found != null) confirmed(typed, language, near) else emptyList()
                    val photon = try {
                        parsePhoton(get(photonUrl(own, typed, language, near, if (houseNumber(typed).isEmpty()) MOST else MOST_STREETS)))
                    } catch (e: Exception) {
                        if (confirmed.isEmpty()) throw e
                        emptyList()
                    }
                    found = together(if (exact) exactly(confirmed, photon) else confirmed, photon, houseNumber(typed))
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
        val point = try {
            ExactAddress.pick(ExactAddress.parse(get(url)), estimate.house, estimate.street, estimate.lat, estimate.lon)
        } catch (e: Exception) {
            null
        }
        return if (point == null) estimate else estimate.at(point.lat, point.lon)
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
    @Volatile private var asking: Call? = null
    private val zips = HashMap<String, String>() // By what the Census was asked, while the app runs.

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
        asking?.cancel()
        asking = null
    }

    /**
     * With the switch in Settings on, asks Photon for [typed] once the typing pauses, and gives [then] what to offer.
     * Without an answer nothing is said: the row that looks the address up is still there. [then] is called a second
     * time when the Census had a ZIP code for a house in it.
     */
    @JvmStatic
    fun suggest(activity: Activity, typed: String, then: Consumer<List<Found>>) {
        stopSuggesting()
        if (!isOn(activity) || !isTyping(activity) || !isWorthAsking(typed)) return
        val later = Runnable {
            waiting = null
            val here = if (isNear(activity)) position(activity) else null
            val key = hereKey(activity)
            val language = Locale.getDefault().language
            val own = server(activity)
            val url =
                if (key.isEmpty()) photonUrl(own, typed, language, here?.let { roughly(it.first, it.second) }.orEmpty(), MOST_STREETS)
                else HereAddress.url(key, typed, language, here?.let { roughSpot(it.first, it.second) }.orEmpty(), MOST_SHOWN)
            val call = client.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build())
            asking = call
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = Unit

                override fun onResponse(call: Call, response: Response) {
                    val found = try {
                        response.use {
                            val answer = it.body?.string().orEmpty()
                            if (!it.isSuccessful) emptyList()
                            else offered(typed, if (key.isEmpty()) parsePhoton(answer) else HereAddress.parse(answer))
                        }
                    } catch (e: Exception) {
                        emptyList()
                    }
                    fun give(places: List<Found>) = main.post {
                        if (asking === call && !activity.isFinishing && !activity.isDestroyed) then.accept(places)
                    }
                    give(found)
                    // Someone with a server of their own is not sent to the Census.
                    if (key.isNotEmpty() || own.isNotEmpty() || found.none { ZipCode.isMissing(it) }) return
                    val complete = found.map { if (asking === call && ZipCode.isMissing(it)) ZipCode.put(it, zip(it)) else it }
                    if (complete != found) give(complete)
                }
            })
        }
        waiting = later
        main.postDelayed(later, PAUSE_MS)
    }

    /** The ZIP code of [place] from the Census, or empty. An answer is kept, so that more typing does not ask again. */
    private fun zip(place: Found): String {
        val question = ZipCode.question(place)
        synchronized(zips) { zips[question] }?.let { return it }
        return try {
            ZipCode.parse(get(censusUrl(question)), place).also { synchronized(zips) { zips[question] = it } }
        } catch (e: Exception) {
            "" // Not kept: the next pause may do better.
        }
    }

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

    private fun get(url: String): String =
        client.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { answer ->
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
