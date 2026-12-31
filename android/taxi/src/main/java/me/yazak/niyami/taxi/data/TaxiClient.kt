package me.yazak.niyami.taxi.data

import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import me.yazak.niyami.taxi.logic.PaymentOrder
import me.yazak.niyami.taxi.logic.distanceField
import me.yazak.niyami.taxi.logic.isKnown
import me.yazak.niyami.taxi.logic.readPaymentPage
import me.yazak.niyami.taxi.logic.readPolyline
import me.yazak.niyami.taxi.logic.timeField

/** A problem with a message to show. */
open class TaxiError(message: String) : Exception(message)

/** No answer came, so what was asked can have been done or not. */
class NoAnswer : TaxiError("There was no answer. Check your connection and try again.")

/** The number is new, so a name is needed to go on. */
class NoAccount : TaxiError("This number is new. Add your name to continue.")

/** Every driver is busy, which can change in a moment. */
class NoDriver(message: String) : TaxiError(message)

/** The trip was over before it could be cancelled. */
class AlreadyEnded : TaxiError("This trip had already ended.")

class SignedOut : TaxiError("Confirm your number again to continue.")

const val TAXI_SERVER = "https://api.maletaxi.com"
private const val CUSTOMER = "$TAXI_SERVER/api/customer"
private const val VEHICLES = "$TAXI_SERVER/api/api"
private const val ROUTES = "https://osrm.maletaxi.com/route/v1/driving"
private const val SOCKET = "wss://api.maletaxi.com/socket.io/?EIO=4&transport=websocket"
private const val COUNTRY = "+960"

/** The middle of Greater Malé, and how far around it to look for places, in metres. */
private const val AROUND = "4.1950,73.5200"
private const val REACH = 9000
private const val TOKEN = "token"
private val TELLING = Regex("status|cancel|reason|paid", RegexOption.IGNORE_CASE)
private val HERE_NAMES = listOf("UpdateCustomerTripLocation", "UpdateCustomerLiveLocation", "UpdateCustomerLocation")
private val ENDED = Regex("terminal|already (been )?(cancel|complet|ended|finish)", RegexOption.IGNORE_CASE)

/** Malé Taxi's server. Every request names an action, and the answer has a status and data. */
class TaxiClient(private val http: TaxiHttp, private val store: TaxiStore) {
    /** Told how trips went, without anything personal, to find out what the server means. */
    var note: (String) -> Unit = {}

    // Reading it means decrypting, which is too slow for each request.
    @Volatile
    var token: String? = store[TOKEN]
        private set
    private val renewing = Mutex()

    private fun keep(next: String?) {
        token = next
        store[TOKEN] = next
    }

    private suspend fun ask(url: String, fields: Map<String, String>?, token: String?): TaxiReply = try {
        http.send(url, fields, token)
    } catch (_: IOException) {
        throw NoAnswer()
    }

    private fun read(reply: TaxiReply): JsonElement {
        val answer = parse(reply.body)
        val message = answer.text("message")
        return when {
            reply.code == 429 -> throw TaxiError("Too many tries. Wait a moment and try again.")
            // A failure on the way back can follow a request that went through.
            reply.code >= 500 -> throw NoAnswer()
            reply.code !in 200..299 -> throw TaxiError(message ?: "Malé Taxi could not do that. Try again.")
            answer == null -> throw NoAnswer()
            else -> answer
        }
    }

    /** Asks as the signed-in customer, with a new token when the old one is no longer accepted. */
    private suspend fun signed(url: String, fields: Map<String, String>?): JsonElement {
        val used = token ?: throw SignedOut()
        val first = ask(url, fields, used)
        if (!isRefused(first)) return read(first)
        renew(used)
        // It was refused before anything was done, so asking again can't do it twice.
        val second = ask(url, fields, token)
        if (isRefused(second)) throw SignedOut()
        return read(second)
    }

    private fun isRefused(reply: TaxiReply) =
        reply.code == 401 || parse(reply.body).let { !it.isSuccess && it.text("message")?.contains("invalid token", true) == true }

