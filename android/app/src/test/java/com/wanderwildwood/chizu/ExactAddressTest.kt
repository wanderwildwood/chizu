package com.wanderwildwood.chizu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExactAddressTest {
    @Test
    fun aStreetIsTheSameHoweverItIsShortened() {
        assertTrue(ExactAddress.sameStreet("MILL LN", "Mill Lane"))
        assertTrue(ExactAddress.sameStreet("MILL Lane", "Mill Ln"))
        assertTrue(ExactAddress.sameStreet("N Main St", "North Main Street"))
        assertTrue(ExactAddress.sameStreet("Main St NW", "Main Street Northwest"))
        assertTrue(ExactAddress.sameStreet("Main St", "North Main Street"))
        assertTrue(ExactAddress.sameStreet("St Marys Rd", "Saint Mary's Road"))
        assertTrue(ExactAddress.sameStreet("5th Ave", "Fifth Avenue"))
        assertTrue(ExactAddress.sameStreet("North St", "North Street"))
    }

    @Test
    fun streetsThatSaySomethingElseAreOthers() {
        assertFalse(ExactAddress.sameStreet("N Main St", "S Main St"))
        assertFalse(ExactAddress.sameStreet("Mill Ln", "Mill Rd"))
        assertFalse(ExactAddress.sameStreet("Mill Ln", "Old Mill Ln"))
        assertFalse(ExactAddress.sameStreet("North St", "South St"))
        assertFalse(ExactAddress.sameStreet("Avenue E", "Avenue N"))
        assertFalse(ExactAddress.sameStreet("", ""))
    }

    @Test
    fun theDatabaseIsAskedForTheNumberAroundTheEstimate() {
        val url = ExactAddress.url("12", 40.7690012, -83.823)!!
        assertTrue(url, url.contains("where=Add_Number%3D12&geometry=-83.82300%2C40.76900&"))
        assertTrue(ExactAddress.url("221b", 1.0, 2.0)!!.contains("Add_Number%3D221&"))
        assertTrue(ExactAddress.url("12-34", 1.0, 2.0)!!.contains("Add_Number%3D34&"))
        assertNull(ExactAddress.url("", 1.0, 2.0))
    }

    @Test
    fun picksTheNearestHouseOfThatNumberAndStreet() {
        val json = """{"features":[
            {"attributes":{"AddNo_Full":"12","Add_Number":12,"StNam_Full":"HILL Road"},"geometry":{"x":-83.8230,"y":40.7690}},
            {"attributes":{"AddNo_Full":"12","Add_Number":12,"StNam_Full":"MILL Lane"},"geometry":{"x":-83.8230,"y":40.7720}},
            {"attributes":{"AddNo_Full":null,"Add_Number":12,"StNam_Full":"MILL Lane"},"geometry":{"x":-83.8230,"y":40.7694}},
            {"attributes":{"AddNo_Full":"12B","Add_Number":12,"StNam_Full":"MILL Lane"},"geometry":{"x":-83.8230,"y":40.7690}},
            {"attributes":{"AddNo_Full":"12","Add_Number":12,"StNam_Full":"MILL Lane"}}]}"""
        val points = ExactAddress.parse(json)
        assertEquals(4, points.size)
        assertEquals(40.7694, ExactAddress.pick(points, "12", "Mill Ln", 40.7690, -83.8230)!!.lat, 1e-9)
        assertEquals(40.7690, ExactAddress.pick(points, "12b", "Mill Ln", 40.7690, -83.8230)!!.lat, 1e-9)
        assertNull(ExactAddress.pick(points, "12", "Mill Ln", 40.9, -83.8230))
        assertNull(ExactAddress.pick(points, "14", "Mill Ln", 40.7690, -83.8230))
        assertTrue(ExactAddress.parse("""{"error":{"code":400}}""").isEmpty())
    }
}
