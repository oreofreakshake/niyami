package me.yazak.niyami

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import me.yazak.niyami.rtl.ServiceTab
import me.yazak.niyami.rtl.domain.BoughtTicket
import me.yazak.niyami.rtl.domain.Service
import me.yazak.niyami.rtl.trip
import me.yazak.niyami.rtl.validity
import me.yazak.niyami.support.Choice
import me.yazak.niyami.support.ChoiceList
import me.yazak.niyami.support.HomeSheet
import me.yazak.niyami.support.HomeStyle
import me.yazak.niyami.support.Theme

private enum class Kind(val plural: String) { FLIGHT("Flights"), BUS("Buses"), FERRY("Ferries") }

private enum class Outcome(val title: String) { COMPLETED("Completed"), NOT_COMPLETED("Not completed") }

private enum class Ending(val title: String, val icon: ImageVector, val color: Color) {
    PAID("Completed", Icons.Default.CheckCircle, Color(0xFF1B7F4B)),
    UNPAID("Not paid", Icons.Default.RemoveCircle, HomeStyle.dim),

    /** Paid, but the airline hasn't issued it. */
    UNSURE("Not confirmed", Icons.Default.Error, Color(0xFFA8650A)),
}

private class Trip(
    val kind: Kind,
    val title: String,
    val ending: Ending,
    /** It can still be used, or is still to be sorted out. */
    val isOngoing: Boolean,
    /** What it says under its title: until when it can be used, or when it was bought. */
    val moment: String,
    val price: String,
    val reference: String,
    val order: Long,
    val onOpen: (() -> Unit)?,
)

private val MALDIVES: ZoneId = ZoneId.of("Indian/Maldives")
private val BOUGHT = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.UK).withZone(MALDIVES)

/** Every ticket this phone bought or tried to: those that can still be used, and then the rest. */
@Composable
internal fun Activity(
    flights: List<FlightTicket>,
    rides: List<BoughtTicket>,
    onStart: (ServiceTab) -> Unit,
    onFlight: (FlightTicket) -> Unit,
    onRide: (BoughtTicket) -> Unit,
) {
    val today = LocalDate.now()
    val now = System.currentTimeMillis()
    val all = flights.map {
        Trip(
            Kind.FLIGHT, "${it.cityFrom.ifEmpty { it.from }} – ${it.cityTo.ifEmpty { it.to }}",
            if (it.confirmed) Ending.PAID else Ending.UNSURE, it.date >= today, it.day, it.price, it.reference,
            it.date.atStartOfDay(MALDIVES).toInstant().toEpochMilli(), { onFlight(it) },
        )
    } + rides.map {
        val isOngoing = it.paid && !it.expired(now)
        Trip(
            if (it.service == Service.BUS) Kind.BUS else Kind.FERRY, it.trip(), if (it.paid) Ending.PAID else Ending.UNPAID, isOngoing,
            if (isOngoing) it.validity() else BOUGHT.format(Instant.ofEpochMilli(it.boughtAt)), it.price.orEmpty(), it.id,
            if (isOngoing) it.until ?: it.boughtAt else it.boughtAt, { onRide(it) }.takeIf { _ -> it.paid },
        )
    }
    // What comes first is on top, and of what is over the latest is.
    val ongoing = all.filter { it.isOngoing }.sortedBy { it.order }
    val past = all.filter { !it.isOngoing }.sortedByDescending { it.order }
    HomePage("Activity") {
        if (all.isEmpty()) return@HomePage NothingOngoing(onStart)
        Column {
            Heading("Ongoing", Modifier.padding(top = 4.dp, bottom = 8.dp))
            if (ongoing.isEmpty()) NothingOngoing(onStart) else ongoing.forEach { TripRow(it) }
            if (past.isNotEmpty()) Past(past)
        }
    }
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = Theme.sans(19, FontWeight.SemiBold), color = HomeStyle.ink)

@Composable
private fun NothingOngoing(onStart: (ServiceTab) -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
    ActivityArt()
    Text(
        "You don't have any active tickets. Book a trip to get started.",
        Modifier.widthIn(max = 270.dp), HomeStyle.dim, style = Theme.sans(14, FontWeight.Normal), textAlign = TextAlign.Center,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        StartLink("Flights") { onStart(ServiceTab.FLIGHTS) }
        Box(Modifier.size(4.dp).background(HomeStyle.dim, CircleShape))
        StartLink("Bus and ferry") { onStart(ServiceTab.RTL) }
    }
}

@Composable
private fun StartLink(text: String, onClick: () -> Unit) = Box(Modifier.heightIn(min = 44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp), Alignment.Center) {
    Text(text, style = Theme.sans(15, FontWeight.SemiBold), color = HomeStyle.sky)
}

