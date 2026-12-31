package me.yazak.niyami.taxi.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.LocalTaxi
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import me.yazak.niyami.support.Choice
import me.yazak.niyami.support.ChoiceList
import me.yazak.niyami.support.DateSheet
import me.yazak.niyami.support.DialogAction
import me.yazak.niyami.support.FactRow
import me.yazak.niyami.support.FieldRow
import me.yazak.niyami.support.HomeButton
import me.yazak.niyami.support.HomeDialog
import me.yazak.niyami.support.HomeField
import me.yazak.niyami.support.HomeLink
import me.yazak.niyami.support.HomeSheet
import me.yazak.niyami.support.HomeStyle
import me.yazak.niyami.support.HomeTheme
import me.yazak.niyami.support.RoundButton
import me.yazak.niyami.support.RoutePicker
import me.yazak.niyami.support.TextRow
import me.yazak.niyami.support.Theme
import me.yazak.niyami.support.TripEnd
import me.yazak.niyami.support.homeBox
import me.yazak.niyami.support.homeFrame
import me.yazak.niyami.taxi.data.Driver
import me.yazak.niyami.taxi.data.TaxiTrip
import me.yazak.niyami.taxi.data.TripStage
import me.yazak.niyami.taxi.data.VehicleType
import me.yazak.niyami.taxi.logic.money
import me.yazak.niyami.taxi.logic.reasonText

private val SHORT = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH)

/** Follows the open trip while the app is on screen, whatever else is open. */
@Composable
fun FollowTrip(model: TaxiModel) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val id = model.trip?.id
    LaunchedEffect(id, model.trip?.isOver, lifecycle) {
        if (id != null && model.trip?.isOver == false) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.follow() }
    }
}

/** What there is to do about a taxi, shown over the map or beside it. [code] gives the three characters that stand for a place. */
@Composable
fun TaxiPanel(model: TaxiModel, code: (String) -> String, modifier: Modifier = Modifier) {
    LaunchedEffect(Unit) { model.findTrip() }
    HomeTheme { Column(modifier.fillMaxWidth()) {
        val trip = model.trip
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            when {
                model.identifying -> Identify(model)
                model.onMap -> OnMap(model)
                trip != null -> Trip(model, trip)
                model.search != null -> Searching(model)
                else -> Plan(model, code)
            }
        }
        if (!model.identifying && !model.onMap && trip == null && model.search == null) OrderButton(model)
    } }
}

@Composable
internal fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = Theme.heading(20), color = HomeStyle.ink)

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = Theme.sans(14, FontWeight.Normal), color = HomeStyle.dim)

@Composable
internal fun Problem(text: String?, modifier: Modifier = Modifier.padding(horizontal = Theme.gutter, vertical = 6.dp)) {
    if (text != null) {
        Text(
            text,
            modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = Theme.caption,
            color = HomeStyle.bad,
        )
    }
}

@Composable
internal fun MainButton(text: String, busy: Boolean, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) =
    HomeButton(text, modifier, enabled, busy, onClick)

@Composable
private fun OnMap(model: TaxiModel) {
    BackHandler(onBack = model::stopTapping)
    Column(Modifier.padding(horizontal = Theme.gutter, vertical = 16.dp), Arrangement.spacedBy(HomeStyle.gap)) {
        Title("Tap the map")
        Quiet(
            model.tapped?.name ?: when (model.choosing) {
                0 -> "Tap where the taxi should pick you up."
                model.places.lastIndex -> "Tap where you want to go."
                else -> "Tap where the taxi should stop."
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondButton("Cancel", Modifier.weight(1f), true, model::stopTapping)
            HomeButton("Use this place", Modifier.weight(1f), model.tapped != null, onClick = model::confirmTap)
        }
    }
}

internal fun placeLabel(index: Int, count: Int) = when (index) {
    0 -> "From"
    count - 1 -> "To"
    else -> "Stop $index"
}

/** The trip, put together with the same boxes as one by bus or ferry. */
@Composable
private fun Plan(model: TaxiModel, code: (String) -> String) = Column(
    Modifier.padding(start = Theme.gutter, end = Theme.gutter, top = 12.dp),
    Arrangement.spacedBy(HomeStyle.gap),
) {
    val last = model.places.lastIndex
    val hasEnds = model.places.first() != null && model.places.last() != null
    val ready = model.chosen != null
    Row(verticalAlignment = Alignment.CenterVertically) {
        Title("Where to?", Modifier.weight(1f))
        if (hasEnds) StopsButton(model)
        if (model.places.any { it != null }) TextButton(model::startOver) { Text("Clear") }
        RoundButton(Icons.Outlined.Person, "Your taxi account") { if (model.account == null) model.identify() else model.open(TaxiPage.ACCOUNT) }
    }
    if (model.booked) Quiet("Your taxi is booked. A driver is assigned shortly before the time.")
    fun end(index: Int) = model.places[index].let { place -> TripEnd(placeLabel(index, last + 1), place?.name?.let(code), place?.name ?: "Choose") { model.choose(index) } }
    RoutePicker(end(0), end(last), "Swap", model.places.any { it != null }, model::swap)
    if (hasEnds) {
        FieldRow {
            WhenField(model)
            model.vehicles?.takeIf { it.isNotEmpty() }?.let { TypeField(model, it) }
        }
    }
    if (ready) {
        val vehicles = model.vehicles
        when {
            model.account == null -> SeeFares(model)
            vehicles == null && model.error == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(12.dp))
            vehicles?.isEmpty() == true -> Quiet("No taxis are available for this trip right now.")
        }
    }
    Problem(model.error, Modifier)
    if (ready && model.account != null && model.vehicles.let { if (it == null) model.error != null else it.isEmpty() }) {
        FilledTonalButton(model::loadFares, Modifier.align(Alignment.CenterHorizontally)) { Text("Try again") }
    }
}