    private suspend fun renew(old: String) = renewing.withLock {
        if (token != old) return@withLock
        val reply = ask("$CUSTOMER/auth/refresh", emptyMap(), old)
        val next = parse(reply.body).content.text("token")
        when {
            reply.code in 200..299 && next != null -> keep(next)
            reply.code >= 500 || reply.code == 429 -> throw NoAnswer()
            else -> throw SignedOut()
        }
    }

    suspend fun renew() {
        renew(token ?: return)
    }

    private suspend fun act(action: String, vararg fields: Pair<String, String?>, url: String = CUSTOMER): JsonElement {
        val sent = mapOf("action" to action) + fields.mapNotNull { (key, value) -> value?.let { key to it } }
        return signed(url, sent)
    }

    private fun JsonElement.orFail(message: String): JsonElement =
        // What it wraps can have failed all the same.
        this["data"].let { inner ->
            val isFailed = inner.text("status")?.lowercase() in setOf("failed", "error")
            if (isSuccess && !isFailed) this else throw TaxiError(inner.text("message") ?: text("message") ?: message)
        }

    // --- Signing in ------------------------------------------------------------------

    private suspend fun open(action: String, vararg fields: Pair<String, String>): JsonElement =
        read(ask(CUSTOMER, mapOf("action" to action) + fields, null))

    /** Sends a code by SMS to someone with an account. */
    suspend fun signIn(phone: String): PendingSignIn {
        val reply = open("CustomerLogin", "email_phone" to phone).orFail("There is no account with this number.")
        val token = (reply.content.text("token") ?: reply.text("token"))?.takeUnless { it == "no_token" }
            ?: throw NoAccount()
        return PendingSignIn(token, reply.content.text("uuid", "customer_uuid") ?: reply.text("uuid", "customer_uuid"), false)
    }

    suspend fun register(name: String, email: String, phone: String, uuid: String): PendingSignIn {
        val reply = open(
            "AddCustomer", "name" to name, "nid" to "", "nationality" to "", "email" to email,
            "phone" to phone, "ccode" to COUNTRY, "uuid" to uuid,
        )
        val token = reply.content.text("token") ?: reply.text("token")
            ?: throw TaxiError(reply.text("message") ?: "The account could not be created.")
        return PendingSignIn(token, reply.content.text("uuid", "customer_uuid") ?: uuid, true)
    }

    suspend fun confirm(pending: PendingSignIn, code: String): Account {
        val reply = if (pending.isNew) {
            open("ChkVcode", "vcode" to code, "token" to pending.token)
        } else {
            open("ValidateOTP", "token" to pending.token, "otp" to code)
        }.orFail("That code is not right.")
        val data = reply.content
        val next = data.text("token") ?: reply.text("token") ?: throw TaxiError("That code is not right.")
        val uuid = data.text("uuid", "customer_uuid") ?: reply.text("uuid", "customer_uuid") ?: pending.uuid
            ?: throw TaxiError("Your account could not be opened. Try again.")
        keep(next)
        return Account(uuid)
    }

    fun signOut() {
        token = null
        store.clear()
    }

    suspend fun account(before: Account): Account {
        val reply = act("CustomerValidateToken", "token" to token, "uuid" to before.uuid).orFail("Your account could not be loaded.")
        val account = readAccount(reply.content["profile_data"] ?: reply.content, before.uuid, before)
        if (readWallet(reply.content["profile_data"] ?: reply.content) != null) return account
        val more = act("GetCustomerInfobyUUID", "customer_uuid" to before.uuid)
        return account.copy(wallet = readWallet(more.content) ?: account.wallet)
    }

    // --- Places ----------------------------------------------------------------------

    /** The areas are the same for everyone, so no account is needed. */
    suspend fun areas(): List<ServiceArea> = readAreas(open("GetServiceAreas").content)

