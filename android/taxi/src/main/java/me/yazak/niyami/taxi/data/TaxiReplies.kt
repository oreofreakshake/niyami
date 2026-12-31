package me.yazak.niyami.taxi.data

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// The server writes the same thing in several ways: names in capitals or not, and numbers as text.

internal fun parse(text: String): JsonElement? = try {
    Json.parseToJsonElement(text)
} catch (_: SerializationException) {
    null
}

internal operator fun JsonElement?.get(vararg names: String): JsonElement? {
    val from = this as? JsonObject ?: return null
    return names.firstNotNullOfOrNull { name ->
        from.entries.find { it.key.equals(name, ignoreCase = true) }?.value?.takeUnless { it is JsonNull }
    }
}

/** What a reply is about. The server often wraps it twice. */
internal val JsonElement?.content: JsonElement? get() = this["data"].let { it["data"] ?: it }

internal fun JsonElement?.text(vararg names: String): String? = names.firstNotNullOfOrNull { name ->
    (this[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeUnless { it.isEmpty() || it.equals("null", true) || it == "N/A" }
}

/** Also reads "MVR 45.00". */
internal fun JsonElement?.number(vararg names: String): Double? = names.firstNotNullOfOrNull { name ->
    text(name)?.let { NUMBER.find(it.replace(",", "")) }?.value?.toDoubleOrNull()
}

private val NUMBER = Regex("""-?\d+(\.\d+)?""")

internal fun JsonElement?.yes(vararg names: String) = names.any { text(it)?.lowercase() in setOf("true", "1", "paid", "yes") }

internal fun JsonElement?.list() = (this as? JsonArray).orEmpty()

private fun JsonElement?.point(lat: List<String>, lng: List<String>): TaxiPoint? {
    val point = TaxiPoint(number(*lat.toTypedArray()) ?: return null, number(*lng.toTypedArray()) ?: return null)
    return point.takeUnless { it.lat == 0.0 && it.lng == 0.0 }
}

internal val JsonElement?.isSuccess get() = yes("success") || text("status").equals("success", ignoreCase = true)

internal fun readAreas(data: JsonElement?) = data["areas"].list().mapNotNull { area ->
    val outline = area["polygon"].list().mapNotNull { corner ->
        val (lat, lng) = corner.list().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() }
            .takeIf { it.size == 2 } ?: return@mapNotNull null
        TaxiPoint(lat, lng)
    }
    ServiceArea(area.text("name").orEmpty(), area.number("regionId")?.toInt() ?: return@mapNotNull null, outline)
}

internal fun readVehicles(data: JsonElement?): List<VehicleType> {
    val items = (data as? JsonArray ?: data["vehicles", "vehicle_types"]).list()
    return items.mapNotNull { item ->
        val fare = item.number("fare_price_total")?.takeIf { it > 0 } ?: return@mapNotNull null
        val name = item.text("type_name") ?: return@mapNotNull null
        val isBookable = item.text("fare_price").let { it != null && it != "0" }
        VehicleType(item.text("type_id") ?: "1", name, fare, item.text("type_capacity"), item.text("type_luggage"), isBookable)
    }
}

internal fun readAccount(profile: JsonElement?, uuid: String, before: Account?) = Account(
    uuid = uuid,
    name = profile.text("name", "full_name") ?: before?.name.orEmpty(),
    phone = profile.text("phone", "mobile", "mobile_number") ?: before?.phone.orEmpty(),
    email = profile.text("email") ?: before?.email.orEmpty(),
    wallet = readWallet(profile) ?: before?.wallet,
)

internal fun readWallet(profile: JsonElement?): Double? =
    profile["wallet"].number("balance") ?: profile.number("wallet", "wallet_balance", "balance", "walletamount", "wallet_amount", "wallete")

/** Null while no driver has taken the trip. */
internal fun readNews(reply: JsonElement?): TripNews? {
    val data = reply.content as? JsonObject ?: return null
    val name = data.text("driver_name")?.takeUnless { it.equals("Unknown Driver", true) } ?: return null
    return TripNews(
        status = data.text("ride_status", "status"),
        driver = Driver(
            name = name,
            phone = data.text("driver_phone"),
            rating = data.text("driver_rating")?.takeUnless { it.toDoubleOrNull() == 0.0 },
            plate = data.text("vehicle_reg_no", "vehicl_reg_no", "vehicl_no", "vehicle_number"),
            car = listOfNotNull(data.text("vehicle_color", "vehicl_color"), data.text("vehicle_model", "vehicl_model"))
                .joinToString(" ").ifEmpty { null },
            vehicleId = data.text("vehicle_id"),
        ),
        pin = data.text("ride_pin"),
        eta = data.text("ride_eta"),
        fare = data.number("ride_fare", "fare")?.takeIf { it > 0 },
        taxi = data.point(
            listOf("ride_vehicle_lat", "driver_lat"),
            listOf("ride_vehicle_lng", "ride_vehicle_long", "driver_lng"),
        ),
        paid = data.yes("is_paid", "payment_status") || reply["data"].yes("is_paid") || reply.yes("is_paid"),
    )
}

/** The trip's number, which comes under several names or by itself. */
internal fun readTripId(reply: JsonElement?): String? {
    val data = reply.content
    return data.text("ride_id", "rideid", "trip_id", "id")
        ?: (data as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() && it.lowercase() !in setOf("true", "false", "null") }
        ?: reply["data"].text("ride_id", "rideid", "trip_id")
        ?: reply.text("ride_id", "trip_id")
}

internal fun readTrips(data: JsonElement?): List<PastTrip> {
    val items = (data as? JsonArray ?: data["trips"]).list()
    return items.mapNotNull { trip ->
        val planned = trip.text("scheduledAt", "schedule_datetime", "scheduled_datetime")
        val from = trip.text("pickAddress", "pickup_address", "pick_address", "from_address") ?: "Unknown place"
        val to = trip.text("dropAddress", "dropoff_address", "drop_address", "to_address", "destination_address") ?: "Unknown place"
        PastTrip(
            id = trip.text("trip_id", "ride_id", "tripid", "id") ?: return@mapNotNull null,
            from = from,
            to = to,
            status = trip.text("status", "trip_status", "ride_status", "request_status")?.lowercase() ?: "pending",
            fare = trip.number("fare", "price", "total_amount")?.takeIf { it > 0 },
            date = planned ?: trip.text("completedAt", "completed_at", "updatedAt", "updated_at", "createdAt", "created_at", "trip_date"),
            scheduled = planned != null,
            why = trip.text("cancelReason", "cancel_reason"),
            cancelledBy = trip.text("cancelledBy", "cancelled_by"),
            places = listOfNotNull(
                trip.point(listOf("pick_lat", "pickup_lat", "pickLat"), listOf("pick_lng", "pickup_lng", "pickLng"))?.let { TaxiPlace(from, it) },
                trip.point(listOf("drop_lat", "dropoff_lat", "dropLat"), listOf("drop_lng", "dropoff_lng", "dropLng"))?.let { TaxiPlace(to, it) },
            ),
        )
    }
}

internal fun readChat(data: JsonElement?): List<ChatMessage> {
    val items = (data as? JsonArray ?: data["chats", "messages"]).list()
    return items.mapNotNull { item ->
        ChatMessage(
            text = item.text("message") ?: return@mapNotNull null,
            mine = item.text("senderType", "sender_type", "from").equals("customer", ignoreCase = true),
            time = item.text("createdAt", "created_at", "date"),
        )
    }
}

internal fun readEvent(message: JsonElement?): TaxiEvent? {
    val data = message["data"] as? JsonObject ?: message
    return TaxiEvent(
        type = message.text("type") ?: return null,
        tripId = data.text("trip_id", "tripId", "ride_id") ?: message.text("trip_id", "tripId"),
        point = data.point(listOf("lat", "latitude"), listOf("lng", "longitude")),
        by = data.text("by"),
        status = data.text("status"),
    )
}