/** Always in view, below the types of taxi that scroll. */
@Composable
private fun OrderButton(model: TaxiModel) {
    val fare = model.fare.takeIf { model.chosen != null && model.account != null }
    if (fare != null) {
        val what = model.vehicle?.let { "${it.title} · ${money(fare)}" } ?: "any taxi · from ${money(fare)}"
        val action = if (model.time == null) "Order" else "Book"
        MainButton("$action $what", model.busy, modifier = Modifier.padding(horizontal = Theme.gutter, vertical = 8.dp)) {
            model.order()
        }
    }
}

/** What is known without an account, and the way to the rest. */
@Composable
private fun SeeFares(model: TaxiModel) {
    Column(verticalArrangement = Arrangement.spacedBy(HomeStyle.gap), horizontalAlignment = Alignment.CenterHorizontally) {
        model.route?.let { Quiet(String.format(Locale.US, "%.1f km · about %d min", it.metres / 1000, ceil(it.seconds / 60).toInt())) }
        MainButton("See fares", false, model.error == null, onClick = model::identify)
    }
}

/** Any taxi or one type, with their fares. */
@Composable
private fun RowScope.TypeField(model: TaxiModel, vehicles: List<VehicleType>) {
    var open by remember { mutableStateOf(false) }
    val icon = rememberVectorPainter(Icons.Outlined.LocalTaxi)
    val choices = listOf(Choice<VehicleType?>(null, "Any available", icon, "No model or luggage requirement", "from ${money(vehicles.minOf { it.fare })}")) +
        vehicles.map { Choice<VehicleType?>(it, it.title, icon, it.room.ifEmpty { null }, money(it.fare)) }
    HomeField("Taxi", icon, choices.find { it.value == model.vehicle }?.title ?: "Choose") { open = true }
    if (open) HomeSheet("Taxi", { open = false }) {
        ChoiceList(choices, isSelected = { it == model.vehicle }) {
            model.vehicle = it
            open = false
        }
    }
}

