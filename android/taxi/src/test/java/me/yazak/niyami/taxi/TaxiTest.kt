package me.yazak.niyami.taxi

import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import me.yazak.niyami.taxi.data.AlreadyEnded
import me.yazak.niyami.taxi.data.NoAccount
import me.yazak.niyami.taxi.data.NoAnswer
import me.yazak.niyami.taxi.data.NoDriver
import me.yazak.niyami.taxi.data.PendingSignIn
import me.yazak.niyami.taxi.data.ServiceArea
import me.yazak.niyami.taxi.data.SignedOut
import me.yazak.niyami.taxi.data.TaxiClient
import me.yazak.niyami.taxi.data.TaxiError
import me.yazak.niyami.taxi.data.TaxiHttp
import me.yazak.niyami.taxi.data.TaxiPlace
import me.yazak.niyami.taxi.data.TaxiPoint
import me.yazak.niyami.taxi.data.TaxiReply
import me.yazak.niyami.taxi.data.TaxiStore
import me.yazak.niyami.taxi.data.TaxiTrip
import me.yazak.niyami.taxi.data.TripStage
import me.yazak.niyami.taxi.data.VehicleType
import me.yazak.niyami.taxi.logic.after
import me.yazak.niyami.taxi.logic.isBackAtMaleTaxi
import me.yazak.niyami.taxi.logic.isBankSite
import me.yazak.niyami.taxi.logic.isTurnedDown
import me.yazak.niyami.taxi.logic.problemWith
import me.yazak.niyami.taxi.logic.readPaymentPage
import me.yazak.niyami.taxi.logic.readPolyline
import me.yazak.niyami.taxi.logic.reasonText
import me.yazak.niyami.taxi.logic.timeField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private class Memory(vararg start: Pair<String, String>) : TaxiStore {
    val kept = mutableMapOf(*start)

    override fun get(key: String) = kept[key]

    override fun set(key: String, value: String?) {
        if (value == null) kept.remove(key) else kept[key] = value
    }

    override fun clear() = kept.clear()
}

private class Sent(val url: String, val fields: Map<String, String>, val token: String?)

private class Fake(val answer: (Sent) -> TaxiReply) : TaxiHttp {
    val sent = mutableListOf<Sent>()
    val said = mutableListOf<String>()
    var heard = emptyList<String>()

    override suspend fun send(url: String, fields: Map<String, String>?, token: String?) =
        Sent(url, fields.orEmpty(), token).also { sent += it }.let(answer)

    override suspend fun sendJson(url: String, json: String) = Sent(url, mapOf("json" to json), null).also { sent += it }.let(answer)

    override fun socket(url: String) = flow { heard.forEach { emit(it to { text: String -> said += text }) } }
}

class TaxiTest {
    private val male = TaxiPlace("Chandhanee Magu", TaxiPoint(4.1755, 73.5093))
    private val stop = TaxiPlace("Airport", TaxiPoint(4.19, 73.529))
    private val hulhumale = TaxiPlace("Hulhumalé", TaxiPoint(4.211, 73.54))

    @Test
    fun ordersWithEverythingTheServerNeeds() = runBlocking {
        val http = Fake { TaxiReply(201, """{"status":"success","data":{"ride_requested":true,"RIDE_ID":812}}""") }
        val id = TaxiClient(http, Memory("token" to "t")).request("u", listOf(male, stop, hulhumale), "small", "k")
        assertEquals("812", id)
        val sent = http.sent.single()
        assertEquals("https://api.maletaxi.com/api/customer", sent.url)
        assertEquals("t", sent.token)
        assertEquals("RequestTrip", sent.fields["action"])
        assertEquals("small", sent.fields["vehicle_type"])
        assertEquals("k", sent.fields["idempotency_key"])
        assertEquals("73.5093", sent.fields["pick_lng"])
        assertEquals("4.211", sent.fields["drop_lat"])
        assertEquals("TAP", sent.fields["payment_method"])
        assertEquals("""[{"stop_order":1,"stop_lat":4.19,"stop_lng":73.529,"stop_address":"Airport"}]""", sent.fields["stops"])
        assertTrue(Regex("""\d\d:\d\d:00""").matches(sent.fields.getValue("eta")))
        assertTrue(Regex("""\d+\.\d\d""").matches(sent.fields.getValue("distance")))
    }

