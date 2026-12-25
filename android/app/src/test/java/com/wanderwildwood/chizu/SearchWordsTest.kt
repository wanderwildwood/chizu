package com.wanderwildwood.chizu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SearchWordsTest {
    private val names = SearchWords.read(
        sequenceOf("# a note", "millcafe\tmill cafe", "mbc\tmill bank of commerce", "mill cafe\t", "mill bank of commerce\t", "oak grill\t", "oaks\t"),
    )

    private fun plan(typed: String, language: String = "en") = SearchWords.plan(typed, language, names)

    @Test
    fun aNameRunTogetherOrShortenedBecomesTheWholeName() {
        assertEquals("mill cafe ", plan("MillCafe").query)
        assertEquals("mill bank of commerce ", plan("mbc").query)
        assertEquals("millcafe", plan("MillCafe").other!!.lowercase())
    }

    @Test
    fun aWholeNameIsMarkedWhole() {
        assertEquals("Mill Cafe ", plan("Mill Cafe").query)
        assertEquals("mill caf", plan("mill caf").query)
    }

    @Test
    fun whatFollowsANameIsWhereItIs() {
        val plan = plan("mill cafe western blvd")
        assertEquals("mill cafe ", plan.query)
        assertEquals(listOf("western", "blvd"), plan.near)
        assertEquals("mill cafe western blvd", plan.other)
        assertTrue(plan("mill cafe s").near.isEmpty())
    }

    @Test
    fun everydayWordsBecomeAKindOfPlaceInEnglishOnly() {
        assertEquals("gas station ", plan("gas near me").query)
        assertEquals("gas station ", plan("nearest gas").query)
        assertEquals("supermarket ", plan("Grocery store").query)
        assertEquals("hospital", plan("nearest emergency room").query)
        assertEquals(listOf("hospital"), plan("emergency room").name)
        assertEquals("gas", plan("gas", "de").query)
        assertEquals("oak ", plan("oak near m").query)
        assertEquals("nearby farm", plan("nearby farm").query)
    }

    @Test
    fun americanWordsForAShopAreTheOnesTheMapsKnow() {
        assertEquals("liquor ", plan("liquor store").query)
        assertEquals("hardware ", plan("nearest hardware store").query)
        assertEquals("parking ", plan("parking lot near me").query)
        assertEquals("mechanic ", plan("auto repair").query)
        assertEquals("mechanic", plan("mechanic").query)
        // Places are called this too, so the name goes first.
        assertEquals("urgent care", plan("urgent care").query)
        assertEquals("clinic ", plan("urgent care").other)
        assertNull(plan("urgent care", "de").other)
    }

    @Test
    fun aKindOfPlaceIsNotLookedUpAsAName() {
        assertTrue(SearchWords.isKind("gas near me"))
        assertTrue(SearchWords.isKind("Gas station"))
        assertFalse(SearchWords.isKind("mill cafe"))
        assertTrue(OnlineAddress.isAskable("mill cafe"))
        assertTrue(OnlineAddress.isAskable("12 Mill Lane"))
        assertFalse(OnlineAddress.isAskable("liquor store"))
        assertFalse(OnlineAddress.isAskable("mi"))
    }

    @Test
    fun anUnknownWordIsTakenApartOnlyWhenBothHalvesAreKnown() {
        assertEquals("oak cafe ", SearchWords.apart(listOf("oakcafe"), names))
        assertEquals("oak cafe raleigh ", SearchWords.apart(listOf("oakcafe", "raleigh"), names))
        assertNull(SearchWords.apart(listOf("starbuks"), names))
        assertNull(SearchWords.apart(listOf("mill"), names))
    }

    @Test
    fun aNameAnswersWhenItHasEveryWord() {
        assertTrue(SearchWords.answers("Mill Caf\u00e9 Downtown", listOf("mill", "caf")))
        assertTrue(SearchWords.answers("Oak-Grill", listOf("oakgrill")))
        assertFalse(SearchWords.answers("Mill Lane", listOf("mill", "cafe")))
        assertFalse(SearchWords.answers(null, listOf("mill")))
    }

    @Test
    fun oneWrongLetterIsStillTheName() {
        assertTrue(SearchWords.answersNearly("Walgreens", listOf("wallgreens")))
        assertTrue(SearchWords.answersNearly("Krispy Kreme", listOf("krispy", "creme")))
        assertFalse(SearchWords.answersNearly("Cargill Lane", listOf("chargrill")))
    }

    @Test
    fun aNameOfOneWordCountsOnlyBeforeAStreet() {
        assertEquals("oaks ", plan("oaks capital blvd").query)
        assertEquals("oaks cary", plan("oaks cary").query)
        assertEquals("oaks", plan("oaks").query)
    }

    @Test
    fun aCuisineAndAStateAreUnderstood() {
        assertEquals("thai ", plan("Thai food").query)
        val museum = plan("nc museum of art")
        assertEquals("museum of art", museum.query)
        assertTrue(SearchWords.answers("North Carolina Museum of Art", museum.name))
        assertEquals("nc art", plan("nc art").query)
    }

    @Test
    fun aHospitalIsOneByItsKind() {
        val asked = plan("emergency room").name
        assertTrue(SearchWords.isExact("Mill Health", "Hospital", asked))
        assertFalse(SearchWords.isExact("Mill Hospital", "Historic Ruins", asked))
        assertFalse(SearchWords.isExact("Mill Clinic", "Clinic", asked))
        assertEquals(asked, plan("hospital").name)
        assertTrue(SearchWords.isExact("Mill Hospital", "Clinic", listOf("mill", "hospital")))
    }

    @Test
    fun aStreetIsTheSameShortOrLong() {
        assertTrue(SearchWords.isNear("Raleigh, Western Boulevard, 3926", listOf("western", "blvd")))
        assertTrue(SearchWords.isNear("Raleigh, Western Boulevard, 3926", listOf("west")))
        assertFalse(SearchWords.isNear("Raleigh, Capital Boulevard, 12", listOf("western", "blvd")))
        assertFalse(SearchWords.isNear("Raleigh, Wake Forest Road, 12", listOf("west")))
    }

    @Test
    fun aStreetWithNothingOfTheFirstWordsIsNotOffered() {
        assertFalse(SearchWords.isWorthOffering("Fitzgerald Drive", "planet fit"))
        assertTrue(SearchWords.isWorthOffering("Mill Farm Lane", "mill far"))
        assertTrue(SearchWords.isWorthOffering("Main Street", "100 mai"))
        assertTrue(SearchWords.isWorthOffering("Hillsborough Street", "hillsb"))
    }

    @Test
    fun theNamesInTheAppCanBeRead() {
        val real = File("src/main/assets/search_names.txt").useLines { SearchWords.read(it) }
        assertEquals("cook out ", SearchWords.plan("cookout", "en", real).query)
        assertTrue(real.whole.size > 5000 && real.typed.size > 5000)
    }
}
