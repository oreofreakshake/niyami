package me.yazak.niyami.rtl

import android.app.Application
import androidx.test.runner.AndroidJUnitRunner
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.delay
import me.yazak.niyami.engine.BmlCardPayClient
import me.yazak.niyami.rtl.data.Http
import me.yazak.niyami.rtl.data.OkHttp
import me.yazak.niyami.taxi.TaxiServices

/** Runs the tests with RTL's real data, but answers orders itself. */
class SafeRunner : AndroidJUnitRunner() {
    override fun callApplicationOnCreate(app: Application) {
        RtlServices.makeHttp = SafeRtl::http
        // Never the tickets of whoever uses this phone.
        RtlServices.ticketFolder = "rtl-tickets-test"
        File(app.filesDir, RtlServices.ticketFolder).deleteRecursively()
        RtlServices.makeBank = { SafeRtl.bank() }
        TaxiServices.makeHttp = { SafeTaxi.server }
        TaxiServices.makeBank = { SafeRtl.bank() }
        TaxiServices.makeStore = { SafeTaxi.store }
        super.callApplicationOnCreate(app)
    }
}

object SafeRtl {
    val orders = CopyOnWriteArrayList<String>()

    /** What RTL gives for a paid order. */
    @Volatile var ticket: ByteArray? = null

    /** Where an order is paid. */
    @Volatile var payAt = "https://example.com/pay"

    /** Nothing listens there, so that no test can reach the real bank. */
    @Volatile var bank = { BmlCardPayClient("https://127.0.0.1:1", "https://127.0.0.1:1") }

    fun http(): Http {
        val real = OkHttp()
        return object : Http {
            override suspend fun bytes(url: String, timeout: Long): ByteArray {
                assert("/v1/export/" in url)
                orders += "ticket"
                return ticket ?: throw IOException("No ticket yet")
            }

            override suspend fun send(url: String, body: String?, timeout: Long) = when {
                url.endsWith("/bookticket") -> """{"bookingId":1}""".also { orders += body.orEmpty() }
                url.endsWith("/payment") -> """{"url":"$payAt"}""".also { orders += body.orEmpty() }
                url.endsWith("/reserveFerrySeats") -> """{"resultType":1,"bookingId":7}""".also {
                    orders += "hold $body"
                    delay(300)
                }
                url.endsWith("/getProductConcession") ->
                    """{"bookingStatus":1,"passengers":[{"customerId":"A111111","dnrStatus":1,"concessionStatus":0}]}"""
                url.contains("/update/reservation/") -> "{}".also { orders += "release ${url.substringAfterLast("/")}" }
                url.endsWith("/transaction") ->
                    """{"dnrStatus":1,"url":"$payAt"}""".also { orders += "pay $body" }
                else -> real.send(url, body, timeout)
            }
        }
    }
}
