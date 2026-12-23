package com.wanderwildwood.chizu

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import app.organicmaps.R
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale

/**
 * Puts what people type into the words the maps go by, before the search engine sees it: "chickfila" and "cookout"
 * for names of two or three words, "secu" for a long one, "gas near me" for a gas station. The engine compares word
 * by word and allows for misspellings, but not for these.
 *
 * The names of chains come from the name-suggestion-index (assets/search_names.txt, made by tools/search-names).
 */
object SearchWords {
    /** What to ask the engine, and how to sort what it finds. */
    class Plan(
        /** For the engine. A space at the end tells it the last word is whole. */
        @JvmField val query: String,
        /** The words a place's name should have. */
        @JvmField val name: List<String>,
        /** Where it should be, when a street or town was typed after a name: "western blvd". */
        @JvmField val near: List<String>,
        /** Another way to ask, for when nothing fits; null when there is none. */
        @JvmField val other: String?,
    )

    /** The chains: how they are typed, and their names. */
    class Names(
        val typed: Map<String, String>,
        /** Names of several words. */
        val whole: Set<String>,
        /** Names of one word; many are everyday words too, so they count only before a street. */
        val single: Set<String>,
        val parts: Map<String, Int>,
    )

    val NONE = Names(emptyMap(), emptySet(), emptySet(), emptyMap())

    private val SHORT = mapOf(
        "street" to "st", "avenue" to "ave", "road" to "rd", "drive" to "dr", "lane" to "ln", "court" to "ct",
        "circle" to "cir", "boulevard" to "blvd", "highway" to "hwy", "parkway" to "pkwy", "place" to "pl",
        "terrace" to "ter", "trail" to "trl", "square" to "sq", "mount" to "mt", "fort" to "ft", "saint" to "st",
        "north" to "n", "south" to "s", "east" to "e", "west" to "w",
    )

    /** Everyday English for a kind of place, and the kind as the maps call it. */
    private val KINDS = mapOf(
        "gas" to "gas station", "gas stations" to "gas station", "petrol" to "gas station", "petrol station" to "gas station",
        "fuel" to "gas station", "grocery" to "supermarket", "groceries" to "supermarket", "grocery store" to "supermarket",
        "grocery stores" to "supermarket", "food store" to "supermarket", "drugstore" to "pharmacy", "drug store" to "pharmacy",
        "restroom" to "toilet", "restrooms" to "toilet", "bathroom" to "toilet", "bathrooms" to "toilet",
        "public restroom" to "toilet", "cash machine" to "atm", "movie theater" to "cinema", "movies" to "cinema",
        "mechanic" to "car repair", "auto repair" to "car repair", "ev charger" to "charging station",
        "ev charging" to "charging station", "vet" to "veterinary", "place to eat" to "restaurant",
    )

    private val CUISINES = setOf(
        "american", "asian", "caribbean", "chinese", "cuban", "ethiopian", "french", "german", "greek", "indian", "italian",
        "japanese", "korean", "lebanese", "mediterranean", "mexican", "pakistani", "spanish", "thai", "turkish", "vegan",
        "vegetarian", "vietnamese",
    )
    private val MEALS = setOf("food", "restaurant", "restaurants", "place", "places", "takeout")

    // Not the ones that are words of their own, such as "in", "or", "me" and "la".
    private val STATES = mapOf(
        "az" to "arizona", "ca" to "california", "ct" to "connecticut", "fl" to "florida", "ga" to "georgia",
        "ky" to "kentucky", "md" to "maryland", "mn" to "minnesota", "nc" to "north carolina", "nh" to "new hampshire",
        "nj" to "new jersey", "nm" to "new mexico", "nv" to "nevada", "ny" to "new york", "sc" to "south carolina",
        "sd" to "south dakota", "tn" to "tennessee", "tx" to "texas", "ut" to "utah", "vt" to "vermont",
        "wa" to "washington", "wv" to "west virginia",
    )
    private val STREETS = setOf(
        "street", "st", "avenue", "ave", "road", "rd", "drive", "dr", "lane", "ln", "boulevard", "blvd", "highway", "hwy",
        "parkway", "pkwy",
    )

    private val HERE = Regex("""\s+(near( m(e)?| h(e(re?)?)?| by)?|nearby|close by|around here)\s*$""", RegexOption.IGNORE_CASE)
    private val NEAREST = Regex("""^\s*(the )?(nearest|closest)\s+""", RegexOption.IGNORE_CASE)

    @Volatile
    private var names: Names? = null