    @Test
    fun aRefusedOrderIsNotATrip() {
        val http = Fake { TaxiReply(200, """{"status":"failed","message":"No vehicle available"}""") }
        val error = assertThrows(TaxiError::class.java) {
            runBlocking { TaxiClient(http, Memory("token" to "t")).request("u", listOf(male, hulhumale), "any", "k") }
        }
        assertEquals("No vehicle available", error.message)
        assertEquals(1, http.sent.size)
    }

    @Test
    fun anOrderWithoutAnAnswerIsNotSentAgain() {
        for (answer in listOf<() -> TaxiReply>({ throw IOException() }, { TaxiReply(502, "<html>") })) {
            val http = Fake { answer() }
            assertThrows(NoAnswer::class.java) {
                runBlocking { TaxiClient(http, Memory("token" to "t")).request("u", listOf(male, hulhumale), "any", "k") }
            }
            assertEquals(1, http.sent.size)
        }
    }

    @Test
    fun readsRepliesThatAreWrappedTwice() = runBlocking {
        var body = """{"status":"success","data":{"status":"success","data":[{"type_id":3,"type_name":"small","fare_price":45,"fare_price_total":45}]}}"""
        val http = Fake { TaxiReply(200, body) }
        val client = TaxiClient(http, Memory("token" to "t"))
        assertEquals(45.0, client.vehicles("u", listOf(male, hulhumale)).single().fare, 0.0)
        body = """{"status":"success","data":{"status":"success","data":{"ride_requested":true,"RIDE_ID":812}}}"""
        assertEquals("812", client.request("u", listOf(male, hulhumale), "any", "k"))
        assertEquals("any", http.sent.last().fields["vehicle_type"])
        body = """{"status":"success","data":{"status":"failed","message":"Balance too low"}}"""
        assertEquals("Balance too low", assertThrows(TaxiError::class.java) { runBlocking { client.payFromWallet("812") } }.message)
    }

    @Test
    fun noticesThatATripEndedByItself() = runBlocking {
        val refusing = Fake { TaxiReply(200, """{"status":"failed","message":"Trip cannot be cancelled (already terminal)"}""") }
        assertThrows(AlreadyEnded::class.java) { runBlocking { TaxiClient(refusing, Memory("token" to "t")).cancel("u", "812", "x") } }
        // The trip's own reply doesn't tell, so the list does.
        val http = Fake {
            val data = if (it.fields["action"] == "GetCustomerTrips") """[{"trip_id":812,"status":"expired"}]""" else "{}"
            TaxiReply(200, """{"status":"success","data":$data}""")
        }
        assertEquals("expired", TaxiClient(http, Memory("token" to "t")).status("u", "812"))
        // One driver who lets it pass is not the end of it.
        for (status in listOf("expired", "REJECTED", "failed")) {
            assertEquals(TripStage.SEARCHING, TripStage.SEARCHING.after(status))
            assertTrue(isTurnedDown(status))
        }
        assertFalse(isTurnedDown("cancelled"))
    }

    @Test
    fun saysWhyATripWasCancelled() = runBlocking {
        val body = """{"status":"success","data":{"data":[{"id":7,"status":"cancelled","cancelReason":"no_driver_in_pickup_area","cancelledBy":"system"}]}}"""
        val past = TaxiClient(Fake { TaxiReply(200, body) }, Memory("token" to "t")).trips("u").single()
        assertEquals("No free driver near the pickup", reasonText(past.why))
        assertEquals("Took another ride", reasonText("took another ride"))
        val trip = TaxiTrip("7", listOf(male, hulhumale), 70.0, TripStage.CANCELLED, why = past.why, cancelledBy = past.cancelledBy)
        assertTrue(trip.foundNobody)
        assertFalse(trip.copy(why = null, cancelledBy = "customer").foundNobody)
    }

