package com.wanderwildwood.chizu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MapsLinkTest {
    private fun spot(lat: Double, lon: Double, name: String? = null) = MapsLink.Spot(lat, lon, name)

    @Test
    fun thePinWinsOverWhereTheMapWasLooking() {
        assertEquals(
            spot(48.8583701, 2.2944813, "Eiffel Tower"),
            MapsLink.readWeb("https://www.google.com/maps/place/Eiffel+Tower/@48.8583736,2.2919064,17z/data=!3m1!4b1!4m6!3m5!1s0x47e66e2964e34e2d:0x8ddca9ee380ef7e0!8m2!3d48.8583701!4d2.2944813!16zL20vMDJqODE?entry=tts"),
        )
    }

    @Test
    fun nationalAddressesCount() {
        for (host in listOf("www.google.com.tw", "google.es", "maps.google.co.uk", "www.google.de"))
            assertEquals(host, spot(1.5, -2.5), MapsLink.readWeb("https://$host/maps?q=1.5,-2.5"))
    }

    @Test
    fun aNameWithoutAPinIsSearchedForNearTheView() {
        assertEquals(
            MapsLink.Words("Rue de l'Exemple 5, Paris", null, null),
            MapsLink.readWeb("https://www.google.com/maps/place/Rue+de+l'Exemple+5,+Paris/data=!4m2!3m1!1s0x1:0x2!18m1!1e1?utm_source=mstt_1"),
        )
        assertEquals(
            MapsLink.Words("Café Exemple", 48.85, 2.29),
            MapsLink.readWeb("https://www.google.com/maps/search/Caf%C3%A9+Exemple/@48.85,2.29,15z"),
        )
        assertEquals(
            MapsLink.Words("Eiffel Tower", null, null),
            MapsLink.readWeb("https://www.google.com/maps/search/?api=1&query=Eiffel+Tower"),
        )
    }

    @Test
    fun aDroppedPinHasNoName() {
        assertEquals(spot(48.858, 2.294), MapsLink.readWeb("https://www.google.com/maps/search/48.858,+2.294?entry=tts"))
        assertEquals(
            spot(48.858, 2.294),
            MapsLink.readWeb("https://www.google.com/maps/place/48%C2%B051'28.8%22N+2%C2%B017'38.4%22E/@48.8,2.2,17z/data=!8m2!3d48.858!4d2.294"),
        )
        assertEquals(spot(48.858, 2.294, "Meet here"), MapsLink.readWeb("https://maps.google.com/?q=48.858,2.294(Meet+here)"))
        assertEquals(spot(48.858, 2.294), MapsLink.readWeb("https://www.google.com/maps/@48.858,2.294,15z"))
    }

    @Test
    fun directionsLeadToTheirLastStop() {
        assertEquals(
            MapsLink.Words("Louvre", 48.86, 2.31),
            MapsLink.readWeb("https://www.google.com/maps/dir/Eiffel+Tower/Louvre/@48.86,2.31,14z/data=!3m1!4b1"),
        )
        assertEquals(spot(1.5, 2.5), MapsLink.readWeb("https://www.google.com/maps/dir/?api=1&origin=Paris&destination=1.5,2.5"))
    }

    @Test
    fun shortLinksWaitToBeLookedUp() {
        val short = MapsLink.Short("https://maps.app.goo.gl/AbCdEf123")
        assertEquals(short, MapsLink.read("Eiffel Tower\nhttps://maps.app.goo.gl/AbCdEf123?g_st=ic"))
        assertEquals(short, MapsLink.read("Meet here: http://maps.app.goo.gl/AbCdEf123."))
        assertEquals(MapsLink.Short("https://goo.gl/maps/xyz"), MapsLink.readWeb("https://goo.gl/maps/xyz"))
        assertNull(MapsLink.atlasLink(short))
    }

    @Test
    fun otherLinksAreLeftAlone() {
        assertNull(MapsLink.readWeb("https://www.google.com/search?q=1.5,2.5"))
        assertNull(MapsLink.readWeb("https://goo.gl/abc"))
        assertNull(MapsLink.readWeb("https://maps.app.goo.gl/"))
        assertNull(MapsLink.readWeb("https://maps.google.com.example.org/maps?q=1.5,2.5"))
        assertNull(MapsLink.readWeb("https://www.google.com@localhost/maps?q=1.5,2.5"))
        assertNull(MapsLink.readWeb("https://notgoogle.com/maps?q=1.5,2.5"))
        assertNull(MapsLink.read("Read this https://example.org/a"))
        assertNull(MapsLink.readWeb("https://maps.google.com/maps?cid=10281119596374313554"))
        assertNull(MapsLink.readWeb("https://www.google.com/maps?q=place_id:ChIJexample"))
    }

    @Test
    fun plainWordsAndGeoLinks() {
        assertEquals(MapsLink.Words("12 Mill Lane, Ada", null, null), MapsLink.read(" 12 Mill Lane,\nAda "))
        assertEquals(spot(1.5, 2.5), MapsLink.read("1.5, 2.5"))
        assertEquals(MapsLink.Geo("geo:1.5,2.5?q=1.5,2.5(Here)"), MapsLink.read("At geo:1.5,2.5?q=1.5,2.5(Here)"))
        assertNull(MapsLink.read("  "))
        assertNull(MapsLink.read("word ".repeat(60)))
    }

    @Test
    fun badNumbersAreNotAPlace() {
        assertEquals(MapsLink.Words("95.5,2.5", null, null), MapsLink.readWeb("https://maps.google.com/?q=95.5,2.5"))
        assertEquals(MapsLink.Words("100% Coffee", null, null), MapsLink.readWeb("https://maps.google.com/?q=100% Coffee".replace(" ", "+")))
    }

    @Test
    fun theLinkInsideAtlas() {
        assertEquals("cm://map?v=1&ll=1.500000,-2.500000&n=Caf%C3%A9%20%26%20Bar&z=17", MapsLink.atlasLink(spot(1.5, -2.5, "Café & Bar")))
        assertEquals("cm://map?v=1&ll=1.500000,-2.500000&z=17", MapsLink.atlasLink(spot(1.5, -2.5)))
        assertEquals("cm://search?query=Mill%20Lane&cll=1.500000,2.500000", MapsLink.atlasLink(MapsLink.Words("Mill Lane", 1.5, 2.5)))
        assertEquals("cm://search?query=Mill%20Lane", MapsLink.atlasLink(MapsLink.Words("Mill Lane", null, null)))
    }
}
