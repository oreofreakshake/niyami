package me.yazak.niyami.taxi.data

import kotlinx.serialization.Serializable

@Serializable
data class TaxiPoint(val lat: Double, val lng: Double)

@Serializable
data class TaxiPlace(val name: String, val point: TaxiPoint)

/** A place that was found by typing. Without a [point], that is asked for once it is chosen. */
data class PlaceHint(val id: String, val name: String, val point: TaxiPoint? = null)

/** Where taxis drive. Trips can't leave a region, as there is only a ferry between them. */
data class ServiceArea(val name: String, val region: Int, val outline: List<TaxiPoint>)

/** One that isn't [bookable] has a price, but can't be ordered by itself for this trip. */
data class VehicleType(
    val id: String,
    val name: String,
    val fare: Double,
    val seats: String?,
    val luggage: String?,
    val bookable: Boolean = true,
) {
    /** The names that Malé Taxi shows for its own, such as "CAR - Normal". */
    val title: String
        get() {
            val type = name.lowercase()
            return when {
                type == "car" || "normal" in type -> "E-Comfort"
                "small" in type -> "E-Standard"
                else -> name.replaceFirstChar { it.uppercase() }
            }
        }

    /** What fits in it. Luggage is a number, or whether it is allowed. */
    val room: String
        get() {
            val bags = when {
                luggage == null -> null
                luggage.toIntOrNull() != null -> "$luggage bags"
                luggage.equals("allowed", ignoreCase = true) -> "luggage allowed"
                luggage.equals("not_allowed", ignoreCase = true) -> "no luggage"
                else -> luggage.lowercase().replace('_', ' ')
            }
            return listOfNotNull(seats?.let { "$it seats" }, bags).joinToString(" · ")
        }
}

data class TaxiRoute(val points: List<TaxiPoint>, val metres: Double, val seconds: Double)

@Serializable
data class Account(
    val uuid: String,
    val name: String = "",
    val phone: String = "",
    val email: String = "",
    val wallet: Double? = null,
)

/** The way to a new session: the code that was sent by SMS completes it. */
data class PendingSignIn(val token: String, val uuid: String?, val isNew: Boolean)

@Serializable
enum class TripStage { SEARCHING, ASSIGNED, ARRIVED, STARTED, COMPLETED, CANCELLED }

@Serializable
data class Driver(
    val name: String,
    val phone: String? = null,
    val rating: String? = null,
    val plate: String? = null,
    val car: String? = null,
    val vehicleId: String? = null,
)

@Serializable
data class TaxiTrip(
    val id: String,
    val places: List<TaxiPlace>,
    val fare: Double? = null,
    val stage: TripStage = TripStage.SEARCHING,
    val driver: Driver? = null,
    /** The passenger shows this to the driver. */
    val pin: String? = null,
    val eta: String? = null,
    val taxi: TaxiPoint? = null,
    val paid: Boolean = false,
    val cancelledBy: String? = null,
    /** Why it was cancelled, in the server's own words. */
    val why: String? = null,
    /** What was ordered, to order it again. */
    val vehicle: String = "any",
) {
    /** Malé Taxi gave up, as no driver near the pickup was free. */
    val foundNobody get() = stage == TripStage.CANCELLED && (cancelledBy == "nobody" || why?.contains("no_driver") == true)

    /** Nothing about it changes any more. */
    val isOver get() = stage == TripStage.CANCELLED || stage == TripStage.COMPLETED && paid
    val canCancel get() = stage < TripStage.STARTED
    val canPay get() = !paid && fare != null && stage in TripStage.ASSIGNED..TripStage.COMPLETED
}

/** What the server says about a trip that a driver took. */
data class TripNews(
    val status: String?,
    val driver: Driver,
    val pin: String?,
    val eta: String?,
    val fare: Double?,
    val taxi: TaxiPoint?,
    val paid: Boolean,
)

data class PastTrip(
    val id: String,
    val from: String,
    val to: String,
    val status: String,
    val fare: Double?,
    val date: String?,
    val scheduled: Boolean,
    /** Why it was cancelled, when the server says, and by whom. */
    val why: String? = null,
    val cancelledBy: String? = null,
    /** Where it starts and ends, when the server says. */
    val places: List<TaxiPlace> = emptyList(),
) {
    /** A driver has it, so it can be followed. */
    val isUnderWay get() = status in setOf("accepted", "assigned", "arrived", "in_progress", "started")
}

data class ChatMessage(val text: String, val mine: Boolean, val time: String?)

/** Something that happened, as told by the server. */
data class TaxiEvent(val type: String, val tripId: String?, val point: TaxiPoint?, val by: String?, val status: String?)
