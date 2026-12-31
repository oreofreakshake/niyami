package me.yazak.niyami

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.People
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import me.yazak.niyami.support.*
import me.yazak.niyami.support.ActiveTicket
import me.yazak.niyami.support.ActiveTickets
import me.yazak.niyami.support.CountRow
import me.yazak.niyami.support.DateSheet
import me.yazak.niyami.support.FactRow
import me.yazak.niyami.support.FieldRow
import me.yazak.niyami.support.HomeButton
import me.yazak.niyami.support.HomeField
import me.yazak.niyami.support.HomeSheet
import me.yazak.niyami.support.HomeStyle
import me.yazak.niyami.support.LocalActiveTickets
import me.yazak.niyami.support.PlaceList
import me.yazak.niyami.support.PlaceOption
import me.yazak.niyami.support.Theme
import me.yazak.niyami.support.TripField
import me.yazak.niyami.support.homeBox

private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy")

/** "Malé City (MLE)" is only Malé here, as its code is above it. */
internal fun cityName(airport: String?) = airport?.replace(Regex("""\s*\([^)]*\)"""), "")?.removeSuffix(" City")?.trim()?.ifEmpty { null }

@Composable
fun Search(b: Booking) {
    var dialog by remember { mutableStateOf("") }
    val ready = b.airports.isNotEmpty()
    val calendar = rememberVectorPainter(Icons.Outlined.CalendarMonth)
    RoutePicker(
        TripEnd("From", b.from, cityName(b.airports[b.from])) { if (ready) dialog = "From" },
        TripEnd("To", b.to, cityName(b.airports[b.to])) { if (ready) dialog = "To" },
        "Swap",
    ) {
        if (b.from in b.routes[b.to].orEmpty()) {
            val temp = b.from
            b.from = b.to
            b.to = temp
        }
    }
    val depart = if (b.departPicked) b.date.format(DAY) else "Select date"
    FieldRow {
        TripField("Trip", b.round, "One way", "Return") { b.round = !b.round }
        HomeField("Passengers", rememberVectorPainter(Icons.Outlined.People), b.counts.sum().let { if (it == 1) "1 Person" else "$it People" }) { dialog = "Travellers" }
    }
    FieldRow {
        HomeField("Departing on", calendar, depart, showsArrow = !b.round) { dialog = "Departure" }
        if (b.round) HomeField("Returning on", calendar, if (b.returnPicked) b.end.format(DAY) else "Select date") { dialog = "Return" }
    }
    Box(Modifier.morph("action")) {

        when {
            ready -> HomeButton("Search Flights", enabled = b.to in b.destinations && b.nationality.length == 2) {
                // Never searches for a day that nobody chose.
                when {
                    !b.departPicked -> dialog = "Departure"
                    b.round && !b.returnPicked -> dialog = "Return"
                    else -> b.search()
                }
            }
            b.unreachable -> HomeButton("Try again") { b.open() }
            else -> HomeButton("Connecting to Maldivian…", enabled = false) {}
        }
    }
    if (b.unreachable) Text("Can't reach Maldivian. Check your connection.", color = HomeStyle.dim, fontSize = 14.sp)
    LocalActiveTickets.current?.invoke(Modifier.padding(top = 14.dp)) ?: YourFlights(b.tickets.all)
    if (dialog == "Departure")
        DateSheet("Departure", "Done", b.date, LocalDate.now(), onClose = { dialog = "" }, onChange = b::departOn)
    else if (dialog == "Return")
        DateSheet("Return", "Done", maxOf(b.end, b.date), b.date, onClose = { dialog = "" }, onChange = b::returnOn)
    else if (dialog == "Travellers")
        HomeSheet("Travellers", { dialog = "" }) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Adults", "Children", "Infants").forEachIndexed { i, name ->
                    CountRow(name, b.counts[i], (if (i == 0) 1 else 0)..listOf(9, 8, b.counts[0])[i]) {
                        b.counts[i] = it
                        // An infant sits with an adult.
                        b.counts[2] = minOf(b.counts[0], b.counts[2])
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Nationality", style = Theme.sans(13, FontWeight.Normal), color = HomeStyle.dim)
                BasicTextField(
                    b.nationality,
                    { b.nationality = it.filter(Char::isLetter).uppercase().take(2) },
                    Modifier.fillMaxWidth().semantics { contentDescription = "Nationality" },
                    singleLine = true,
                    textStyle = Theme.body.copy(color = HomeStyle.ink),
                    decorationBox = { field ->
                        Box(Modifier.fillMaxWidth().homeBox()) {
                            if (b.nationality.isEmpty()) Text("Country code, like MV", style = Theme.body, color = HomeStyle.dim)
                            field()
                        }
                    },
                )
            }
            HomeButton("Done") { dialog = "" }
        }
    else if (dialog.isNotEmpty())
        HomeSheet(dialog, { dialog = "" }, isFull = true) {
            val from = dialog == "From"
            PlaceList(
                (if (from) b.routes.keys.sortedBy { b.airports[it] } else b.destinations).map { code ->
                    // The airline's names end in the code, which has its own box here.
                    PlaceOption(code, code, b.airports[code].orEmpty().replace("($code)", "").trim())
                },
                if (from) b.from else b.to,
            ) { code ->
                if (from) {
                    b.from = code
                    if (b.to !in b.destinations) b.to = b.destinations.firstOrNull().orEmpty()
                } else b.to = code
                dialog = ""
            }
        }
}