    suspend fun search(text: String): List<PlaceHint> {
        val reply = signed(
            "$TAXI_SERVER/api/maps/places/autocomplete?input=${text.encoded()}&location=$AROUND&radius=$REACH" +
                "&strictbounds=true&language=en&region=mv",
            null,
        )
        return reply["predictions"].list().mapNotNull { hint ->
            PlaceHint(hint.text("place_id") ?: return@mapNotNull null, hint.text("description") ?: return@mapNotNull null)
        }
    }

    suspend fun place(hint: PlaceHint): TaxiPlace {
        val reply = signed("$TAXI_SERVER/api/maps/places/details?place_id=${hint.id.encoded()}&fields=geometry,formatted_address", null)
        val at = reply["result"]["geometry"]["location"]
        val point = TaxiPoint(at.number("lat") ?: throw missing(), at.number("lng") ?: throw missing())
        return TaxiPlace(hint.name.removeSuffix(", Maldives"), point)
    }

    private fun missing() = TaxiError("That place could not be found on the map. Choose it on the map instead.")

    private fun String.encoded() = URLEncoder.encode(this, "UTF-8")

    /** The road through all [points], or null when the route server doesn't know it. */
    suspend fun route(points: List<TaxiPoint>): TaxiRoute? {
        val path = points.joinToString(";") { "${it.lng},${it.lat}" }
        val reply = read(ask("$ROUTES/$path?overview=full&geometries=polyline&steps=false", null, null))
        val route = reply["routes"].list().firstOrNull() ?: return null
        val line = readPolyline(route.text("geometry") ?: return null).ifEmpty { return null }
        return TaxiRoute(line, route.number("distance") ?: 0.0, route.number("duration") ?: 0.0)
    }

    // --- Trips -----------------------------------------------------------------------

    suspend fun vehicles(uuid: String, places: List<TaxiPlace>): List<VehicleType> {
        val from = places.first().point
        val to = places.last().point
        val stops = buildJsonArray {
            for (stop in places.drop(1).dropLast(1)) addJsonObject {
                put("lat", stop.point.lat.toString())
                put("lng", stop.point.lng.toString())
                put("address", stop.name)
            }
        }
        val reply = act(
            "GetNearVehicles", "customer_uuid" to uuid,
            "pick_lat" to "${from.lat}", "pick_lng" to "${from.lng}", "drop_lat" to "${to.lat}", "drop_lng" to "${to.lng}",
            "stops" to stops.toString(), url = VEHICLES,
        ).orFail("The fares could not be loaded.")
        return readVehicles(reply.content)
    }

    private fun trip(uuid: String, places: List<TaxiPlace>): Array<Pair<String, String?>> {
        val from = places.first()
        val to = places.last()
        val points = places.map { it.point }
        val stops = buildJsonArray {
            places.drop(1).dropLast(1).forEachIndexed { index, stop ->
                addJsonObject {
                    put("stop_order", index + 1)
                    put("stop_lat", stop.point.lat)
                    put("stop_lng", stop.point.lng)
                    put("stop_address", stop.name)
                }
            }
        }
        return arrayOf(
            "uuid" to uuid,
            "pick_address" to from.name, "pick_lat" to "${from.point.lat}", "pick_lng" to "${from.point.lng}",
            "drop_address" to to.name, "drop_lat" to "${to.point.lat}", "drop_lng" to "${to.point.lng}",
            "distance" to distanceField(points),
            "payment_method" to "TAP",
            "eta" to timeField(points),
            "stops" to stops.toString(),
        )
    }

    private fun isNoDriver(message: String) =
        listOf("no vehicle", "no driver").any { message.contains(it, true) } ||
            message.contains("available", true) && message.contains("assign", true)

    /**
     * Orders a taxi and returns the trip's number. The [vehicle] is a type's name, or "any".
     * The same [key] can't order a second one.
     */
    suspend fun request(uuid: String, places: List<TaxiPlace>, vehicle: String, key: String): String = try {
        send(uuid, places, vehicle, key)
    } catch (problem: TaxiError) {
        val message = problem.message.orEmpty()
        throw if (problem !is NoAnswer && problem !is SignedOut && isNoDriver(message)) NoDriver(message) else problem
    }