    @Test
    fun namesTypesAsMaleTaxiDoes() {
        fun type(name: String, luggage: String?) = VehicleType("1", name, 70.0, "4", luggage)
        assertEquals(listOf("E-Comfort", "E-Standard", "VAN"), listOf("CAR - Normal", "CAR - Small", "VAN").map { type(it, null).title })
        assertEquals(listOf("4 seats · luggage allowed", "4 seats · no luggage", "4 seats · 2 bags", "4 seats"), listOf("ALLOWED", "NOT_ALLOWED", "2", null).map { type("car", it).room })
    }

    @Test
    fun tellsBusyDriversFromOtherRefusals() {
        for ((message, isBusy) in listOf("No vehicle available" to true, "Could not ASSIGN an available car" to true, "Not available" to false)) {
            val http = Fake { TaxiReply(200, """{"status":"failed","message":"$message"}""") }
            val error = assertThrows(TaxiError::class.java) {
                runBlocking { TaxiClient(http, Memory("token" to "t")).request("u", listOf(male, hulhumale), "any", "k") }
            }
            assertEquals(isBusy, error is NoDriver)
        }
    }

    @Test
    fun renewsAnOldSessionOnceAndKeepsTheNewOne() = runBlocking {
        val store = Memory("token" to "old")
        val http = Fake {
            when {
                it.url.endsWith("/auth/refresh") -> TaxiReply(200, """{"success":true,"data":{"token":"new"}}""")
                it.token == "old" -> TaxiReply(401, """{"message":"Unauthorized"}""")
                else -> TaxiReply(200, """{"status":"success","data":[]}""")
            }
        }
        assertTrue(TaxiClient(http, store).trips("u").isEmpty())
        assertEquals(listOf("old", "old", "new"), http.sent.map { it.token })
        assertEquals("new", store["token"])
    }

    @Test
    fun aSessionThatCantBeRenewedEnds() {
        val http = Fake { TaxiReply(401, """{"message":"Unauthorized"}""") }
        assertThrows(SignedOut::class.java) { runBlocking { TaxiClient(http, Memory("token" to "old")).trips("u") } }
    }

    @Test
    fun signsInWithACode() = runBlocking {
        val store = Memory()
        val http = Fake {
            if (it.fields["action"] == "CustomerLogin") {
                TaxiReply(200, """{"status":"success","data":{"token":"otp","uuid":"u1"}}""")
            } else {
                TaxiReply(200, """{"status":"success","data":{"otp_verified":true,"token":"session"}}""")
            }
        }
        val client = TaxiClient(http, store)
        val pending = client.signIn("7771234")
        assertEquals(PendingSignIn("otp", "u1", false), pending)
        assertNull(client.token)
        assertEquals("u1", client.confirm(pending, "123456").uuid)
        assertEquals("session", store["token"])
        assertEquals(mapOf("action" to "ValidateOTP", "token" to "otp", "otp" to "123456"), http.sent.last().fields)
    }

    @Test
    fun aNewNumberIsToldApart() {
        val http = Fake { TaxiReply(200, """{"status":"success","data":{"token":"no_token"}}""") }
        assertThrows(NoAccount::class.java) { runBlocking { TaxiClient(http, Memory()).signIn("7771234") } }
    }

