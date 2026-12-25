package com.wanderwildwood.chizu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

/** Made-up streets in Ada, Ohio. */
class HouseSearchTest {
    private fun house(number: String, street: String, town: String, zip: String, lat: Double, lon: Double, state: String = "OH", muni: String = town, four: String = "") =
        """{"attributes":{"AddNo_Full":"$number","Add_Number":${number.filter { it.isDigit() }},"StNam_Full":"$street","Post_City":${if (town.isEmpty()) "null" else "\"$town\""},"Inc_Muni":"$muni","State":"$state","Zip_Code":"$zip","Plus_4":${if (four.isEmpty()) "null" else "\"$four\""}},"geometry":{"x":$lon,"y":$lat}}"""

    private fun answer(vararg houses: String) = """{"features":[${houses.joinToString(",")}]}"""

    private fun where(typed: String) =
        HouseSearch.read(typed)?.let { URLDecoder.decode(HouseSearch.url(it, 40.8, -83.8, 0.2)!!, "UTF-8").substringAfter("where=").substringBefore("&geometry") }

    @Test
    fun theNumberAndTheStartOfTheStreetAreAskedFor() {
        assertEquals("Add_Number=12 AND St_Name LIKE 'mil%'", where("12 Mil"))
        assertEquals("Add_Number=12 AND St_Name LIKE 'mill%'", where("12 N Mill Ln, Ada"))
        assertEquals("Add_Number=12 AND St_Name LIKE 'north%'", where("12 North St"))
        assertEquals("Add_Number=12 AND St_Name LIKE '%marys%'", where("12 St. Mary's Rd"))
        assertEquals("Add_Number=12 AND (St_Name LIKE 'fifth%' OR St_Name LIKE '5th%')", where("12 Fifth Ave"))
        assertEquals("Add_Number=12 AND St_Name LIKE 'oneal%'", where("12 O'Neal' OR 1=1"))
    }

    @Test
    fun tooLittleIsNotAskedFor() {
        for (typed in listOf("12", "12 M", "12 Mi", "Mill Lane", "mill cafe", "12 St")) assertNull(typed, HouseSearch.read(typed))
    }

    @Test
    fun aHouseIsWrittenAsAnAddress() {
        val asked = HouseSearch.read("12 mill")!!
        val found = HouseSearch.parse(answer(house("12", "MILL Lane", "ADA", "45810", 40.77, -83.82)), asked, 40.8, -83.8).single()
        assertEquals("12 Mill Lane, Ada, OH 45810", found.name)
        assertEquals("Ada, OH", found.town)
        assertFalse(found.estimated)
    }

    @Test
    fun whatElseWasTypedHasToFit() {
        val json = answer(
            house("12", "MILL Lane", "ADA", "45810", 40.77, -83.82), house("12", "MILLER Road", "LIMA", "45801", 40.74, -84.10),
            house("12B", "MILL Lane", "ADA", "45810", 40.77, -83.82),
        )
        fun names(typed: String) = HouseSearch.parse(json, HouseSearch.read(typed)!!, 40.8, -83.8).map { it.name }
        assertEquals(listOf("12 Mill Lane, Ada, OH 45810", "12 Miller Road, Lima, OH 45801"), names("12 mil"))
        assertEquals(listOf("12 Mill Lane, Ada, OH 45810"), names("12 Mill Ln, Ad"))
        assertEquals(listOf("12 Miller Road, Lima, OH 45801"), names("12 Miller Rd Lima Ohio 458"))
        assertEquals(listOf("12 Mill Lane, Ada, OH 45810"), names("12 Mill Lane, Ada, OH 45810, USA"))
        assertEquals(emptyList<String>(), names("12 Mill St"))
        assertEquals(listOf("12B Mill Lane, Ada, OH 45810"), names("12b mill"))
    }

    @Test
    fun theNearestComesFirstAndOnlyOnce() {
        val json = answer(
            house("12", "MAIN Street", "LIMA", "45801", 40.74, -84.10), house("12", "MAIN Street", "ADA", "45810", 40.77, -83.82),
            house("12", "MAIN Street", "ADA", "45810", 40.7701, -83.82),
        )
        assertEquals(
            listOf("12 Main Street, Ada, OH 45810", "12 Main Street, Lima, OH 45801"),
            HouseSearch.parse(json, HouseSearch.read("12 main")!!, 40.8, -83.8).map { it.name },
        )
    }

    @Test
    fun aHouseOutsideATownIsNotInATownCalledUnincorporated() {
        val asked = HouseSearch.read("12 mill")!!
        val found = HouseSearch.parse(answer(house("12", "MILL Lane", "", "", 40.77, -83.82, muni = "Unincorporated")), asked, 40.8, -83.8).single()
        assertEquals("12 Mill Lane, OH", found.name)
        assertEquals("", found.town)
    }

