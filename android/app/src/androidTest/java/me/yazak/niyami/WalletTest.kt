package me.yazak.niyami

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import java.time.LocalDate
import me.yazak.niyami.support.NiyamiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WalletTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun ticket(to: String) =
        FlightTicket("MLE", to, "Male", "City $to", "Maldivian", "REF$to", LocalDate.of(2027, 1, 5), "MVR 1,687", true)

    private fun card(to: String) = ui.onNodeWithContentDescription("Maldivian, Male to City $to", substring = true)

    @Test
    fun activeTicketsShowTheNextOnTopAndOpen() {
        val all = mutableStateListOf<FlightTicket>()
        ui.setContent { NiyamiTheme { YourFlights(all) } }
        ui.onNodeWithText("Active tickets").assertIsDisplayed()
        ui.onNodeWithText("Tickets you buy show up here.").assertIsDisplayed()

        val today = LocalDate.now()
        ui.runOnIdle {
            all += listOf(ticket("GAN").copy(date = today.plusDays(9)), ticket("HAQ").copy(date = today.minusDays(1)), ticket("FVM").copy(date = today.plusDays(2)))
        }
        ui.onNodeWithText("Tickets you buy show up here.").assertDoesNotExist()
        // The soonest is on top, and one that is over is in Activity instead.
        card("FVM").assertIsDisplayed()
        card("HAQ").assertDoesNotExist()
        card("FVM").performClick()
        ui.onNodeWithText("Booking reference").assertExists()
        ui.onAllNodesWithText("REFFVM").onFirst().assertExists()
        ui.onNodeWithText("Done").performScrollTo().performClick()
        ui.onNodeWithText("Booking reference").assertDoesNotExist()
        card("FVM").performTouchInput { swipeLeft() }
        card("GAN").assertIsDisplayed().performClick()
        ui.onAllNodesWithText("REFGAN").onFirst().assertExists()
    }

    @Test
    fun activityKeepsWhatIsOverAndCanBeFiltered() {
        val today = LocalDate.now()
        var opened: FlightTicket? = null
        ui.setContent {
            NiyamiTheme {
                Activity(listOf(ticket("GAN").copy(date = today.plusDays(9)), ticket("HAQ").copy(date = today.minusDays(1), confirmed = false)), emptyList(), {}, { opened = it }, {})
            }
        }
        ui.onNodeWithText("Ongoing").assertExists()
        ui.onNodeWithText("Active").assertExists()
        ui.onNodeWithText("Completed").performScrollTo().performClick()
        ui.onNodeWithText("Male – City HAQ").assertDoesNotExist()
        ui.onNodeWithText("Not completed").performClick()
        ui.onNodeWithText("Male – City HAQ").assertExists()
        ui.onNodeWithContentDescription("Filter by service").performClick()
        ui.onNodeWithText("Buses").performClick()
        ui.onNodeWithText("Nothing matches.").assertExists()
        ui.onNodeWithText("Male – City GAN").performScrollTo().performClick()
        ui.runOnIdle { assertEquals("REFGAN", opened?.reference) }
    }

    @Test
    fun newsIsReadOnce() {
        // Whoever uses this phone hasn't read it because of a test.
        val kept = ui.activity.getSharedPreferences("inbox", 0).all["changeLogSeen"] as Int?
        val news = News(ui.activity)
        news.read()
        assertEquals(0, News(ui.activity).unread)
        ui.setContent { NiyamiTheme { Inbox(news) } }
        ui.onNodeWithText(CHANGES.first().title).assertExists()
        ui.activity.getSharedPreferences("inbox", 0).edit().run { if (kept == null) clear() else putInt("changeLogSeen", kept) }.commit()
        assertEquals(CHANGES.map { it.id }.sortedDescending(), CHANGES.map { it.id }.distinct())
    }
}