    @Test
    fun readsADriverInEitherSpelling() = runBlocking {
        var body = """{"status":"success","data":"not_assined"}"""
        val client = TaxiClient(Fake { TaxiReply(200, body) }, Memory("token" to "t"))
        assertNull(client.news("u", "1"))
        body = """{"status":"success","is_paid":1,"data":{"RIDE_PIN":"0412","DRIVER_NAME":"Ali","VEHICL_REG_NO":"T1234",
            "RIDE_VEHICLE_LAT":"4.18","RIDE_VEHICLE_LONG":"73.51","RIDE_FARE":"MVR 45.50","RIDE_STATUS":"ARRIVED","driver_rating":null}}"""
        val news = client.news("u", "1")!!
        assertEquals("0412", news.pin)
        assertEquals("T1234", news.driver.plate)
        assertEquals(TaxiPoint(4.18, 73.51), news.taxi)
        assertEquals(45.5, news.fare!!, 0.0)
        assertTrue(news.paid)
        assertNull(news.driver.rating)
    }

    @Test
    fun leavesOutVehiclesWithoutAFare() = runBlocking {
        val body = """{"status":"success","data":[{"type_id":2,"type_name":"car","fare_price":"60","fare_price_total":"60"},
            {"type_id":3,"type_name":"small","fare_price_total":45,"type_capacity":4},{"type_id":4,"type_name":"van","fare_price_total":null}]}"""
        val http = Fake { TaxiReply(200, body) }
        val found = TaxiClient(http, Memory("token" to "t")).vehicles("u", listOf(male, hulhumale))
        // In the order that the server gives them.
        assertEquals(listOf("E-Comfort", "E-Standard"), found.map { it.title })
        assertEquals(listOf(true, false), found.map { it.bookable })
        assertEquals("https://api.maletaxi.com/api/api", http.sent.single().url)
    }

    @Test
    fun speaksTheSocketsLanguage() = runBlocking {
        val http = Fake { TaxiReply(500, "") }
        http.heard = listOf(
            """0{"sid":"a"}""", "2", """40/ws,{"sid":"b"}""", """42/ws,["other",{"type":"x"}]""",
            """42/ws,["message",{"type":"driver_location","data":{"trip_id":5,"lat":4.18,"lng":73.5}}]""",
        )
        val event = TaxiClient(http, Memory("token" to "t")).events("7771234").first()
        assertEquals(listOf("""40/ws,{"token":"t"}""", "3"), http.said)
        assertEquals("driver_location", event.type)
        assertEquals("5", event.tripId)
        assertEquals(TaxiPoint(4.18, 73.5), event.point)
    }

    @Test
    fun aTripNeverGoesBack() {
        assertEquals(TripStage.STARTED, TripStage.STARTED.after("ARRIVED"))
        assertEquals(TripStage.ARRIVED, TripStage.ASSIGNED.after("ARRIVED_PICKUP_LOCATION"))
        assertEquals(TripStage.ASSIGNED, TripStage.ASSIGNED.after("PAID"))
        assertEquals(TripStage.COMPLETED, TripStage.STARTED.after("PAID"))
        assertEquals(TripStage.CANCELLED, TripStage.SEARCHING.after("cancelled"))
        assertEquals(TripStage.COMPLETED, TripStage.COMPLETED.after("CANCELLED"))
        assertEquals(TripStage.SEARCHING, TripStage.SEARCHING.after("something new"))
    }

    @Test
    fun onlyDrivesWhereThereAreRoads() {
        fun square(name: String, region: Int, lat: Double, lng: Double) = ServiceArea(
            name, region, listOf(TaxiPoint(lat, lng), TaxiPoint(lat + 1, lng), TaxiPoint(lat + 1, lng + 1), TaxiPoint(lat, lng + 1)),
        )
        val areas = listOf(square("A", 1, 0.0, 0.0), square("B", 1, 5.0, 5.0), square("C", 2, 9.0, 9.0))
        val (a, b, c) = listOf(TaxiPoint(0.5, 0.5), TaxiPoint(5.5, 5.5), TaxiPoint(9.5, 9.5))
        assertNull(problemWith(listOf(a, b), areas))
        assertTrue(problemWith(listOf(a, c), areas)!!.contains("ferry"))
        assertTrue(problemWith(listOf(a, TaxiPoint(3.0, 3.0), b), areas)!!.startsWith("Stop 1"))
        assertNull(problemWith(listOf(a, c), emptyList()))
    }

