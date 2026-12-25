package com.wanderwildwood.chizu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineAddressTest {
    @Test
    fun anAddressHasANumberAndAWord() {
        assertTrue(OnlineAddress.looksLikeAddress("12 Mill Lane"))
        assertTrue(OnlineAddress.looksLikeAddress("Hauptstraße 5, Berlin"))
        assertTrue(OnlineAddress.looksLikeAddress("  221b Baker Street "))
        assertFalse(OnlineAddress.looksLikeAddress("cafe"))
        assertFalse(OnlineAddress.looksLikeAddress("95928"))
        assertFalse(OnlineAddress.looksLikeAddress("Mill Lane"))
        assertFalse(OnlineAddress.looksLikeAddress("5 7"))
        assertFalse(OnlineAddress.looksLikeAddress(null))
    }

    @Test
    fun theAddressGoesIntoTheLinkEncoded() {
        assertEquals(
            "https://geocoding.geo.census.gov/geocoder/locations/onelineaddress?address=12+Mill+Lane%2C+Ada&benchmark=Public_AR_Current&format=json",
            OnlineAddress.censusUrl(" 12 Mill Lane, Ada "),
        )
        assertEquals("https://photon.komoot.io/api?q=Hauptstra%C3%9Fe+5&limit=3&lang=de", OnlineAddress.photonUrl("", "Hauptstraße 5", "de"))
        assertEquals("https://maps.example/api?q=1+Rynek&limit=3", OnlineAddress.photonUrl("https://maps.example/api", "1 Rynek", "pl"))
    }

    @Test
    fun readsTheCensusAnswer() {
        val json = """{"result":{"addressMatches":[{"coordinates":{"x":-76.9283,"y":38.8450},"matchedAddress":"12 MILL LN, ADA, DC, 20233"}]}}"""
        val found = OnlineAddress.parseCensus(json)
        assertEquals(1, found.size)
        assertEquals("12 Mill Ln, Ada, DC, 20233", found[0].name)
        assertEquals("cm://map?v=1&ll=38.845000,-76.928300&n=12%20Mill%20Ln%2C%20Ada%2C%20DC%2C%2020233&z=17", OnlineAddress.link(found[0]))
        assertEquals(38.8450, found[0].lat, 1e-9)
        assertEquals(-76.9283, found[0].lon, 1e-9)
        assertTrue(OnlineAddress.parseCensus("""{"result":{"addressMatches":[]}}""").isEmpty())
        assertEquals("100 Main St NW, Ada, DC, 20233", OnlineAddress.tidyCapitals("100 MAIN ST NW, ADA, DC, 20233"))
    }

    @Test
    fun readsThePhotonAnswer() {
        val json = """{"features":[{"geometry":{"coordinates":[21.0060,52.2386],"type":"Point"},"properties":{"street":"Millowa","housenumber":"10","postcode":"00-103","city":"Warsaw","country":"Poland"}},{"geometry":{"coordinates":[1.5,2.5]},"properties":{"name":"Mill House","city":"Ada"}}]}"""
        val found = OnlineAddress.parsePhoton(json)
        assertEquals(2, found.size)
        assertEquals("Millowa 10, 00-103, Warsaw, Poland", found[0].name)
        assertEquals(52.2386, found[0].lat, 1e-9)
        assertEquals(21.0060, found[0].lon, 1e-9)
        assertEquals("Mill House, Ada", found[1].name)
    }

    @Test
    fun theHouseNumberIsWhatTheAddressStartsWith() {
        assertEquals("12", OnlineAddress.houseNumber(" 12 Mill Lane"))
        assertEquals("221b", OnlineAddress.houseNumber("221b Baker Street"))
        assertEquals("12-34", OnlineAddress.houseNumber("12-34 Mill Lane"))
        assertEquals("", OnlineAddress.houseNumber("Mill Lane 12"))
        assertEquals("", OnlineAddress.houseNumber("42nd Street"))
        assertEquals("", OnlineAddress.houseNumber("12"))
    }

    @Test
    fun asksForTheHouseInEachTownOnce() {
        val places = listOf("Ada, Ohio", "", "Ada, Ohio", "Troy, Ohio").map { OnlineAddress.Found("x", 0.0, 0.0, it) }
        assertEquals(listOf("12 Mill Lane, Ada, Ohio", "12 Mill Lane, Troy, Ohio"), OnlineAddress.inTowns("12 Mill Lane", places))
        assertEquals("12 Mill Lane, Ada, Ohio", OnlineAddress.inTowns("12 Mill Lane, Adda", places)[0])
        assertEquals("12 Mill Lane, Ada, Ohio", OnlineAddress.inTowns("12, Mill Lane", places)[0])
        assertTrue(OnlineAddress.inTowns("Mill Lane", places).isEmpty())
        assertEquals(6, OnlineAddress.inTowns("12 Mill Lane", (1..9).map { OnlineAddress.Found("x", 0.0, 0.0, "Town $it, Ohio") }).size)
    }

    @Test
    fun aConfirmedHouseTakesThePlaceOfItsStreet() {
        val confirmed = listOf(OnlineAddress.Found("12 Mill Ln, Ada, OH, 45810", 1.0, 2.0, "Ada, Ohio", "12"))
        val street = OnlineAddress.Found("Mill Lane, 45810, Ada", 1.0, 2.0, "Ada, Ohio")
        val same = OnlineAddress.Found("Mill Lane 12, 45810, Ada", 1.0, 2.0, "Ada, Ohio", "12")
        val elsewhere = OnlineAddress.Found("Mill Lane, 45373, Troy", 3.0, 4.0, "Troy, Ohio")
        val shown = OnlineAddress.together(confirmed, listOf(street, same, elsewhere), "12")
        assertEquals(listOf("12 Mill Ln, Ada, OH, 45810", "Mill Lane, 45373, Troy"), shown.map { it.name })
        // Without a confirmed house: the house of that number first, the streets after it in their order.
        assertEquals(
            listOf("Mill Lane 12, 45810, Ada", "Mill Lane, 45810, Ada", "Mill Lane, 45373, Troy"),
            OnlineAddress.together(emptyList(), listOf(street, elsewhere, same), "12").map { it.name },
        )
        assertEquals(listOf(street, same), OnlineAddress.together(emptyList(), listOf(street, same), ""))
    }

    @Test
    fun thePositionIsRoughAndOnlySentWhenGiven() {
        assertEquals("&lat=40.8&lon=-83.8", OnlineAddress.roughly(40.76948, -83.82277))
        assertEquals("https://photon.komoot.io/api?q=Mill+Lane&limit=10&lang=en&lat=40.8&lon=-83.8",
            OnlineAddress.photonUrl("", "Mill Lane", "en", "&lat=40.8&lon=-83.8", 10))
        assertFalse(OnlineAddress.photonUrl("", "Mill Lane", "en").contains("lat="))
        assertFalse(OnlineAddress.censusUrl("12 Mill Lane").contains("lat="))
    }

    @Test
    fun theCensusIsAnEstimateUntilTheHouseItselfIsFound() {
        val estimate = OnlineAddress.parseCensus(
            """{"result":{"addressMatches":[{"coordinates":{"x":-83.8230,"y":40.7690},"matchedAddress":"12 MILL LN, ADA, OH, 45810"}]}}""")[0]
        assertTrue(estimate.estimated)
        assertEquals("Mill Ln", estimate.street)
        fun house(number: String, street: String, lat: Double) = OnlineAddress.Found("x", lat, -83.8230, "Ada, Ohio", number, street)
        val found = OnlineAddress.surveyed(estimate, listOf(house("14", "Mill Lane", 40.7690), house("12", "Hill Lane", 40.7690),
            house("12", "Mill Lane", 40.9), house("12", "Mill Lane", 40.7694)))!!
        assertEquals(40.7694, found.lat, 1e-9)
        assertFalse(found.estimated)
        assertEquals("12 Mill Ln, Ada, OH, 45810", found.name)
        assertEquals(null, OnlineAddress.surveyed(estimate, listOf(house("12", "Mill Lane", 40.9))))
    }

    @Test
    fun anAddressIsWrittenTheWayItsCountryDoes() {
        fun answer(country: String) = """{"features":[{"geometry":{"coordinates":[1.5,2.5]},"properties":{"type":"house","street":"Mill Lane","housenumber":"12","city":"Ada","state":"Ohio","postcode":"45810","countrycode":"$country"}}]}"""
        assertEquals("12 Mill Lane, Ada, Ohio, 45810", OnlineAddress.parsePhoton(answer("US"))[0].name)
        assertEquals("Mill Lane 12, 45810, Ada, Ohio", OnlineAddress.parsePhoton(answer("PL"))[0].name)
        assertEquals("Mill Lane", OnlineAddress.parsePhoton(answer("US"))[0].street)
    }

    @Test
    fun whileTypingTheHouseComesBeforeStreetsAndOtherNumbersAreLeftOut() {
        fun place(name: String, house: String) = OnlineAddress.Found(name, 0.0, 0.0, "Ada, Ohio", house, "Mill Lane")
        val photon = listOf(place("Mill Lane", ""), place("14 Mill Lane", "14"), place("12 Mill Lane", "12"), place("12 Mill Lane", "12"))
        assertEquals(listOf("12 Mill Lane", "Mill Lane"), OnlineAddress.offered("12 Mill La", photon).map { it.name })
        assertEquals(3, OnlineAddress.offered("Mill Lane 1", photon).size)
        assertFalse(OnlineAddress.isWorthAsking("12 Mi"))
        assertTrue(OnlineAddress.isWorthAsking("12 Mil"))
        assertFalse(OnlineAddress.isWorthAsking("Mill Lane"))
    }

    @Test
    fun aTownIsKeptForTheUnitedStatesOnly() {
        fun answer(country: String) = """{"features":[{"geometry":{"coordinates":[1.5,2.5]},"properties":{"name":"Mill Lane","city":"Ada","state":"Ohio","countrycode":"$country"}}]}"""
        assertEquals("Ada, Ohio", OnlineAddress.parsePhoton(answer("US"))[0].town)
        assertEquals("", OnlineAddress.parsePhoton(answer("CA"))[0].town)
    }

    @Test
    fun aSpotIsOnTheScreenOrNot() {
        // 480 by 800 pixels, a hundredth of a degree each: 4.8 degrees wide and about 6 high at 40 north.
        fun shows(lat: Double, lon: Double, bearing: Double = 0.0, middle: Double = -83.0) =
            OnlineAddress.isOnScreen(doubleArrayOf(40.0, middle, 0.01, bearing), 480, 800, lat, lon)
        assertTrue(shows(40.0, -83.0))
        assertTrue(shows(42.9, -83.0))
        assertFalse(shows(43.2, -83.0))
        assertTrue(shows(40.0, -80.7))
        assertFalse(shows(40.0, -80.5))
        // Turned a quarter, the long side of the screen lies east and west.
        assertTrue(shows(40.0, -79.1, 90.0))
        assertFalse(shows(42.9, -83.0, 90.0))
        // With north-east up, the corners of the screen reach north and east, and its sides are nearer the other way.
        assertTrue(shows(42.0, -80.3, 45.0))
        assertFalse(shows(42.0, -85.7, 45.0))
        // Across the 180th meridian.
        assertTrue(shows(40.0, -179.5, middle = 179.5))
    }

    @Test
    fun theCardOfAnAddressHasTheTownBelowTheStreet() {
        fun lines(title: String) = OnlineAddress.titleLines(title).toList()
        assertEquals(listOf("12 Mill Lane", "Ada, OH 45810-1234"), lines("12 Mill Lane, Ada, OH 45810-1234"))
        assertEquals(listOf("12B Mill Lane", "OH"), lines("12B Mill Lane, OH"))
        assertEquals(listOf("Hauptstra\u00dfe 12a", "10115 Berlin"), lines("Hauptstra\u00dfe 12a, 10115 Berlin"))
        for (whole in listOf("Mill Lane, Ada", "12 Mill Lane", "35.133, -89.957", "Smith, Jones and 12 others", "Map point", "12 Mill Lane,", ""))
            assertEquals(listOf(whole, ""), lines(whole))
    }
}