    private suspend fun send(uuid: String, places: List<TaxiPlace>, vehicle: String, key: String): String {
        val reply = act("RequestTrip", *trip(uuid, places), "vehicle_type" to vehicle, "idempotency_key" to key)
            .orFail("The taxi could not be ordered.")
        if (reply.content["ride_requested"] != null && !reply.content.yes("ride_requested")) {
            throw TaxiError(reply.text("message") ?: "The taxi could not be ordered.")
        }
        return readTripId(reply) ?: throw NoAnswer()
    }

    /** [time] is in the Maldives, as 2026-10-01 08:30:00. The [vehicleId] is a type's number, or "any". */
    suspend fun schedule(uuid: String, places: List<TaxiPlace>, vehicleId: String, time: String) {
        val reply = act("ScheduleTrip", *trip(uuid, places), "vehicle_type" to vehicleId, "schedule_datetime" to time)
            .orFail("The taxi could not be booked.")
        if (reply.content["ride_scheduled"] != null && !reply.content.yes("ride_scheduled")) {
            throw TaxiError(reply.text("message") ?: "The taxi could not be booked.")
        }
    }

    /** Null while no driver has taken the trip. */
    suspend fun news(uuid: String, tripId: String): TripNews? =
        readNews(act("GetTripDriverInfo", "customer_uuid" to uuid, "tripid" to tripId))

    /**
     * The status alone, which is also known before and after there is a driver. A trip that ended
     * before a driver took it can be gone from its own reply. The list of trips still has it.
     */
    suspend fun status(uuid: String, tripId: String): String? {
        val info = act("GetTripInfoCustomer", "customer_uuid" to uuid, "tripid" to tripId).content["trip"]
        val status = (info.list().firstOrNull() ?: info).text("status", "ride_status", "trip_status")
        return if (isKnown(status)) status else trips(uuid).find { it.id == tripId }?.status ?: status
    }

    suspend fun cancel(uuid: String, tripId: String, reason: String) {
        val reply = try {
            act("CancelTripCustomer", "customer_uuid" to uuid, "tripid" to tripId, "reason" to reason)
        } catch (problem: TaxiError) {
            throw if (ENDED.containsMatchIn(problem.message.orEmpty())) AlreadyEnded() else problem
        }
        if (ENDED.containsMatchIn(reply.text("message") ?: reply["data"].text("message").orEmpty())) throw AlreadyEnded()
        val done = reply.isSuccess || reply.content.yes("ride_cancelled") || reply.text("status").equals("cancelled", true)
        if (!done) throw TaxiError(reply.text("message") ?: "The trip could not be cancelled.")
    }

    suspend fun trips(uuid: String): List<PastTrip> {
        val data = act(
            "GetCustomerTrips", "customer_uuid" to uuid, "include_scheduled" to "1", "include_future_trips" to "1", "trip_type" to "all",
        ).content
        for (trip in (data as? JsonArray ?: data["trips"]).list().take(8)) note("listed: ${statusesOf(trip)}")
        return readTrips(data)
    }

    private fun statusesOf(trip: JsonElement) = (trip as? JsonObject).orEmpty()
        // Never who, as operators are listed by name.
        .filter { (key, value) -> TELLING.containsMatchIn(key) && !key.endsWith("Name") && !key.endsWith("Id") && value is JsonPrimitive }
        .entries.joinToString { (key, value) -> "$key=${(value as JsonPrimitive).contentOrNull}" }

    /** Which of its names the server knows this by, once one of them worked. */
    private var hereAs: String? = null

    /** Tells where the customer is while a driver is looked for and on the way, as Malé Taxi's own app does all the time. */
    suspend fun hereIam(uuid: String, tripId: String, point: TaxiPoint) {
        for (name in hereAs?.let(::listOf) ?: HERE_NAMES) {
            try {
                act(
                    name, "customer_uuid" to uuid, "tripid" to tripId, "rideid" to tripId,
                    "lat" to "${point.lat}", "lng" to "${point.lng}", "customer_lat" to "${point.lat}", "customer_lng" to "${point.lng}",
                ).orFail("Not taken")
                if (hereAs == null) note("place told as $name")
                hereAs = name
                return
            } catch (problem: TaxiError) {
                if (problem is NoAnswer || problem is SignedOut) return
            }
        }
    }

