package com.wanderwildwood.chizu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HereAddressTest {
    @Test
    fun asksWithTheKeyAndThePositionOnlyWhenGiven() {
        assertEquals(
            "https://geocode.search.hereapi.com/v1/geocode?q=12+Mill+Lane%2C+Ada&limit=5&lang=en&at=40.8%2C-83.8&apiKey=made-up_key",
            HereAddress.url("made-up_key", " 12 Mill Lane, Ada ", "en", OnlineAddress.roughSpot(40.76948, -83.82277), 5),
        )
        assertFalse(HereAddress.url("made-up_key", "12 Mill Lane", "en", "", 5).contains("at="))
        assertEquals("made-up_key", HereAddress.cleanKey("  made-up_key\n"))
        assertEquals("", HereAddress.cleanKey(null))
    }

    @Test
    fun readsAPointAnEstimateAndAStreet() {
        fun item(type: String, number: String) =
            """{"title":"t","resultType":"$type"$number,"address":{"label":"12 Mill Ln, Ada, OH 45810, United States","countryCode":"USA","state":"Ohio","city":"Ada","street":"Mill Ln"${if (type == "houseNumber") ",\"houseNumber\":\"12\"" else ""}},"position":{"lat":40.7694,"lng":-83.823}}"""
        val found = HereAddress.parse("""{"items":[${item("houseNumber", ",\"houseNumberType\":\"PA\"")},${item("houseNumber", ",\"houseNumberType\":\"interpolated\"")},${item("street", "")},{"title":"nowhere"}]}""")
        assertEquals(3, found.size)
        assertEquals("12 Mill Ln, Ada, OH 45810, United States", found[0].name)
        assertEquals(40.7694, found[0].lat, 1e-9)
        assertEquals(-83.823, found[0].lon, 1e-9)
        assertEquals("Ada, Ohio", found[0].town)
        assertEquals("12", found[0].house)
        assertFalse(found[0].estimated)
        assertTrue(found[0].here)
        assertTrue(found[1].estimated)
        assertEquals("", found[2].house)
        assertEquals("Mill Ln", found[2].street)
        assertTrue(HereAddress.isEnough("12 Mill Lane, Ada", found))
        assertFalse(HereAddress.isEnough("12 Mill Lane, Ada", found.drop(2)))
        assertTrue(HereAddress.isEnough("Mill Lane, Ada", found.drop(2)))
        assertFalse(HereAddress.isEnough("Mill Lane, Ada", emptyList()))
        assertTrue(HereAddress.parse("""{"error":"Unauthorized"}""").isEmpty())
    }

    @Test
    fun aPlaceIsCalledByItsName() {
        fun found(label: String) = HereAddress.parse(
            """{"items":[{"title":"Mill Cafe","resultType":"place","address":{"label":"$label"},"position":{"lat":40.77,"lng":-83.82}}]}""").single().name
        assertEquals("Mill Cafe, 12 Mill Lane, Ada, OH 45810", found("Mill Cafe, 12 Mill Lane, Ada, OH 45810"))
        assertEquals("Mill Cafe, 12 Mill Lane, Ada, OH 45810", found("12 Mill Lane, Ada, OH 45810"))
        assertTrue(HereAddress.placesUrl("made-up", "mill cafe", "en", "40.8,-83.8", 10).contains("&at=40.8%2C-83.8&"))
    }
}
