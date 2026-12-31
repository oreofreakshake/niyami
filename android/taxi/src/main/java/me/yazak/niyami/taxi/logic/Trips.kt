package me.yazak.niyami.taxi.logic

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import me.yazak.niyami.taxi.data.ServiceArea
import me.yazak.niyami.taxi.data.TaxiPoint
import me.yazak.niyami.taxi.data.TripStage

fun kilometres(a: TaxiPoint, b: TaxiPoint): Double {
    val lat = Math.toRadians(b.lat - a.lat)
    val lng = Math.toRadians(b.lng - a.lng)
    val part = sin(lat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(lng / 2).pow(2)
    return 2 * 6371 * asin(sqrt(part))
}

private val MIDDLE = TaxiPoint(4.1950, 73.5200)

/** Whether this is in Greater Malé, where the taxis are. */
fun isNearTaxis(point: TaxiPoint) = kilometres(MIDDLE, point) < 9

/** The server wants kilometres with two decimals. */
fun distanceField(points: List<TaxiPoint>) = String.format(Locale.US, "%.2f", length(points))

/** The server wants the time a trip takes as 00:05:00, at 30 km/h. */
fun timeField(points: List<TaxiPoint>): String {
    val minutes = (length(points) / 30 * 60).roundToInt().coerceAtLeast(1)
    return String.format(Locale.US, "%02d:%02d:00", minutes / 60, minutes % 60)
}

private fun length(points: List<TaxiPoint>) = points.zipWithNext().sumOf { (a, b) -> kilometres(a, b) }

/** Reads Google's text for a line, which the route server also uses. */
fun readPolyline(text: String): List<TaxiPoint> = buildList {
    var at = 0
    var lat = 0
    var lng = 0
    fun next(): Int {
        var value = 0
        var shift = 0
        do {
            val part = text[at++].code - 63
            value = value or ((part and 31) shl shift)
            shift += 5
        } while (part >= 32)
        return if (value and 1 == 1) (value shr 1).inv() else value shr 1
    }
    while (at < text.length) {
        lat += next()
        lng += next()
        add(TaxiPoint(lat / 1e5, lng / 1e5))
    }
}

fun ServiceArea.contains(point: TaxiPoint): Boolean {
    var inside = false
    var last = outline.lastOrNull() ?: return false
    for (corner in outline) {
        if (corner.lat > point.lat != last.lat > point.lat &&
            point.lng < (last.lng - corner.lng) * (point.lat - corner.lat) / (last.lat - corner.lat) + corner.lng
        ) {
            inside = !inside
        }
        last = corner
    }
    return inside
}

/** Why taxis can't drive this, or null. Without areas the server decides. */
fun problemWith(points: List<TaxiPoint>, areas: List<ServiceArea>): String? {
    if (areas.isEmpty()) return null
    val found = points.map { point -> areas.find { it.contains(point) } }
    val missing = found.indexOf(null)
    val name = when (missing) {
        -1 -> null
        0 -> "The pickup"
        points.lastIndex -> "The drop-off"
        else -> "Stop $missing"
    }
    return when {
        name != null -> "$name is outside the area where taxis drive: Malé, Hulhumalé, the airport and Villimalé."
        found.distinctBy { it?.region }.size > 1 -> "There is no road between these places. Take a ferry between the islands."
        else -> null
    }
}

/** The server's reasons in words. Customers' and operators' own are shown as they are. */
fun reasonText(why: String?) = when {
    why == null -> null
    "no_driver" in why -> "No free driver near the pickup"
    else -> why.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

private fun wordOf(status: String?) = status?.trim()?.uppercase()?.replace(' ', '_')

/**
 * Whether one driver turned the trip down, or let it pass. Malé Taxi can still offer it to
 * others, so by itself this is not the end of it.
 */
fun isTurnedDown(status: String?) =
    wordOf(status) in setOf("REJECTED", "FAILED", "EXPIRED", "TIMEOUT", "TIMED_OUT", "NO_DRIVER", "NO_DRIVER_FOUND")

/** Whether [status] tells where a trip is. */
fun isKnown(status: String?) =
    isTurnedDown(status) || wordOf(status) in setOf("PENDING", "REQUESTED", "SEARCHING", "PAID") || TripStage.SEARCHING.after(status) != TripStage.SEARCHING

/**
 * The stage after hearing [status]. The server has several words for each, and an old
 * answer can arrive late, so a trip never goes back.
 */
fun TripStage.after(status: String?): TripStage {
    val next = when (wordOf(status)) {
        "ACCEPTED", "ASSIGNED", "ACTIVE", "WAITING" -> TripStage.ASSIGNED
        "ARRIVED", "ARRIVED_PICKUP_LOCATION" -> TripStage.ARRIVED
        "STARTED", "TRIP_STARTED", "IN_PROGRESS", "PROGRESS", "PICKED" -> TripStage.STARTED
        "COMPLETED", "COMPLETE", "FINISHED", "ENDED", "DONE", "CLOSED" -> TripStage.COMPLETED
        // Passengers can also pay before they get in.
        "PAID" -> if (this == TripStage.STARTED) TripStage.COMPLETED else this
        "CANCELLED", "CANCELED" -> TripStage.CANCELLED
        else -> this
    }
    return if (this >= TripStage.COMPLETED) this else maxOf(this, next)
}

fun money(amount: Double) = "MVR " + String.format(Locale.US, if (amount % 1 == 0.0) "%.0f" else "%.2f", amount)
