package me.yazak.niyami.rtl

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import me.yazak.niyami.engine.BmlCardPayClient
import me.yazak.niyami.taxi.data.TaxiHttp
import me.yazak.niyami.taxi.data.TaxiReply
import me.yazak.niyami.taxi.data.TaxiStore

/** Answers for Malé Taxi, where an order would send a real driver. */
object SafeTaxi {
    /** What was asked of Malé Taxi. */
    val asked = CopyOnWriteArrayList<String>()

    val server = object : TaxiHttp {
        override suspend fun send(url: String, fields: Map<String, String>?, token: String?): TaxiReply {
            val action = fields?.get("action") ?: url.substringBefore('?').substringAfter("://").substringAfter('/')
            asked += action
            val answer = when (action) {
                "GetServiceAreas" -> """{"success":true,"data":{"areas":[]}}"""
                "CustomerLogin" -> {
                    val id = if (fields?.get("email_phone") == "7000000") "no_token" else "otp"
                    """{"status":"success","data":{"token":"$id","uuid":"u1"}}"""
                }
                "ValidateOTP" -> """{"status":"success","data":{"token":"session"}}"""
                "GetNearVehicles" -> """{"status":"success","data":{"data":[{"type_id":3,"type_name":"small","fare_price":45,"fare_price_total":45}]}}"""
                "RequestTrip" -> """{"status":"success","data":{"data":{"ride_requested":true,"ride_id":812}}}""".also { delay(300) }
                "CancelTripCustomer" -> """{"status":"success"}"""
                "CustomerValidateToken", "GetCustomerInfobyUUID", "GetCustomerTrips", "GetTripDriverInfo", "GetTripInfoCustomer" ->
                    """{"status":"success","data":{}}"""
                "api/payment/wallet-topup" -> """<div class="terms-box"><strong>Refund terms</strong> No refunds.</div>
                    <script>fetch("https://api.maletaxi.com/api/payment/bml-transaction",{body:JSON.stringify({amount:30,currency:"MVR"})})</script>"""
                else -> return TaxiReply(400, """{"message":"Not in tests"}""")
            }
            return TaxiReply(200, answer)
        }

        override suspend fun sendJson(url: String, json: String): TaxiReply {
            asked += url.substringAfter("://").substringAfter('/')
            return TaxiReply(200, """{"url":"https://${BmlCardPayClient.BML_HOST}/0123456789abcdef01234567"}""")
        }

        override fun socket(url: String) = emptyFlow<Pair<String, (String) -> Unit>>()
    }

    /** Not the phone's own, where someone can be signed in for real. */
    val store = object : TaxiStore {
        private val kept = ConcurrentHashMap<String, String>()

        override fun get(key: String) = kept[key]

        override fun set(key: String, value: String?) {
            if (value == null) kept.remove(key) else kept[key] = value
        }

        override fun clear() = kept.clear()
    }
}