@Composable
private fun Past(past: List<Trip>) {
    var outcome by rememberSaveable { mutableStateOf<Outcome?>(null) }
    var kind by rememberSaveable { mutableStateOf<Kind?>(null) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.padding(top = 28.dp), verticalAlignment = Alignment.CenterVertically) {
        Heading("Past", Modifier.weight(1f))
        IconButton({ filtering = true }, Modifier.semantics { stateDescription = kind?.plural ?: "Everything" }) {
            Icon(Icons.Default.Tune, "Filter by service", tint = if (kind == null) HomeStyle.ink else HomeStyle.sky)
        }
    }
    Row(Modifier.padding(top = 4.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp)) {
        for (choice in Outcome.entries) {
            val isOn = choice == outcome
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier.heightIn(min = 34.dp).clip(shape).background(if (isOn) HomeStyle.ink else HomeStyle.page).border(1.dp, if (isOn) HomeStyle.ink else HomeStyle.line, shape)
                    .selectable(isOn, role = Role.Button) { outcome = choice.takeIf { !isOn } }.padding(horizontal = 14.dp),
                Alignment.Center,
            ) { Text(choice.title, style = Theme.sans(13, FontWeight.Medium), color = if (isOn) Color.White else HomeStyle.ink) }
        }
    }
    val shown = past.filter { (outcome == null || (outcome == Outcome.COMPLETED) == (it.ending == Ending.PAID)) && (kind == null || it.kind == kind) }
    if (shown.isEmpty()) Text("Nothing matches.", style = Theme.sans(14, FontWeight.Normal), color = HomeStyle.dim)
    shown.forEach { TripRow(it) }
    if (filtering) HomeSheet("Show", { filtering = false }) {
        ChoiceList(
            listOf(Choice<Kind?>(null, "Everything", rememberVectorPainter(Icons.Default.GridView))) + Kind.entries.map { Choice(it, it.plural, it.painter()) },
            isSelected = { it == kind },
        ) {
            kind = it
            filtering = false
        }
    }
}

@Composable
private fun Kind.painter() = when (this) {
    Kind.FLIGHT -> rememberVectorPainter(Icons.Default.Flight)
    Kind.BUS -> painterResource(me.yazak.niyami.rtl.R.drawable.ic_bus)
    Kind.FERRY -> painterResource(me.yazak.niyami.rtl.R.drawable.ic_boat)
}

/** The plane is drawn flying up, and travels to the right here. */
private val Kind.turn get() = if (this == Kind.FLIGHT) 90f else 0f

@Composable
private fun TripRow(trip: Trip) = Column {
    HorizontalDivider(color = HomeStyle.line)
    Row(
        Modifier.fillMaxWidth().then(if (trip.onOpen == null) Modifier else Modifier.clickable(role = Role.Button, onClick = trip.onOpen)).padding(vertical = 14.dp).semantics(mergeDescendants = true) {},
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Box(Modifier.size(92.dp).background(HomeStyle.sky, RoundedCornerShape(14.dp)), Alignment.Center) {
            Icon(trip.kind.painter(), null, Modifier.size(40.dp).rotate(trip.kind.turn), tint = Color.White)
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
            Text(trip.title, style = Theme.sans(16, FontWeight.SemiBold), color = HomeStyle.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(trip.moment, style = Theme.sans(13, FontWeight.Normal), color = HomeStyle.dim)
            if (trip.price.isNotEmpty()) Text(trip.price, style = Theme.sans(14, FontWeight.SemiBold), color = HomeStyle.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(trip.ending.icon, null, Modifier.size(15.dp), tint = trip.ending.color)
                Text(if (trip.isOngoing && trip.ending == Ending.PAID) "Active" else trip.ending.title, style = Theme.sans(13, FontWeight.Medium), color = trip.ending.color)
            }
            // To ask about a payment nobody has confirmed.
            if (trip.ending == Ending.UNSURE) Text("Booking ${trip.reference}", style = Theme.sans(12, FontWeight.Normal), color = HomeStyle.dim)
        }
        if (trip.onOpen != null) Icon(Icons.Default.ChevronRight, null, tint = HomeStyle.dim)
    }
}

/** For when there are no active tickets: a blank one with a plane, a bus and a ferry around it. */
@Composable
private fun ActivityArt() = Box(Modifier.padding(vertical = 12.dp).size(240.dp, 184.dp).clearAndSetSemantics {}, Alignment.Center) {
    Box(Modifier.size(176.dp).background(HomeStyle.wash, CircleShape))
    Column(
        Modifier.rotate(-8f).size(122.dp, 142.dp).shadow(10.dp, RoundedCornerShape(18.dp), spotColor = Color(0xFF1287D3))
            .background(Brush.linearGradient(listOf(Color(0xFF46BAF9), Color(0xFF1287D3))), RoundedCornerShape(18.dp)).padding(16.dp),
    ) {
        Box(Modifier.size(54.dp, 8.dp).background(Color.White, CircleShape))
        Spacer(Modifier.height(10.dp))
        Box(Modifier.size(82.dp, 8.dp).background(Color.White.copy(alpha = .6f), CircleShape))
        Canvas(Modifier.padding(vertical = 15.dp).fillMaxWidth().height(1.5.dp)) {
            drawLine(Color.White.copy(alpha = .8f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), size.height, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
        }
        Icon(Icons.Default.QrCode2, null, Modifier.align(Alignment.CenterHorizontally).size(46.dp), tint = Color.White)
    }
    ArtTile(Kind.FLIGHT, 60.dp, 10f, 72.dp, (-58).dp)
    ArtTile(Kind.BUS, 66.dp, -10f, (-80).dp, 38.dp)
    ArtTile(Kind.FERRY, 54.dp, 8f, 74.dp, 56.dp)
}

@Composable
private fun ArtTile(kind: Kind, size: Dp, turn: Float, x: Dp, y: Dp) = Box(
    Modifier.offset(x, y).rotate(turn).size(size).shadow(6.dp, RoundedCornerShape(size * .3f)).background(Color.White, RoundedCornerShape(size * .3f)),
    Alignment.Center,
) { Icon(kind.painter(), null, Modifier.size(size * .46f).rotate(kind.turn), tint = HomeStyle.sky) }
