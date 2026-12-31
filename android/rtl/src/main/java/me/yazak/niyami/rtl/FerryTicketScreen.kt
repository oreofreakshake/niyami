package me.yazak.niyami.rtl

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.People
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import me.yazak.niyami.rtl.R
import me.yazak.niyami.rtl.domain.Boat
import me.yazak.niyami.rtl.domain.BookingRules
import me.yazak.niyami.rtl.domain.FerryJourney
import me.yazak.niyami.rtl.domain.FerryOrder
import me.yazak.niyami.rtl.domain.FerryTrip
import me.yazak.niyami.rtl.domain.Line
import me.yazak.niyami.rtl.domain.Now
import me.yazak.niyami.rtl.domain.Passenger
import me.yazak.niyami.rtl.domain.PassengerCheck
import me.yazak.niyami.rtl.domain.PassengerProblem
import me.yazak.niyami.rtl.domain.PassengerType
import me.yazak.niyami.rtl.domain.isEmail
import me.yazak.niyami.rtl.domain.island
import me.yazak.niyami.rtl.domain.nextSailing
import me.yazak.niyami.rtl.domain.phoneNumber
import me.yazak.niyami.rtl.domain.priceOf
import me.yazak.niyami.rtl.domain.problemsWith
import me.yazak.niyami.rtl.domain.suggestSeats
import me.yazak.niyami.rtl.domain.title
import me.yazak.niyami.rtl.domain.withoutDetours
import me.yazak.niyami.support.BottomAction
import me.yazak.niyami.support.CountRow
import me.yazak.niyami.support.DateRow
import me.yazak.niyami.support.DateSheet
import me.yazak.niyami.support.FieldRow
import me.yazak.niyami.support.FormSection
import me.yazak.niyami.support.HomeButton
import me.yazak.niyami.support.HomeField
import me.yazak.niyami.support.HomeLink
import me.yazak.niyami.support.HomeSheet
import me.yazak.niyami.support.PickerRow
import me.yazak.niyami.support.RowDivider
import me.yazak.niyami.support.TextRow
import me.yazak.niyami.support.Theme

/** RTL opens sailings about a month ahead. */
private const val DAYS_AHEAD = 31L

enum class FerryStep(@StringRes val label: Int) { SAILING(R.string.sailing), SEATS(R.string.seats), PEOPLE(R.string.passengers) }

/** Seats that RTL holds. [key] is what they are for: another choice needs another booking. */
class Held(val id: Long, val key: Any, val until: Long)

class Paying(val url: String, val key: Any)

/** What is chosen and typed for one booking. It is only kept in memory. */
@Stable
class FerryForm(val line: Line, val rules: BookingRules, trips: List<FerryTrip>?) {
    /** A round trip calls at an island twice. */
    val islands = line.stops.distinctBy { it.id }
    var step by mutableStateOf(FerryStep.SAILING)
    var from by mutableStateOf(islands.first())
    var to by mutableStateOf(islands.last())

    /** Null is the next day that the ferry sails. */
    var date by mutableStateOf<LocalDate?>(null)
    var trips by mutableStateOf(trips)
    var counts by mutableStateOf(mapOf(rules.types.first().code to 1))
        private set
    var journey by mutableStateOf<FerryJourney?>(null)
    var seats by mutableStateOf(emptyList<List<Int>>())
    var people by mutableStateOf(emptyList<Passenger>())
    var email by mutableStateOf("")
    var phone by mutableStateOf("")
    var problems by mutableStateOf(emptyMap<Int, PassengerProblem>())
    var checked by mutableStateOf(false)

    /** Lower fares to choose from, once RTL has offered them. */
    var offers by mutableStateOf<PassengerCheck?>(null)
    var wantedIds by mutableStateOf(emptySet<String>())
    val wanted get() = offers?.discounts.orEmpty().filter { it.idNumber in wantedIds }
    var held: Held? = null
    var paying: Paying? = null

    fun count(type: PassengerType) = counts[type.code] ?: 0

    val seated get() = rules.types.filter { it.hasSeat }.sumOf(::count)

    fun day(now: Now) = date ?: trips?.let { nextSailing(it, now, from.name)?.date } ?: now.date

    fun setCount(type: PassengerType, count: Int) {
        counts = counts + (type.code to count)
    }

