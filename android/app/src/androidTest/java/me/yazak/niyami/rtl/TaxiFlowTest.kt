package me.yazak.niyami.rtl

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.yazak.niyami.support.NiyamiTheme
import me.yazak.niyami.taxi.data.TaxiPlace
import me.yazak.niyami.taxi.data.TaxiPoint
import me.yazak.niyami.taxi.ui.TaxiCheckout
import me.yazak.niyami.taxi.ui.TaxiModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaxiFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val male = TaxiPlace("Chandhanee Magu", TaxiPoint(4.1755, 73.5093))
    private val hulhumale = TaxiPlace("Hulhumalé", TaxiPoint(4.211, 73.54))

    @Test
    fun plansWithoutAnAccountAndOrdersOnce() {
        ui.mainClock.autoAdvance = false
        lateinit var taxi: TaxiModel
        fun main(work: () -> Unit) = ui.runOnUiThread(work)
        fun waitFor(what: String, isTrue: () -> Boolean) {
            val end = System.currentTimeMillis() + 15_000
            while (System.currentTimeMillis() < end) {
                var done = false
                main { done = isTrue() }
                if (done) return
                ui.mainClock.advanceTimeBy(100)
                Thread.sleep(50)
            }
            throw AssertionError("Waited too long for $what")
        }
        ui.setContent { NiyamiTheme { RtlApp(onClose = {}, onFlights = {}) } }
        main { ViewModelProvider(ui.activity)[RtlModel::class.java].openPage(Mode.TAXIS) }

        main {
            taxi = ViewModelProvider(ui.activity)[TaxiModel::class.java]
            taxi.signOut()
            SafeTaxi.asked.clear()
            taxi.choose(0)
            taxi.set(male)
            taxi.choose(1)
            taxi.set(hulhumale)
        }
        waitFor("the road to be asked for") { SafeTaxi.asked.any { it.startsWith("route/") } && "GetServiceAreas" in SafeTaxi.asked }
        main {
            assertNull(taxi.error)
            assertFalse("GetNearVehicles" in SafeTaxi.asked)
            // A stop that is not chosen after all goes away again, and swapping turns the trip around.
            taxi.addStop()
            assertEquals(3, taxi.places.size)
            taxi.back()
            assertEquals(listOf(male, hulhumale), taxi.chosen)
            taxi.swap()
            assertEquals(listOf(hulhumale, male), taxi.chosen)
            taxi.swap()
            taxi.identify()
            taxi.signIn("7000000")
        }
        waitFor("a name to be asked for") { taxi.isNew && !taxi.busy }
        main {
            taxi.askName(false)
            taxi.signIn("7771234")
        }
        waitFor("the code to be asked for") { taxi.pending != null && !taxi.busy }
        main { taxi.confirm("123456", "", "7771234") }
        // The trip that was planned before goes on by itself.
        waitFor("the fares") { taxi.vehicles?.size == 1 && !taxi.busy }
        main {
            assertFalse(taxi.identifying)
            assertEquals(listOf(male, hulhumale), taxi.chosen)
            repeat(2) { taxi.order() }
        }
        waitFor("the trip") { taxi.trip != null && !taxi.busy }
        main {
            assertEquals("812", taxi.trip?.id)
            assertEquals(1, SafeTaxi.asked.count { it == "RequestTrip" })
            taxi.cancel("Other reason")
        }
        waitFor("the trip to be cancelled") { taxi.trip == null && !taxi.busy }
        main {
            assertTrue("CancelTripCustomer" in SafeTaxi.asked)
            taxi.topUp(30.0)
        }
        waitFor("the refund terms") { taxi.checkout?.step == TaxiCheckout.Step.TERMS }
        main {
            assertEquals("No refunds.", taxi.checkout?.terms)
            assertFalse("api/payment/bml-transaction" in SafeTaxi.asked)
            taxi.checkout?.agree()
        }
        // There is no bank in tests, and no page is shown instead.
        waitFor("the bank to be tried") { taxi.checkout?.step == TaxiCheckout.Step.FAILED }
        main {
            assertTrue("api/payment/bml-transaction" in SafeTaxi.asked)
            assertFalse(taxi.payment!!.isPaid)
            taxi.closePayment()
            assertNull(taxi.payment)
        }
    }
}
