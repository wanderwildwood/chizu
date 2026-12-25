package com.wanderwildwood.chizu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ZipCodeTest {
    private fun photon(extra: String = "", city: String = "Ada", state: String = "Ohio", country: String = "US") = OnlineAddress.parsePhoton(
        """{"features":[{"geometry":{"coordinates":[-83.8230,40.7690],"type":"Point"},"properties":{"type":"house","housenumber":"12","street":"Mill Lane","city":"$city","state":"$state","country":"United States","countrycode":"$country"$extra}}]}"""
    ).single()

    private fun census(address: String = "12 MILL LN, ADA, OH, 45810", zip: String = "45810", lat: Double = 40.7693) =
        """{"result":{"addressMatches":[{"coordinates":{"x":-83.8232,"y":$lat},"addressComponents":{"zip":"$zip"},"matchedAddress":"$address"}]}}"""

    @Test
    fun aHouseWithoutItsZipCodeIsAskedAbout() {
        assertTrue(ZipCode.isMissing(photon()))
        assertEquals("12 Mill Lane, Ada, Ohio", ZipCode.question(photon()))
        assertFalse(ZipCode.isMissing(photon(""","postcode":"45810"""")))
        assertFalse(ZipCode.isMissing(photon(country = "CA")))
        assertFalse(ZipCode.isMissing(OnlineAddress.Found("Mill Lane, Ada, Ohio", 40.769, -83.823, "Ada, Ohio", "", "Mill Lane")))
    }

    @Test
    fun theZipCodeStandsAfterTheState() {
        val place = photon()
        val whole = ZipCode.put(place, ZipCode.parse(census(), place))
        assertEquals("12 Mill Lane, Ada, Ohio, 45810, United States", whole.name)
        assertEquals(photon(""","postcode":"45810"""").name, whole.name) // As Photon's own.
        assertEquals("45810", whole.postcode)
        assertFalse(ZipCode.isMissing(whole))
        assertEquals(place.lat, whole.lat, 0.0)
        assertEquals("12", whole.house)
        assertEquals("Ada, Ohio", whole.town)
    }

    @Test
    fun anAnswerAboutAnotherHouseIsNotUsed() {
        val place = photon()
        assertEquals("", ZipCode.parse(census(address = "14 MILL LN, ADA, OH, 45810"), place))
        assertEquals("", ZipCode.parse(census(address = "12 HILL LN, ADA, OH, 45810"), place))
        assertEquals("", ZipCode.parse(census(lat = 40.79), place)) // The same address two kilometres away.
        assertEquals("", ZipCode.parse(census(zip = ""), place))
        assertEquals("", ZipCode.parse("""{"result":{"addressMatches":[]}}""", place))
        assertEquals("", ZipCode.parse("{}", place))
    }

    @Test
    fun withoutAZipCodeThePlaceStaysAsItWas() {
        val place = photon()
        assertSame(place, ZipCode.put(place, ""))
        // A town named as its state is written once in the name, so there is no place to put it.
        val newYork = photon(city = "New York", state = "New York")
        assertSame(newYork, ZipCode.put(newYork, "10001"))
    }
}