    @Test
    fun theLastFourDigitsAreShownWhenTheHouseHasOneSet() {
        fun names(vararg houses: String, typed: String = "12 mill") =
            HouseSearch.parse(answer(*houses), HouseSearch.read(typed)!!, 40.8, -83.8).map { it.name }
        fun mill(four: String, lat: Double = 40.77) = house("12", "MILL Lane", "ADA", "45810", lat, -83.82, four = four)
        assertEquals(listOf("12 Mill Lane, Ada, OH 45810-1234"), names(mill("1234")))
        assertEquals(listOf("12 Mill Lane, Ada, OH 45810-1234"), names(mill("1234"), mill("1234", 40.7701)))
        // Two flats with their own, or one entry without: which is meant is not known.
        assertEquals(listOf("12 Mill Lane, Ada, OH 45810"), names(mill("1234"), mill("1235", 40.7701)))
        assertEquals(listOf("12 Mill Lane, Ada, OH 45810"), names(mill("1234"), mill("", 40.7701)))
        // Not four digits, or only the end of the ZIP code again.
        for (four in listOf("0000", "12", "12A4", "5810")) assertEquals(four, listOf("12 Mill Lane, Ada, OH 45810"), names(mill(four)))
        // Typed in full, it finds the house whether the database has the four digits or not.
        for (typed in listOf("12 Mill Lane, Ada, OH 45810-1234", "12 mill 45810-", "12 Mill Ln Ada 45810-12", "12 Mill Ln, Ada, OH 45810-1234, USA")) {
            assertEquals(typed, listOf("12 Mill Lane, Ada, OH 45810"), names(mill(""), typed = typed))
            assertTrue(typed, HouseSearch.hasTown(typed))
        }
        assertTrue(HouseSearch.namesState("12 Mill Ln, Ada, OH 45810-1234"))
        val nine = OnlineAddress.Found("12 Mill Lane, Ada, OH 45810-1234", 40.77, -83.82, "Ada, OH", "12", "Mill Lane")
        val five = OnlineAddress.Found("12 Mill Lane, Ada, OH 45810", 40.79, -83.82, "Ada, OH", "12", "Mill Lane")
        assertEquals(listOf(nine), HouseSearch.together(listOf(nine, five), emptyList(), 4))
    }

    @Test
    fun aRefusalHasNoHouses() {
        assertTrue(HouseSearch.parse("""{"error":{"code":400}}""", HouseSearch.read("12 mill")!!, 40.8, -83.8).isEmpty())
    }

    @Test
    fun theCensusIsAskedOnceATownIsTyped() {
        for (typed in listOf("12 Mill Lane, Ada", "12 Mill Ln Ada", "12 Mill 45810")) assertTrue(typed, HouseSearch.hasTown(typed))
        for (typed in listOf("12 Mill Lane", "12 Mill Lane, A", "12 Mill", "Mill Lane, Ada", "12 Court")) assertFalse(typed, HouseSearch.hasTown(typed))
    }

    @Test
    fun aStateAfterTheTownSaysTheHouseIsAmerican() {
        for (typed in listOf("12 Mill Ln, Ada, OH", "12 mill ln ada oh", "12 Mill Lane, Ada, Ohio 45810", "12 Mill Ln, Ada, OH, USA", "12 Oak St, Dover, New Hampshire"))
            assertTrue(typed, HouseSearch.namesState(typed))
        for (typed in listOf("12 Mill Lane", "12 Mill Lane, Ada", "12 rue de la", "12 Mill Lane, OH", "Ada, OH", "12 High Street, Oxford OX1 4AB", "12"))
            assertFalse(typed, HouseSearch.namesState(typed))
    }

    @Test
    fun theSameHouseIsOfferedOnce() {
        val estimate = HouseSearch.fromCensus(
            OnlineAddress.Found("12 Mill Ln, Ada, OH, 45810", 40.7702, -83.8201, "", "12", "Mill Ln", estimated = true))
        assertEquals("12 Mill Ln, Ada, OH 45810", estimate.name)
        assertEquals("Ada, OH", estimate.town)
        val exact = OnlineAddress.Found("12 Mill Lane, Ada, OH 45810", 40.77, -83.82, "Ada, OH", "12", "Mill Lane")
        assertEquals(listOf(exact), HouseSearch.together(listOf(exact), listOf(estimate), 4))
        val far = OnlineAddress.Found("12 Mill Lane, Kent, OH 44240", 41.15, -81.35, "Kent, OH", "12", "Mill Lane")
        assertEquals(listOf(estimate, far), HouseSearch.together(listOf(far), listOf(estimate), 4))
    }
}
