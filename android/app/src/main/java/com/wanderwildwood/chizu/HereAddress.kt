package com.wanderwildwood.chizu

import org.json.JSONObject
import java.net.URLEncoder

/**
 * Addresses from HERE, a company with a paid address server, for someone who has a key of their own there.
 *
 * Atlas has no key and never will ship one: whoever owns a key answers for every search made with it. With a key in
 * Settings, HERE is asked before the free servers. It says itself whether a house is a point of its own or worked out
 * from the numbers along the street.
 */
object HereAddress {
    private const val GEOCODE = "https://geocode.search.hereapi.com/v1/geocode"
    private const val DISCOVER = "https://discover.search.hereapi.com/v1/discover"

    /** A key as it was pasted, without the spaces and line ends that come along. */
    @JvmStatic
    fun cleanKey(typed: String?): String = typed.orEmpty().filterNot { it.isWhitespace() }

    /** [near] is "40.8,-83.8", or empty to send no position. */
    @JvmStatic
    fun url(key: String, typed: String, language: String, near: String, most: Int): String {
        val at = if (near.isEmpty()) "" else "&at=${encode(near)}"
        return "$GEOCODE?q=${encode(typed.trim())}&limit=$most&lang=${encode(language)}$at&apiKey=${encode(key)}"
    }

    /** The question for a place by its name, near [near], which HERE needs for it. */
    @JvmStatic
    fun placesUrl(key: String, typed: String, language: String, near: String, most: Int): String =
        "$DISCOVER?q=${encode(typed.trim())}&limit=$most&lang=${encode(language)}&at=${encode(near)}&apiKey=${encode(key)}"

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

    /** Whether [found] settles it. Only the street, when a house was asked for, does not: the free servers may have the house. */
    @JvmStatic
    fun isEnough(typed: String, found: List<OnlineAddress.Found>): Boolean =
        found.isNotEmpty() && (OnlineAddress.houseNumber(typed).isEmpty() || found.any { it.house.isNotEmpty() })

    /** The places in HERE's answer. */
    @JvmStatic
    fun parse(json: String): List<OnlineAddress.Found> {
        val items = JSONObject(json).optJSONArray("items") ?: return emptyList()
        val found = ArrayList<OnlineAddress.Found>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val at = item.optJSONObject("position") ?: continue
            val address = item.optJSONObject("address") ?: JSONObject()
            val label = address.optString("label")
            val title = item.optString("title")
            // A place is told by its name; an address already is one.
            val name = if (item.optString("resultType") == "place" && !label.startsWith(title)) "$title, $label" else label.ifEmpty { title }
            if (name.isEmpty() || !at.has("lat") || !at.has("lng")) continue
            val city = address.optString("city")
            val state = address.optString("state")
            val town = if (address.optString("countryCode") == "USA" && city.isNotEmpty() && state.isNotEmpty()) "$city, $state" else ""
            found.add(
                OnlineAddress.Found(
                    name, at.getDouble("lat"), at.getDouble("lng"), town,
                    address.optString("houseNumber"), address.optString("street"),
                    estimated = item.optString("houseNumberType") == "interpolated", here = true,
                )
            )
        }
        return found
    }
}