    @Test
    fun readsRoutesAndTimes() {
        assertEquals(
            listOf(TaxiPoint(38.5, -120.2), TaxiPoint(40.7, -120.95), TaxiPoint(43.252, -126.453)),
            readPolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@"),
        )
        assertEquals("00:01:00", timeField(listOf(male.point, male.point)))
    }

    /** Malé Taxi's page as it was on 31 December 2026, with only what matters. */
    private val payPage = """<div class="terms-box">
      <strong>Refund terms</strong>
      Refunds will be issued only for payments made in advance.
      Keep the receipt &amp; ask MTCC.
    </div>
    <script>
    const resp=await fetch("https://api.maletaxi.com/api/payment/bml-transaction",{
      method:"POST",
      headers:{"Content-Type":"application/json"},
      body:JSON.stringify({
        amount:30,
        currency:"MVR",
        localId:"TaxiWallet_1",
        redirectUrl:"https://api.maletaxi.com/api/payment/bml-return?payment_id=1&src=topup"
      })
    });</script>"""

    @Test
    fun paysWithoutMaleTaxisPage() = runBlocking {
        val http = Fake {
            when {
                "json" in it.fields -> TaxiReply(200, """{"url":"https://bank.example/pay"}""")
                "wallet-topup" in it.url -> TaxiReply(200, payPage)
                else -> TaxiReply(500, "")
            }
        }
        val client = TaxiClient(http, Memory("token" to "t"))
        val order = client.paymentOrder("wallet-topup?customer_uuid=u", 30.0)
        assertEquals("Refunds will be issued only for payments made in advance. Keep the receipt & ask MTCC.", order.terms)
        // Nothing is made at the bank before the terms are agreed to.
        assertTrue(http.sent.none { "json" in it.fields })
        assertEquals("https://bank.example/pay", client.openPayment(order))
        val sent = http.sent.last()
        assertEquals("https://api.maletaxi.com/api/payment/bml-transaction", sent.url)
        assertEquals(
            """{"amount":30,"currency":"MVR","localId":"TaxiWallet_1","redirectUrl":"https://api.maletaxi.com/api/payment/bml-return?payment_id=1&src=topup"}""",
            sent.fields["json"],
        )
    }

    @Test
    fun refusesAPaymentPageThatIsNotWhatWasAskedFor() {
        assertNull(readPaymentPage(payPage, 45.0))
        assertNull(readPaymentPage(payPage.replace("\"MVR\"", "\"USD\""), 30.0))
        assertNull(readPaymentPage(payPage.replace("api.maletaxi.com/api/payment/bml-transaction", "evil.example/x"), 30.0))
        assertNull(readPaymentPage("<html>Sorry</html>", 30.0))
    }

    @Test
    fun knowsWhereTheBanksPageMayLead() {
        assertTrue(isBackAtMaleTaxi("https://api.maletaxi.com/api/payment/bml-return?payment_id=1"))
        assertTrue(isBackAtMaleTaxi("maletaxi://payment-confirmed?payment_id=1"))
        assertFalse(isBackAtMaleTaxi("https://api.maletaxi.com.evil.example/api"))
        val banks = setOf("bml.com.mv")
        assertTrue(isBankSite("https://pay.bml.com.mv/x?a={b}", banks))
        assertFalse(isBankSite("https://notbml.com.mv/", banks))
        assertFalse(isBankSite("http://bml.com.mv/", banks))
        assertFalse(isBankSite("https://bml.com.mv@evil.example/", banks))
    }
}