    fun choose(next: FerryJourney) {
        journey = next
        seats = next.boats.map { suggestSeats(it.free, seated) }
        // Keeps what was typed for the passengers that stay.
        val old = people.groupBy { it.type.code }
        var shared = 0
        people = rules.types.flatMap { type ->
            List(count(type)) { index ->
                val person = old[type.code]?.getOrNull(index) ?: Passenger(type, idType = rules.idTypes.first().id)
                person.copy(with = if (type.hasSeat) -1 else shared++)
            }
        }
        problems = emptyMap()
        offers = null
        step = FerryStep.SEATS
    }

    fun change(index: Int, person: Passenger) {
        people = people.mapIndexed { at, old -> if (at == index) person else old }
        problems = problems - index
        offers = null
        wantedIds = emptySet()
    }

    /** What to send to RTL, or null with [problems] when something is not right. */
    fun order(now: Now): FerryOrder? {
        checked = true
        val tidied = people.map {
            it.copy(
                name = it.name.trim().replace(Regex("""\s+"""), " "),
                idNumber = it.idNumber.trim().uppercase(Locale.ROOT),
                born = it.born.takeIf { _ -> it.needsBirthDate },
            )
        }
        problems = problemsWith(tidied, rules, now.date)
        val number = phoneNumber(phone)
        val chosen = journey
        if (problems.isNotEmpty() || number == null || !isEmail(email.trim()) || chosen == null) return null
        return FerryOrder(codeOf(from.id), codeOf(to.id), chosen, seats, tidied, email.trim(), number)
    }
}

private fun codeOf(stopId: String) = stopId.removePrefix("atoll-ferry-")

/** Books an atoll ferry: a sailing, seats, and who is travelling. It is paid for on RTL's own page. */
@Composable
fun FerryTicketScreen(line: Line, trips: List<FerryTrip>?, now: Now, model: RtlModel) {
    val rules = rememberLoaded("ferry rules") { model.ferries.rules() }
    val data = rules.data ?: return Show(rules, stringResource(R.string.loading_tickets)) {}
    val form = remember(line.id, data) { model.ferryForm(line, data, trips) }
    LaunchedEffect(trips) { form.trips = trips }
    BackHandler(form.step != FerryStep.SAILING || model.ordering) { if (!model.ordering) goBack(form, model) }

    val scroll = rememberScrollState()
    LaunchedEffect(form.step) { scroll.scrollTo(0) }
    LaunchedEffect(form.problems) { if (form.problems.isNotEmpty()) scroll.animateScrollTo(0) }
    val busy = model.ordering
    Column(Modifier.fillMaxSize()) {
        Steps(form.step)
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = Theme.gutter, vertical = 16.dp),
            Arrangement.spacedBy(20.dp),
        ) {
            when (form.step) {
                FerryStep.SAILING -> SailingStep(form, now, model)
                FerryStep.SEATS -> SeatStep(form)
                FerryStep.PEOPLE -> PeopleStep(form, now, model)
            }
        }
        when (form.step) {
            FerryStep.SAILING -> Unit
            FerryStep.SEATS -> BottomAction(
                stringResource(R.string.continue_),
                onClick = { form.step = FerryStep.PEOPLE },
                enabled = form.seats.all { it.size == form.seated },
            )
            FerryStep.PEOPLE -> BottomAction(
                stringResource(R.string.continue_to_payment),
                onClick = { form.order(now)?.let { model.order(form, it) } },
                busy = busy,
            )
        }
    }
}

private fun goBack(form: FerryForm, model: RtlModel) {
    model.clearOrderError()
    if (form.step == FerryStep.PEOPLE) model.release(form)
    form.step = FerryStep.entries[form.step.ordinal - 1]
}

@Composable
private fun Steps(step: FerryStep) {
    Row(Modifier.padding(horizontal = Theme.gutter, vertical = 4.dp), Arrangement.spacedBy(6.dp)) {
        for (item in FerryStep.entries) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(4.dp).background(if (item <= step) Theme.accent else Theme.line, CircleShape))
                Text(stringResource(item.label), style = Theme.caption, color = if (item == step) Theme.ink else Theme.inkDim)
            }
        }
    }
}

@Composable
private fun StepTitle(text: String) =
    Text(text, Modifier.semantics { heading() }, style = Theme.heading(20), color = Theme.ink)