/** The stops on the way. */
@Composable
private fun StopsButton(model: TaxiModel) {
    var open by remember { mutableStateOf(false) }
    val count = model.places.size - 2
    TextButton({ if (count == 0) model.addStop() else open = true }) { Text(if (count == 0) "Add a stop" else if (count == 1) "1 stop" else "$count stops") }
    if (open && count > 0) HomeSheet("Stops", { open = false }) {
        model.places.forEachIndexed { index, place ->
            if (index != 0 && index != model.places.lastIndex) Row(Modifier.fillMaxWidth().homeBox(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Quiet(placeLabel(index, model.places.size))
                    Text(place?.name ?: "Choose", style = Theme.sans(15, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                RoundButton(Icons.Outlined.Close, "Remove ${placeLabel(index, model.places.size)}") { model.removeStop(index) }
            }
        }
        if (model.places.size < MAX_PLACES) HomeButton("Add a stop") {
            open = false
            model.addStop()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RowScope.WhenField(model: TaxiModel) {
    var day by remember { mutableStateOf<LocalDate?>(null) }
    var open by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val today = LocalDate.now(MALDIVES)
    val start = remember { LocalDateTime.now(MALDIVES).plusHours(4) }
    HomeField("Pickup time", rememberVectorPainter(Icons.Outlined.Schedule), model.time?.format(SHORT) ?: "Now") { open = true }
    if (open) HomeSheet("Pickup time", { open = false }) {
        ChoiceList(
            listOf(Choice(false, "Now"), Choice(true, "Later", detail = model.time?.format(SHORT) ?: "Choose a day and time")),
            isSelected = { it == (model.time != null) },
        ) { later ->
            open = false
            if (later) choosing = true else model.time = null
        }
    }
    if (choosing) DateSheet("Pickup day", "Next", start.toLocalDate(), today, onClose = { choosing = false }) { day = it }
    day?.let { chosen ->
        HomeSheet("Pickup time", { day = null }) {
            val clock = rememberTimePickerState(start.hour, 0, is24Hour = true)
            Quiet("Time in the Maldives.")
            TimeInput(clock, Modifier.align(Alignment.CenterHorizontally))
            HomeButton("Done") {
                model.time = chosen.atTime(clock.hour, clock.minute)
                model.clearError()
                day = null
            }
        }
    }
}

// --- The open trip -------------------------------------------------------------------

/** The order is being sent, again and again while every driver is busy. */
@Composable
private fun Searching(model: TaxiModel) {
    val search = model.search ?: return
    if (search.gaveUp) return NoDriverFound(model, model::stopSearch)
    Column(Modifier.padding(start = Theme.gutter, end = Theme.gutter, top = 16.dp), Arrangement.spacedBy(HomeStyle.gap)) {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Title("Searching for nearby drivers")
            Quiet(if (search.attempt == 1) search.places.last().name else "Every driver is busy. Trying again, ${search.attempt} of $TRIES.")
        }
        LinearProgressIndicator(Modifier.fillMaxWidth())
        FactRow("Fare", money(search.fare))
        HomeLink(if (search.stopping) "Cancelling…" else "Cancel", enabled = !search.stopping, onClick = model::stopSearch)
    }
}

@Composable
private fun NoDriverFound(model: TaxiModel, onBack: () -> Unit, onAgain: () -> Unit = model::searchAgain) {
    Column(Modifier.padding(horizontal = Theme.gutter, vertical = 16.dp), Arrangement.spacedBy(HomeStyle.gap)) {
        Title("No driver nearby")
        Quiet("Malé Taxi found no free driver near your pickup. Search again in a moment, or go back to change the trip.")
        Problem(model.error, Modifier)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondButton("Go back", Modifier.weight(1f), !model.busy, onBack)
            HomeButton("Search again", Modifier.weight(1f), !model.busy, onClick = onAgain)
        }
    }
}

@Composable
private fun Trip(model: TaxiModel, trip: TaxiTrip) {
    if (trip.foundNobody) return NoDriverFound(model, model::planAgain, model::orderAgain)
    if (trip.stage == TripStage.SEARCHING && model.waitedLong) return NoDriverFound(model, model::goBack)
    var cancelling by rememberSaveable { mutableStateOf(false) }
    var paying by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(start = Theme.gutter, end = Theme.gutter, top = 16.dp), Arrangement.spacedBy(HomeStyle.gap)) {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Title(
                when (trip.stage) {
                    TripStage.SEARCHING -> "Searching for nearby drivers"
                    TripStage.ASSIGNED -> "Your driver is on the way"
                    TripStage.ARRIVED -> "Your driver is here"
                    TripStage.STARTED -> "On the way"
                    TripStage.COMPLETED -> if (trip.paid) "You have arrived" else "You have arrived. Please pay."
                    TripStage.CANCELLED -> if (trip.cancelledBy == "ended") "The trip has ended" else "The trip was cancelled"
                },
            )
            Quiet(trip.places.last().name)
        }
        if (trip.stage == TripStage.SEARCHING) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (trip.stage == TripStage.CANCELLED) {
            Quiet(
                when (trip.cancelledBy) {
                    "driver" -> "The driver cancelled it."
                    "admin", "operator" -> "Malé Taxi cancelled it."
                    "ended" -> "Malé Taxi had already closed it. Your trips can show more."
                    else -> reasonText(trip.why) ?: "You can order another taxi."
                },
            )
        }
        val driver = trip.driver
        if (driver != null && trip.stage in TripStage.ASSIGNED..TripStage.STARTED) DriverRow(model, driver)
        if (trip.pin != null && trip.stage in TripStage.ASSIGNED..TripStage.ARRIVED) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Quiet("PIN to give the driver", Modifier.weight(1f))
                Text(trip.pin, style = Theme.heading(24))
            }
        }
        if (trip.fare != null && trip.stage != TripStage.CANCELLED) FactRow(if (trip.paid) "Paid" else "Fare", money(trip.fare))
        Problem(model.error, Modifier)
        if (trip.canPay) MainButton("Pay", model.busy) { paying = true }
        if (trip.stage == TripStage.COMPLETED && trip.paid) Rate(model)
        if (trip.canCancel) HomeLink("Cancel the trip", enabled = !model.busy) { cancelling = true }
        // Without a fare there is nothing here to pay with, and no other way out.
        if (trip.stage == TripStage.COMPLETED && !trip.paid && trip.fare == null) HomeLink("Close", onClick = model::closeTrip)
        if (trip.stage == TripStage.CANCELLED) MainButton("Done", false, onClick = model::closeTrip)
    }
    if (cancelling && trip.canCancel) {
        CancelDialog(trip.stage == TripStage.SEARCHING, { cancelling = false }) {
            cancelling = false
            model.cancel(it)
        }
    }
    if (paying && trip.canPay) PayDialog(model, trip) { paying = false }
}