    /** The words of [text], without accents, apostrophes and other signs; as words() in tools/search-names. */
    @JvmStatic
    fun words(text: String?): List<String> =
        Normalizer.normalize(text.orEmpty(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
            .replace(Regex("['\u2019`]"), "").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    @JvmStatic
    fun read(lines: Sequence<String>): Names {
        val typed = HashMap<String, String>()
        val whole = HashSet<String>()
        val single = HashSet<String>()
        val parts = HashMap<String, Int>()
        for (line in lines) {
            if (line.startsWith("#") || '\t' !in line) continue
            val form = line.substringBefore('\t')
            val name = line.substringAfter('\t')
            if (name.isEmpty()) {
                if (' ' !in form) {
                    single += form
                    continue
                }
                whole += form
                for (part in form.split(' ')) parts.merge(part, 1, Int::plus)
            } else {
                typed[form] = name
            }
        }
        return Names(typed, whole, single, parts)
    }

    /** Reads the names of chains, once. Takes a moment: off the main thread. */
    @JvmStatic
    fun load(context: Context) {
        if (names != null) return
        names = context.assets.open("search_names.txt").bufferedReader().useLines { read(it) }
    }

    @JvmStatic
    fun plan(typed: String, language: String): Plan = plan(typed, language, names ?: NONE)

    @JvmStatic
    fun plan(typed: String, language: String, names: Names): Plan {
        val english = language == "en"
        val asked = if (english) typed.replace(HERE, " ").replace(NEAREST, "") else typed
        val words = words(asked)
        val key = words.joinToString(" ")
        if (words.isEmpty()) return Plan(typed, emptyList(), emptyList(), null)

        if (english) {
            KINDS[key]?.let { return Plan("$it ", emptyList(), emptyList(), null) }
            if (words.size == 2 && words[0] in CUISINES && words[1] in MEALS)
                return Plan(words[0] + " ", emptyList(), emptyList(), asked)
        }
        names.typed[key]?.let { return Plan("$it ", words(it), emptyList(), typed) }
        if (key in names.whole) return Plan(asked.trim() + " ", words, emptyList(), null)

        // A name with a street or a town after it.
        for (count in words.size - 1 downTo 1) {
            val near = words.drop(count)
            if (near.sumOf { it.length } < 3) continue
            val first = words.take(count).joinToString(" ")
            val name = names.typed[first] ?: first.takeIf { it in names.whole }
                ?: first.takeIf { it in names.single && near.size > 1 && near.last() in STREETS } ?: continue
            return Plan("$name ", words(name), near, asked)
        }
        // "nc museum of art": the long name of a state in a search takes the engine many seconds, and the museum is found
        // without it.
        if (words.size > 2) STATES[words.first()]?.let { state ->
            return Plan(asked.trimStart().substringAfter(' '), words(state) + words.drop(1), emptyList(), asked)
        }
        return Plan(asked, words, emptyList(), apart(words, names))
    }

    /** [words] with one that was run together taken apart, such as "char grill"; null when none can be. */
    @JvmStatic
    fun apart(words: List<String>, names: Names): String? {
        for ((at, word) in words.withIndex()) {
            val cut = (3..word.length - 3).filter { word.take(it) in names.parts && word.drop(it) in names.parts }
                .maxByOrNull { minOf(names.parts.getValue(word.take(it)), names.parts.getValue(word.drop(it))) } ?: continue
            return (words.take(at) + word.take(cut) + word.drop(cut) + words.drop(at + 1)).joinToString(" ") + " "
        }
        return null
    }

    /** Whether a place called [name] has every one of [asked]; the last may still be half typed. */
    @JvmStatic
    fun answers(name: String?, asked: List<String>): Boolean {
        val own = words(name)
        if (asked.isEmpty()) return own.isNotEmpty()
        return asked.withIndex().all { (at, word) -> own.any { it == word || (at == asked.lastIndex && it.startsWith(word)) } } ||
            own.joinToString("") == asked.joinToString("")
    }

    /** As [answers], or with one letter wrong, missing or too many in a word, which the engine lets pass. */
    @JvmStatic
    fun answersNearly(name: String?, asked: List<String>): Boolean {
        val own = words(name)
        return answers(name, asked) || asked.isNotEmpty() &&
            asked.all { word -> own.any { it == word || (word.length > 3 && isOneOff(it, word)) } }
    }

    private fun isOneOff(a: String, b: String): Boolean {
        val (short, long) = if (a.length <= b.length) a to b else b to a
        if (long.length - short.length > 1) return false
        val same = short.commonPrefixWith(long).length
        return if (short.length == long.length) short.drop(same + 1) == long.drop(same + 1) else short.drop(same) == long.drop(same + 1)
    }

    /** Whether [address] is on the street or in the town of [near]. */
    @JvmStatic
    fun isNear(address: String?, near: List<String>): Boolean {
        val own = words(address)
        return near.withIndex().all { (at, typed) ->
            val word = SHORT[typed] ?: typed
            own.any { (SHORT[it] ?: it) == word || (at == near.lastIndex && typed.length > 2 && it.startsWith(typed)) }
        }
    }

    /**
     * Whether a street or town the engine offers to complete the last word with is worth its row. For "planet fit" it
     * offers Fitzgerald Drive, which has nothing of "planet" in it. A house number is no such word.
     */
    @JvmStatic
    fun isWorthOffering(suggested: String?, typed: String): Boolean {
        val asked = words(typed).filter { word -> word.none { it.isDigit() } }
        if (asked.size < 2) return true
        val own = words(suggested)
        return asked.dropLast(1).any { word -> own.any { it == word } }
    }

    /** DuckDuckGo's map search for [typed] in [area], the region of the map such as "Raleigh, North Carolina". */
    @JvmStatic
    fun webLink(typed: String, area: String): String {
        val asked = words(typed)
        val where = if (words(area).any { it in asked }) "" else area
        return "https://duckduckgo.com/?q=" + URLEncoder.encode("${typed.trim()} $where".trim(), "UTF-8") + "&ia=maps&iaxm=maps"
    }

    /** Opens the browser for a place the maps do not have; nothing is sent before the press. */
    @JvmStatic
    fun openWeb(activity: Activity, typed: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webLink(typed, area(activity)))))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.search_web_no_browser, Toast.LENGTH_LONG).show()
        }
    }

    /** The region of the map around the phone, or around the middle of the map; empty when there is none. */
    private fun area(activity: Activity): String {
        val here = OnlineAddress.position(activity) ?: return ""
        val id = MapManager.nativeFindCountry(here.first, here.second)
        if (id.isNullOrEmpty()) return ""
        val region = CountryItem.fill(id)
        return listOf(region.name, region.directParentName).filter { !it.isNullOrEmpty() }.distinct().joinToString(", ")
    }
}