@Composable
private fun SailingStep(form: FerryForm, now: Now, model: RtlModel) {
    Problem(model.orderError?.text())
    val spots = form.islands.map { stop -> island(stop.name).let { Spot(stop.id, it.name, it.atoll) } }
    fun stopOf(spot: Spot) = form.islands.first { it.id == spot.id }
    fun turn() {
        form.from = form.to.also { form.to = form.from }
    }
    PlacePicker(
        spots.find { it.id == form.from.id },
        spots.find { it.id == form.to.id },
        spots, spots,
        canSwap = true,
        onSwap = ::turn,
        onFrom = { if (it.id == form.to.id) turn() else form.from = stopOf(it) },
        onTo = { if (it.id == form.from.id) turn() else form.to = stopOf(it) },
    )
    val date = form.day(now)
    val all = form.counts.values.sum()
    var sheet by remember { mutableStateOf<SailingSheet?>(null) }
    FieldRow {
        HomeField(stringResource(R.string.passengers), rememberVectorPainter(Icons.Outlined.People), pluralStringResource(R.plurals.people, all, all)) { sheet = SailingSheet.PEOPLE }
        HomeField(stringResource(R.string.departing_on), rememberVectorPainter(Icons.Outlined.CalendarMonth), date.format(TILE_DATE)) { sheet = SailingSheet.DATE }
    }
    HomeLink(stringResource(R.string.times)) { model.open(Screen.Route(form.line.id, timetable = true, full = true)) }
    form.trips?.takeIf { it.isNotEmpty() }?.let { Muted(stringResource(R.string.ferry_sails, form.line.number, daysText(it))) }
    when (sheet) {
        SailingSheet.PEOPLE -> HomeSheet(stringResource(R.string.passengers), { sheet = null }, close = stringResource(R.string.close)) {
            Column { Travellers(form) }
            HomeButton(stringResource(R.string.done)) { sheet = null }
        }
        SailingSheet.DATE -> DateSheet(
            stringResource(R.string.date), stringResource(R.string.done), date, now.date, now.date.plusDays(DAYS_AHEAD), { sheet = null },
        ) { form.date = it }
        null -> Unit
    }
    val counts = form.counts
    val from = codeOf(form.from.id)
    val to = codeOf(form.to.id)
    // Seats go to others all the time.
    val journeys = rememberLoaded("$from $to $date $counts", every = 60_000) { model.ferries.journeys(from, to, date, counts) }
    StepTitle(stringResource(R.string.sailings_on, formatDate(date)))
    Show(journeys, stringResource(R.string.looking_for_sailings)) { found ->
        val first = now.date.atStartOfDay().plusMinutes(now.minutes + form.rules.closesMinutes.toLong())
        val list = withoutDetours(found.filter { it.leaves >= first }, form.seated)
        if (list.isEmpty()) Notice(stringResource(R.string.no_sailings), stringResource(R.string.no_sailings_detail))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val best = list.firstOrNull { it.left >= form.seated }
            for (journey in list) JourneyCard(form, journey, strong = journey == best) { form.choose(journey) }
        }
    }
}

private enum class SailingSheet { PEOPLE, DATE }

private val TILE_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)

@Composable
private fun Travellers(form: FerryForm) {
    val all = form.counts.values.sum()
    val shared = all - form.seated
    form.rules.types.forEachIndexed { index, type ->
        val count = form.count(type)
        // Each of those without a seat shares one, and somebody has to have a seat.
        val least = if (type.hasSeat) (count - form.seated + maxOf(shared, 1)).coerceAtLeast(0) else 0
        val more = all < form.rules.maxPassengers && (type.hasSeat || shared < form.seated)
        CountRow(
            if (type.name == "Regular") stringResource(R.string.passengers) else stringResource(R.string.passenger_types, type.name),
            count,
            least..(if (more) count + 1 else count),
            help = type.maxAge?.let { stringResource(R.string.lap, it) },
        ) { form.setCount(type, it) }
    }
}

@Composable
private fun JourneyCard(form: FerryForm, journey: FerryJourney, strong: Boolean, onChoose: () -> Unit) {
    val full = journey.left < form.seated
    val (from, to) = tripOf(form)
    val left = if (journey.left == 0) stringResource(R.string.sold_out) else stringResource(R.string.left, journey.left)
    val changes = journey.boats.drop(1).map { island(it.from).name }
    val and = stringResource(R.string.and)
    BoardingPass(
        names = codes(from, to),
        details = Ends(from, to),
        labels = Ends(stringResource(R.string.paid_price), stringResource(R.string.leaves_arrives)),
        values = Ends(money(journey.fare), "${journey.leaves.toLocalTime()} – ${journey.arrives.toLocalTime()}"),
        stub = journey.routes(form.line.number),
        boat = true,
        strong = strong,
        modifier = Modifier.alpha(if (full) 0.5f else 1f),
        note = if (changes.isEmpty()) left else stringResource(R.string.change_at, changes.joinToString(and)) + "\n" + left,
        onClick = onChoose.takeUnless { full },
    )
}