@Composable
private fun DriverRow(model: TaxiModel, driver: Driver) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(driver.name, style = Theme.sans(16, FontWeight.SemiBold))
                if (driver.rating != null) {
                    Icon(Icons.Filled.Star, "Rated", Modifier.padding(start = 8.dp, end = 2.dp).size(16.dp))
                    Quiet(driver.rating)
                }
            }
            Quiet(listOfNotNull(driver.plate, driver.car).joinToString(" · "))
        }
        RoundButton(Icons.AutoMirrored.Outlined.Chat, "Message the driver") { model.open(TaxiPage.CHAT) }
        if (driver.phone != null) {
            RoundButton(Icons.Outlined.Call, "Call the driver") {
                try {
                    context.startActivity(Intent(Intent.ACTION_DIAL, "tel:${driver.phone.filter { it.isDigit() || it == '+' }}".toUri()))
                } catch (_: ActivityNotFoundException) {
                    // A tablet without a way to call. Messages still work.
                }
            }
        }
    }
}

private val REASONS = listOf(
    "Driver is taking too long", "Found alternative transport", "Driver is not responding", "Wrong vehicle type", "Other reason",
)

@Composable
private fun CancelDialog(searching: Boolean, onClose: () -> Unit, onCancel: (String) -> Unit) {
    if (searching) return HomeDialog(
        "Cancel the trip?", "No driver has taken it yet.",
        listOf(DialogAction("Cancel trip") { onCancel("Customer cancelled before driver assignment") }),
        cancel = "Keep trip", onCancel = onClose,
    )
    HomeDialog("Cancel the trip?", "Tell the driver why.", cancel = "Keep trip", onCancel = onClose) {
        ChoiceList(REASONS.map { Choice(it, it) }, onPick = onCancel)
    }
}

@Composable
private fun PayDialog(model: TaxiModel, trip: TaxiTrip, onClose: () -> Unit) {
    val fare = trip.fare ?: return
    val wallet = model.account?.wallet
    val hasEnough = wallet != null && wallet >= fare
    HomeSheet("Pay ${money(fare)}", onClose) {
        ChoiceList(
            listOf(
                Choice(true, "Card", rememberVectorPainter(Icons.Outlined.CreditCard)),
                Choice(
                    false, "Wallet", rememberVectorPainter(Icons.Outlined.AccountBalanceWallet),
                    if (wallet == null) null else if (hasEnough) money(wallet) else "${money(wallet)}, which is not enough",
                ),
            ),
        ) { byCard ->
            if (byCard || hasEnough) {
                onClose()
                if (byCard) model.payByCard() else model.payFromWallet()
            }
        }
        Quiet("To pay by QR, scan the code on the driver's screen with your BML app. It shows here once it is paid.")
    }
}

/** The quieter of two buttons side by side. */
@Composable
private fun SecondButton(text: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) =
    OutlinedButton(onClick, modifier.heightIn(min = 52.dp), enabled) { Text(text, style = Theme.sans(16, FontWeight.Medium), color = HomeStyle.ink) }

@Composable
private fun Rate(model: TaxiModel) {
    var vehicle by rememberSaveable { mutableIntStateOf(5) }
    var driver by rememberSaveable { mutableIntStateOf(5) }
    var driving by rememberSaveable { mutableIntStateOf(5) }
    var manner by rememberSaveable { mutableIntStateOf(5) }
    var message by rememberSaveable { mutableStateOf("") }
    Stars("Clean vehicle", vehicle) { vehicle = it }
    Stars("Clean driver", driver) { driver = it }
    Stars("Driving", driving) { driving = it }
    Stars("Communication", manner) { manner = it }
    Column(Modifier.homeFrame()) { TextRow("Message (optional)", message, { message = it }, capitalization = KeyboardCapitalization.Sentences) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondButton("Skip", Modifier.weight(1f), !model.busy, model::closeTrip)
        HomeButton("Send rating", Modifier.weight(1f), !model.busy, onClick = { model.rate(vehicle, driver, driving, manner, message.trim()) })
    }
}

@Composable
private fun Stars(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        for (star in 1..5) {
            IconButton({ onChange(star) }, Modifier.size(40.dp)) {
                Icon(if (star <= value) Icons.Filled.Star else Icons.Outlined.StarOutline, "$label: $star of 5", tint = HomeStyle.sky)
            }
        }
    }
}
