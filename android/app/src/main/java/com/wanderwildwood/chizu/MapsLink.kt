package com.wanderwildwood.chizu

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * What a piece of shared text says about a place: a Google Maps link, a geo: link, or plain words.
 *
 * Only reads text. A long Google Maps link carries its place in the address itself, so nothing is
 * asked of Google for one; a short link (maps.app.goo.gl) says nothing until it is looked up, which
 * SharedPlace does after asking.
 */
object MapsLink {
    sealed interface Found

    /** A spot, under the name the link gives it, if any. */
    data class Spot(val lat: Double, val lon: Double, val name: String?) : Found

    /** A name or an address to search for, near [lat], [lon] when the link says where the map was. */
    data class Words(val words: String, val lat: Double?, val lon: Double?) : Found

    /** A short link: the place is known only to Google. Always https. */
    data class Short(val url: String) : Found

    /** A geo: link, which the map engine reads by itself. */
    data class Geo(val uri: String) : Found

    private const val MOST_WORDS = 200
    private const val NUMBER = """[+-]?[0-9]{1,3}(?:\.[0-9]+)?"""
    private val LINK = Regex("""(?:https?://|geo:)[^\s<>"]+""", RegexOption.IGNORE_CASE)
    private val WEB = Regex("""^https?://([^/?#:@]+)(?::[0-9]+)?([^?#]*)(?:\?([^#]*))?""", RegexOption.IGNORE_CASE)
    private val GOOGLE = Regex("""^(www\.|maps\.)?google\.(?:[a-z]{2,3}|com?\.[a-z]{2})$""")
    private val PIN = Regex("""!3d(-?[0-9]+(?:\.[0-9]+)?)!4d(-?[0-9]+(?:\.[0-9]+)?)""")
    private val VIEW = Regex("""/@($NUMBER),($NUMBER)""")
    private val STRAY_PERCENT = Regex("""%(?![0-9a-fA-F]{2})""")
    private val PAIR = Regex("""^(?:loc:)?\s*($NUMBER)\s*,\s*($NUMBER)\s*(?:\((.*)\))?$""")

    /** What [text] says about a place, or null when it holds links and none of them names one. */
    @JvmStatic
    fun read(text: String): Found? {
        val links = LINK.findAll(text).map { it.value }.toList()
        for (link in links) {
            if (link.startsWith("geo:", ignoreCase = true)) return Geo("geo:" + link.substring(4))
            readWeb(link.trimEnd('.', ',', ';', ':', '!', '?', ')', '\''))?.let { return it }
        }
        if (links.isNotEmpty()) return null
        val words = text.trim().replace(Regex("""\s+"""), " ")
        if (words.isEmpty() || words.length > MOST_WORDS) return null
        return spot(words) ?: Words(words, null, null)
    }

    /** What one web address says about a place; null for anything that is not a Google Maps link. */
    @JvmStatic
    fun readWeb(url: String): Found? {
        val parts = WEB.find(url) ?: return null
        val host = parts.groupValues[1].lowercase(Locale.ROOT)
        val path = parts.groupValues[2]
        if ((host == "maps.app.goo.gl" && path.length > 1) || (host == "goo.gl" && path.startsWith("/maps/")))
            return Short("https://$host$path")
        val google = GOOGLE.find(host) ?: return null
        val inMaps = path == "/maps" || path.startsWith("/maps/")
        if (google.groupValues[1] != "maps." && !inMaps) return null

        val params = params(parts.groupValues[3])
        val steps = path.split('/').filter { it.isNotEmpty() }.dropWhile { it == "maps" }
        val named = when (steps.firstOrNull()) {
            "place", "search" -> steps.getOrNull(1)?.takeIf(::isName)
            // Directions: the last stop is where they lead.
            "dir" -> steps.drop(1).lastOrNull(::isName)
            else -> null
        }?.let(::decode)
        val asked = listOf("q", "query", "destination", "daddr").firstNotNullOfOrNull { params[it] }
        val title = (named ?: asked)?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("place_id:") }

        if (steps.firstOrNull() != "dir") {
            PIN.findAll(path).lastOrNull()?.let { pin ->
                spot(pin.groupValues[1], pin.groupValues[2], title?.takeIf(::isWords))?.let { return it }
            }
        }
        title?.let(::spot)?.let { return it }
        // Where the map was looking, which is near the place but not on it.
        val view = VIEW.find(path)?.let { spot(it.groupValues[1], it.groupValues[2], null) }
            ?: listOf("ll", "center", "viewpoint").firstNotNullOfOrNull { key -> params[key]?.let(::spot) }
        if (title != null && isWords(title)) return Words(title, view?.lat, view?.lon)
        return view
    }

    /** The link inside Atlas that shows [found]; null for a short link, which has to be looked up first. */
    @JvmStatic
    fun atlasLink(found: Found): String? = when (found) {
        is Spot -> "cm://map?v=1&ll=${pair(found.lat, found.lon)}" + (found.name?.let { "&n=${encode(it)}" } ?: "") + "&z=17"
        is Words -> "cm://search?query=${encode(found.words)}" +
            (if (found.lat != null && found.lon != null) "&cll=${pair(found.lat, found.lon)}" else "")
        is Geo -> found.uri
        is Short -> null
    }

    private fun isName(step: String) = !step.startsWith("@") && !step.startsWith("data=")

    /** Not a position written out, in decimals or in degrees and minutes. */
    private fun isWords(title: String) = spot(title) == null && '°' !in title

    private fun spot(text: String): Spot? =
        PAIR.find(text.trim())?.let { spot(it.groupValues[1], it.groupValues[2], it.groupValues[3].trim().ifEmpty { null }) }

    private fun spot(lat: String, lon: String, name: String?): Spot? {
        val y = lat.toDoubleOrNull() ?: return null
        val x = lon.toDoubleOrNull() ?: return null
        return if (y in -90.0..90.0 && x in -180.0..180.0) Spot(y, x, name) else null
    }

    private fun params(query: String): Map<String, String> =
        query.split('&').filter { '=' in it }.associate { it.substringBefore('=') to decode(it.substringAfter('=')) }

    private fun pair(lat: Double, lon: Double) = String.format(Locale.ROOT, "%.6f,%.6f", lat, lon)

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    /** A percent sign that starts no code ("100% Coffee") stands for itself. */
    private fun decode(text: String): String = URLDecoder.decode(text.replace(STRAY_PERCENT, "%25"), "UTF-8")
}