@Composable
private fun SeatStep(form: FerryForm) {
    val journey = form.journey ?: return
    val count = form.seated
    journey.boats.forEachIndexed { index, boat ->
        val chosen = form.seats[index]
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StepTitle(stringResource(R.string.from_to, island(boat.from).name, island(boat.to).name))
            Muted(
                stringResource(
                    R.string.boat_times,
                    formatDate(boat.leaves.toLocalDate()),
                    boat.leaves.toLocalTime(),
                    boat.arrives.toLocalTime(),
                    waitText(boat.minutes),
                ),
            )
            SeatMap(boat, chosen) { seat ->
                // Choosing one too many moves the seat that was chosen first.
                val next = if (seat in chosen) chosen - seat else (chosen + seat).takeLast(count)
                form.seats = form.seats.mapIndexed { at, old -> if (at == index) next else old }
            }
        }
    }
    TicketStub(form.line, seatsText(form), money(journey.fare), tripOf(form), journey.routes(form.line.number))
}

/** The way being travelled, which can be the other way than the route is named. */
private fun tripOf(form: FerryForm) = island(form.from.name).name to island(form.to.name).name

/** The seats on each boat, or how many are still to be chosen. */
@Composable
private fun seatsText(form: FerryForm): String {
    val count = form.seated
    val missing = form.seats.sumOf { count - it.size }
    if (missing > 0) return pluralStringResource(R.plurals.choose_seats, missing, missing)
    val and = stringResource(R.string.and)
    return pluralStringResource(R.plurals.chosen_seats, count, form.seats.joinToString(and) { it.sorted().joinToString() })
}

/** RTL's boats have three seats on each side of the aisle, and the last two at the back on the right. */
@Composable
private fun SeatMap(boat: Boat, chosen: List<Int>, onPress: (Int) -> Unit) {
    // Pointed at the front, like the boat.
    val hull = RoundedCornerShape(topStart = 90.dp, topEnd = 90.dp, bottomStart = Theme.cardRadius, bottomEnd = Theme.cardRadius)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).background(Theme.surface, hull).border(1.dp, Theme.line, hull)
            .padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 18.dp),
        Arrangement.spacedBy(6.dp),
        Alignment.CenterHorizontally,
    ) {
        Muted(stringResource(R.string.boat_front), Modifier.padding(bottom = 14.dp))
        for (row in (1..boat.seats).chunked(6)) {
            Row(Modifier.widthIn(max = 340.dp), Arrangement.spacedBy(6.dp)) {
                val places: List<Int?> = if (row.first() > 48) List(4) { null } + row else row
                places.forEachIndexed { index, seat ->
                    if (index == 3) Spacer(Modifier.width(16.dp))
                    if (seat == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        Seat(seat, seat in boat.free, seat in chosen, Modifier.weight(1f)) { onPress(seat) }
                    }
                }
                repeat(6 - places.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Seat(seat: Int, free: Boolean, chosen: Boolean, modifier: Modifier, onPress: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    val label = if (free) stringResource(R.string.seat, seat) else stringResource(R.string.seat_taken, seat)
    Box(
        modifier
            .height(44.dp)
            .clip(shape)
            .background(if (chosen) Theme.accent else if (free) Theme.wash else Theme.surfaceHi)
            .toggleable(chosen, enabled = free, role = Role.Checkbox) { onPress() }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "$seat",
            color = if (chosen) Color.White else if (free) Theme.ink else Theme.inkFaint,
            style = Theme.sans(14, if (chosen) FontWeight.Bold else FontWeight.Medium).tabular(),
            textDecoration = if (free) null else TextDecoration.LineThrough,
        )
    }
}

@Composable
private fun PeopleStep(form: FerryForm, now: Now, model: RtlModel) {
    val journey = form.journey ?: return
    val busy = model.ordering
    form.people.forEachIndexed { index, person -> PersonFields(form, index, person, now, !busy) }

    val badEmail = form.checked && !isEmail(form.email.trim())
    val badPhone = form.checked && phoneNumber(form.phone) == null
    FormSection(stringResource(R.string.contact)) {
        TextRow(
            stringResource(R.string.email), form.email, { form.email = it },
            hint = stringResource(R.string.email_help).takeIf { badEmail },
            keyboard = KeyboardType.Email,
            autofill = ContentType.EmailAddress,
            enabled = !busy,
            help = stringResource(R.string.email_tickets),
        )
        RowDivider()
        TextRow(
            stringResource(R.string.phone), form.phone, { form.phone = it },
            hint = stringResource(R.string.bad_phone).takeIf { badPhone },
            keyboard = KeyboardType.Phone,
            autofill = ContentType.PhoneNumber,
            enabled = !busy,
            help = stringResource(R.string.phone_help),
        )
    }

    form.offers?.discounts?.let { offers ->
        FormSection(stringResource(R.string.offer), footer = stringResource(R.string.offer_detail)) {
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                offers.forEachIndexed { index, offer ->
                    if (index > 0) RowDivider()
                    val wanted = offer.idNumber in form.wantedIds
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 54.dp).toggleable(wanted, enabled = !busy, role = Role.Checkbox) {
                            form.wantedIds = if (it) form.wantedIds + offer.idNumber else form.wantedIds - offer.idNumber
                        }.padding(horizontal = 16.dp, vertical = 8.dp),
                        Arrangement.spacedBy(12.dp),
                        Alignment.CenterVertically,
                    ) {
                        Checkbox(wanted, null)
                        Column(Modifier.weight(1f)) {
                            Text(offer.passenger, style = Theme.body)
                            Muted(offer.name ?: stringResource(R.string.lower_fare))
                        }
                        Text("-${money(offer.saves)}", style = Theme.body.tabular())
                    }
                }
            }
        }
    }

    TicketStub(form.line, seatsText(form), money(priceOf(journey, form.wanted)), tripOf(form), journey.routes(form.line.number))
    Problem(model.orderError?.let { stringResource(R.string.not_charged, it.text()) })
    Muted(stringResource(R.string.ferry_privacy))
}