@Composable
fun Results(b: Booking) {
    if (b.offers.isEmpty()) {
        Title("No flights")
        Text(
            if (b.engine.page == "FDCT") "No flights on that date. Try another day."
            else "The engine returned ${b.engine.page} with no priced offers."
        )
        return
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        listOf("Stops", "Airlines", "Cabin Class", "Times").forEach {
            Text(
                "$it  ⌄",
                Modifier.background(Paper, CircleShape).padding(16.dp, 10.dp),
                fontSize = 14.sp,
            )
        }
    }
    if (b.round) Text("Return bookings are unavailable.")
    b.offers.forEachIndexed { i, fare ->
        FareCard(b, fare, strong = i == 0, open = { b.select(fare) }.takeIf { !b.round && fare.flight.isNotBlank() })
    }
}

/** A fare as a boarding pass. */
@Composable
fun FareCard(b: Booking, fare: Fare, strong: Boolean, open: (() -> Unit)? = null) {
        val colors =
            if (strong) listOf(Color(0xff8e95f2), Color(0xff6670ec)) else listOf(Paper, Paper)
        CompositionLocalProvider(LocalContentColor provides if (strong) Paper else Ink) {
            Row(
                Modifier.fillMaxWidth()
                    .clip(Round)
                    .background(Brush.linearGradient(colors))
                    .drawWithContent {
                        drawContent()
                        val x = size.width - 92.dp.toPx()
                        val inset = 14.dp.toPx()
                        drawLine(
                            if (strong) Paper.copy(alpha = .4f) else Gray,
                            Offset(x, inset),
                            Offset(x, size.height - inset),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect =
                                PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
                        )
                        drawCircle(Gray, 9.dp.toPx(), Offset(x, 0f))
                        drawCircle(Gray, 9.dp.toPx(), Offset(x, size.height))
                    }
                    .then(if (open == null) Modifier else Modifier.clickable(onClick = open))
                    .padding(vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    Modifier.weight(1f).padding(horizontal = 18.dp),
                    Arrangement.spacedBy(12.dp),
                ) {
                    Line {
                        Title(b.from, 24)
                        Icon(Icons.Default.Flight, null, Modifier.rotate(90f))
                        Title(b.to, 24)
                    }
                    Line {
                        listOf(b.from, b.to).forEach {
                            Text(
                                b.airports[it].orEmpty(),
                                Modifier.weight(1f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                textAlign =
                                    if (it == b.from) androidx.compose.ui.text.style.TextAlign.Start
                                    else androidx.compose.ui.text.style.TextAlign.End,
                            )
                        }
                    }
                    val stroke = if (strong) Paper.copy(alpha = .4f) else Gray
                    Canvas(Modifier.fillMaxWidth().height(1.dp)) {
                        drawLine(
                            stroke,
                            androidx.compose.ui.geometry.Offset.Zero,
                            androidx.compose.ui.geometry.Offset(size.width, 0f),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect =
                                PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
                        )
                    }
                    Line {
                        Column {
                            Text("Price", fontSize = 12.sp)
                            Title(fare.price, 16)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Class", fontSize = 12.sp)
                            Title("Economy", 16)
                        }
                    }
                }
                Column(
                    Modifier.width(92.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Default.Flight,
                        null,
                        Modifier.size(40.dp)
                            .background(if (strong) Paper.copy(alpha = .22f) else Wash, CircleShape)
                            .padding(10.dp)
                            .rotate(90f),
                    )
                    Title("Maldivian", 11)
                    if ((fare.seats.toIntOrNull() ?: 6) <= 5)
                        Text("${fare.seats} left", fontSize = 11.sp)
                }
            }
        }
}

@Composable
private fun FlightCard(ticket: FlightTicket, modifier: Modifier = Modifier, open: (() -> Unit)? = null) =
    WalletCard(
        ticket.airline,
        when {
            !ticket.confirmed -> "NOT CONFIRMED"
            ticket.date < LocalDate.now() -> "PAST"
            else -> "ACTIVE"
        },
        rememberVectorPainter(Icons.Default.Flight),
        ticket.from to ticket.to,
        ticket.cityFrom to ticket.cityTo,
        "Date" to ticket.day,
        "Booking" to ticket.reference,
        modifier,
        turn = 90f,
        onClick = open,
    )

/** What shows of it under the search. */
@Composable
internal fun FlightTicket.active(onOpen: () -> Unit) = ActiveTicket(
    reference + date, airline, day, from to to, cityFrom to cityTo, rememberVectorPainter(Icons.Default.Flight),
    price.ifEmpty { "Booking $reference" }, turn = 90f, onOpen = onOpen,
)

/** The booked flights that are still to come, with a sheet for each. */
@Composable
internal fun YourFlights(kept: List<FlightTicket>, modifier: Modifier = Modifier) {
    var opened by remember { mutableStateOf<FlightTicket?>(null) }
    ActiveTickets(kept.filter { it.date >= LocalDate.now() }.sortedBy { it.date }.map { it.active { opened = it } }, modifier.padding(top = 14.dp))
    opened?.let { FlightSheet(it) { opened = null } }
}

@Composable
internal fun FlightSheet(ticket: FlightTicket, onClose: () -> Unit) = HomeSheet("Your flight", onClose) {
    FlightCard(ticket)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (ticket.price.isNotEmpty()) FactRow("Fare", ticket.price)
        FactRow("Booking reference", ticket.reference)
        FactRow("Date", ticket.day)
        if (!ticket.confirmed) FactRow("Status", "Paid, not confirmed yet")
    }
    HomeButton("Done", onClick = onClose)
}
