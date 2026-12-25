package com.wanderwildwood.chizu

import org.json.JSONObject
import java.util.Locale

/**
 * The ZIP code of a house in the United States that was found while typing.
 *
 * OpenStreetMap often has a house without its ZIP code. The Census geocoder has the five digits, so it is asked for
 * the houses Photon found without one. Its answer is taken only when it is about the same house.
 */
object ZipCode {
    /** How far from the house the Census may put it, in metres: its spot is an estimate along the street. */
    private const val REACH = 1000

    /** Whether [place] is a house in a known town of the United States, still without a ZIP code. */
    @JvmStatic
    fun isMissing(place: OnlineAddress.Found): Boolean =
        !place.here && place.postcode.isEmpty() && place.house.isNotEmpty() && place.street.isNotEmpty() && place.town.isNotEmpty()

    /** What to ask the Census for: "12 Mill Lane, Ada, Ohio". */
    @JvmStatic
    fun question(place: OnlineAddress.Found): String = "${place.house} ${place.street}, ${place.town}"

    /** The ZIP code in the Census's answer for [place], or empty when the answer is about another house or has none. */
    @JvmStatic
    fun parse(json: String, place: OnlineAddress.Found): String {
        val matches = JSONObject(json).optJSONObject("result")?.optJSONArray("addressMatches") ?: return ""
        for (i in 0 until matches.length()) {
            val match = matches.optJSONObject(i) ?: continue
            val at = match.optJSONObject("coordinates") ?: continue
            val zip = match.optJSONObject("addressComponents")?.optString("zip").orEmpty()
            val address = match.optString("matchedAddress").lowercase(Locale.ROOT)
            if (zip.length != 5 || !zip.all { it.isDigit() } || !at.has("x") || !at.has("y")) continue
            if (!OnlineAddress.houseNumber(address).equals(place.house, true)) continue
            if (!ExactAddress.sameStreet(OnlineAddress.street(address), place.street)) continue
            if (ExactAddress.metres(place.lat, place.lon, at.getDouble("y"), at.getDouble("x")) > REACH) continue
            return zip
        }
        return ""
    }

    /** [place] with [zip] after its town, as in "12 Mill Lane, Ada, Ohio, 45810, United States"; itself without one. */
    @JvmStatic
    fun put(place: OnlineAddress.Found, zip: String): OnlineAddress.Found {
        val end = place.name.lastIndexOf(place.town)
        if (zip.isEmpty() || place.town.isEmpty() || end < 0) return place
        val after = end + place.town.length
        return place.withPostcode("${place.name.substring(0, after)}, $zip${place.name.substring(after)}", zip)
    }
}