@Composable
private fun PersonFields(form: FerryForm, index: Int, person: Passenger, now: Now, enabled: Boolean) {
    val title = if (form.people.size == 1) stringResource(R.string.passenger) else stringResource(R.string.passenger_number, index + 1)
    val and = stringResource(R.string.and)
    val place = if (person.type.hasSeat) {
        stringResource(R.string.in_seat, form.seats.joinToString(and) { "${it[index]}" })
    } else {
        person.type.name.lowercase()
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FormSection(stringResource(R.string.passenger_place, title, place)) {
            TextRow(
                stringResource(R.string.full_name), person.name, { form.change(index, person.copy(name = it)) },
                capitalization = KeyboardCapitalization.Words,
                autofill = ContentType.PersonFullName.takeIf { index == 0 },
                enabled = enabled,
            )
            RowDivider()
            PickerRow(stringResource(R.string.id), person.idType, form.rules.idTypes.map { it.id to it.name }, enabled) {
                form.change(index, person.copy(idType = it))
            }
            RowDivider()
            TextRow(
                stringResource(R.string.id_number), person.idNumber,
                { form.change(index, person.copy(idNumber = it.uppercase(Locale.ROOT))) },
                capitalization = KeyboardCapitalization.Characters,
                enabled = enabled,
            )
            if (person.needsBirthDate) {
                RowDivider()
                DateRow(stringResource(R.string.birth_date), person.born, now.date.minusYears(10), now.date, enabled) {
                    form.change(index, person.copy(born = it))
                }
            }
            val adults = form.people.filter { it.type.hasSeat }
            if (!person.type.hasSeat && adults.size > 1) {
                RowDivider()
                PickerRow(
                    stringResource(R.string.sits_with),
                    person.with,
                    adults.mapIndexed { at, adult -> at to adult.name.trim().ifEmpty { stringResource(R.string.passenger_number, at + 1) } },
                    enabled,
                ) { next ->
                    // Each adult can have one, so two swap places.
                    form.people = form.people.mapIndexed { at, other ->
                        when {
                            at == index -> other.copy(with = next)
                            !other.type.hasSeat && other.with == next -> other.copy(with = person.with)
                            else -> other
                        }
                    }
                }
            }
        }
        Problem(form.problems[index]?.text())
    }
}
