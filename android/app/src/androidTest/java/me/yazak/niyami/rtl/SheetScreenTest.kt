package me.yazak.niyami.rtl

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import me.yazak.niyami.support.NiyamiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SheetScreenTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private var closed = 0
    private var flights = 0

    // The map moves its buses all the time, so that the page is never idle by itself.
    private fun settle() {
        ui.mainClock.advanceTimeBy(2_000)
        ui.waitForIdle()
    }

    private fun top() = ui.onNodeWithText("From").getUnclippedBoundsInRoot().top

    private fun swipePage(by: Float) {
        ui.onNodeWithContentDescription(if (by > 0) "Show map" else "Hide map").performTouchInput { swipe(center, center.copy(y = center.y + by * density), 200) }
        settle()
    }

    private fun waitFor(what: String) {
        val end = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < end) {
            if (ui.onAllNodesWithText(what).fetchSemanticsNodes().isNotEmpty()) return
            settle()
            Thread.sleep(50)
        }
        throw AssertionError("Waited too long for $what")
    }

    private fun back() {
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    @Test
    fun taxisHaveTheirOwnCardOnTheMap() {
        ui.mainClock.autoAdvance = false
        ui.setContent { NiyamiTheme { RtlApp(onClose = {}, onFlights = {}) } }
        settle()
        ui.onNodeWithContentDescription("Taxi").performClick()
        settle()
        ui.onNodeWithText("Where to?").assertIsDisplayed()
        // Places are chosen as for buses: from a box, in a sheet over the page.
        ui.onNodeWithText("To").performClick()
        settle()
        waitFor("Choose on the map")
        // Until the sheet is all the way up.
        repeat(3) { settle() }
        ui.onNodeWithText("Choose on the map").assertIsDisplayed()
        ui.onNodeWithText("Where to?").assertExists()
        ui.onNodeWithContentDescription("Close").performClick()
        settle()
        ui.onNodeWithText("Choose on the map").assertDoesNotExist()
        ui.onNodeWithContentDescription("Search route, stop or island").assertDoesNotExist()
        ui.onNodeWithContentDescription("RTL").performClick()
        settle()
        waitFor("Search Buses")
        ui.onNodeWithText("Where to?").assertDoesNotExist()
    }

    @Test
    fun busesAndFerriesShareAPage() {
        ui.runOnUiThread {
            val model = androidx.lifecycle.ViewModelProvider(ui.activity)[RtlModel::class.java]
            model.open(Screen.Route("bus-133"))
            // The same page is where it was left, and another starts from its search.
            model.openPage(Mode.BUSES)
            assertEquals(Screen.Route("bus-133"), model.screen)
            model.openPage(Mode.FERRIES)
            assertEquals(Screen.Home(), model.screen)
        }
        ui.mainClock.autoAdvance = false
        ui.setContent { NiyamiTheme { RtlApp(onClose = {}, onFlights = {}) } }
        settle()
        waitFor("Search Ferries")
        ui.onNodeWithText("Bus").performClick()
        waitFor("Search Buses")
    }

    @Test
    fun thePagePullsDownFromTheMapAndLeadsBackToFlights() {
        ui.mainClock.autoAdvance = false
        ui.setContent { NiyamiTheme { RtlApp(onClose = { closed++ }, onFlights = { flights++ }) } }
        waitFor("From")
        settle()
        val closedTop = top()
        val model = androidx.lifecycle.ViewModelProvider(ui.activity)[RtlModel::class.java]
        assertTrue(model.isAtRoot)

        swipePage(300f)
        assertTrue("${top()} is not below $closedTop", top() > closedTop + 100.dp)
        assertEquals(false, model.isAtRoot)
        ui.onNodeWithText("From").assertIsDisplayed()
        ui.onNodeWithContentDescription("Flights").assertIsDisplayed()
        // Back covers the map before it leaves.
        back()
        assertEquals(closedTop.value, top().value, 1f)
        assertEquals(0, closed)

        // For those who can't swipe.
        ui.onNodeWithContentDescription("Show map").performClick()
        settle()
        assertTrue(top() > closedTop + 100.dp)
        ui.onNodeWithContentDescription("Hide map").performClick()
        settle()
        assertEquals(closedTop.value, top().value, 1f)

        ui.onNodeWithContentDescription("Flights").performClick()
        settle()
        assertEquals(1, flights)
        back()
        assertEquals(1, closed)
    }

    @Test
    fun aSearchShowsItsRoutesOverTheMapAndFillsInTheTicket() {
        ui.mainClock.autoAdvance = false
        ui.setContent { NiyamiTheme { RtlApp(onClose = {}, onFlights = {}) } }
        val model = androidx.lifecycle.ViewModelProvider(ui.activity)[RtlModel::class.java]
        waitFor("Search Buses")
        val end = System.currentTimeMillis() + 20_000
        while (model.from == null && System.currentTimeMillis() < end) settle()
        ui.runOnUiThread {
            model.count = 2
            model.round = true
            model.pick("Greater Male'-MLE", "Greater Male'-HM1")
        }
        settle()
        ui.onNodeWithText("Search Buses").performClick()
        waitFor("Ticket")
        assertEquals(false, model.isAtRoot)
        val found = checkNotNull(model.found)
        assertEquals("Malé", found.from.name)
        assertTrue(found.lines.all { found.boarding(it) != null })
        ui.onNodeWithText("Malé").assertExists()
        ui.runOnUiThread { model.openTicket(found.lines.first()) }
        waitFor("Card number")
        // As many as were searched for, at one price wherever they go in Malé.
        ui.onNodeWithText("2 tickets").assertExists()
        // Nothing can be paid before there is a card.
        ui.onNodeWithText("Pay MVR", substring = true).assertIsNotEnabled()
        back()
        assertEquals(found, model.found)
    }
}