    suspend fun payFromWallet(tripId: String) {
        act("PayTripWithWallet", "trip_id" to tripId).orFail("The payment did not go through.")
    }

    suspend fun rate(uuid: String, trip: TaxiTrip, vehicle: Int, driver: Int, driving: Int, manner: Int, message: String) {
        act(
            "AddCustomerFeedback", "customer_uuid" to uuid, "tripid" to trip.id,
            "vehicleid" to (trip.driver?.vehicleId ?: trip.driver?.plate ?: "UNKNOWN"),
            // Spelt like this by the server.
            "vehicle_cleanlines" to "$vehicle", "driver_cleanlines" to "$driver",
            "driving" to "$driving", "communication" to "$manner", "message" to message,
        ).orFail("Your rating could not be sent.")
    }

    suspend fun chat(uuid: String, tripId: String): List<ChatMessage> =
        readChat(act("GetTripChatCustomer", "customer_uuid" to uuid, "tripid" to tripId, "trip_id" to tripId).content)

    suspend fun say(uuid: String, tripId: String, message: String) {
        act("SendTripChatCustomer", "customer_uuid" to uuid, "tripid" to tripId, "trip_id" to tripId, "message" to message)
            .orFail("The message could not be sent.")
    }

    // --- Payment ---------------------------------------------------------------------

    /** What has to be agreed to before paying [amount], and how the payment is then made. This charges nothing. */
    suspend fun paymentOrder(path: String, amount: Double): PaymentOrder {
        try {
            renew()
        } catch (_: TaxiError) {
            // The one there is can still be good. If not, the answer says so.
        }
        val sum = String.format(Locale.US, "%.2f", amount)
        val reply = ask("$TAXI_SERVER/api/payment/$path&amount=$sum", null, token ?: throw SignedOut())
        if (reply.code == 401) throw SignedOut()
        if (reply.code !in 200..299) read(reply)
        return readPaymentPage(reply.body, amount) ?: throw TaxiError("Malé Taxi can't take card payments right now.")
    }

    /** Makes the payment at the bank, and returns the address of it there. Only the bank can charge a card for it. */
    suspend fun openPayment(order: PaymentOrder): String {
        val reply = try {
            http.sendJson(order.url, order.body.toString())
        } catch (_: IOException) {
            throw NoAnswer()
        }
        val answer = read(reply)
        return answer.text("url") ?: throw TaxiError("The bank did not open the payment.")
    }

    /** The sites that the bank's page can lead to. */
    suspend fun paymentSites(): Set<String> {
        val reply = read(ask("$TAXI_SERVER/api/payment/allowlist", null, null))
        return reply["allowlist"].list().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() }.toSet()
    }

    // --- Live ------------------------------------------------------------------------

    /**
     * What the server tells about the customer's trips. This speaks Socket.IO, which wraps
     * each message in numbers: 0 opens, 2 and 3 are a ping and its answer, 40 joins and 42 is news.
     */
    fun events(phone: String): Flow<TaxiEvent> = flow {
        var wait = 1_000L
        while (true) {
            val used = token ?: return@flow
            http.socket("$SOCKET&userId=${phone.encoded()}").collect { (text, answer) ->
                when {
                    text.startsWith("0") -> answer("40/ws," + buildJsonObject { put("token", used) })
                    text == "2" -> answer("3")
                    text.startsWith("40/ws") -> wait = 1_000L
                    text.startsWith("42/ws,") -> {
                        val (name, message) = parse(text.drop(6).dropWhile { it.isDigit() }).list().takeIf { it.size >= 2 }
                            ?: return@collect
                        if ((name as? JsonPrimitive)?.contentOrNull == "message") readEvent(message)?.let { emit(it) }
                    }
                }
            }
            // Asking for the trip goes on meanwhile, so there is no hurry.
            delay(wait)
            wait = (wait * 2).coerceAtMost(30_000)
        }
    }
}
