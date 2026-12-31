package me.yazak.niyami.rtl

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.mutableIntStateOf
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.yazak.niyami.rtl.domain.LiveLine
import me.yazak.niyami.rtl.domain.Network
import me.yazak.niyami.rtl.domain.Now
import me.yazak.niyami.rtl.domain.Service
import me.yazak.niyami.rtl.domain.TravelPlace
import me.yazak.niyami.rtl.domain.comingTo
import me.yazak.niyami.rtl.domain.near
import me.yazak.niyami.rtl.domain.wait
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import me.yazak.niyami.rtl.domain.BookingRules
import me.yazak.niyami.rtl.domain.BoughtTicket
import me.yazak.niyami.rtl.domain.Discount
import me.yazak.niyami.rtl.domain.FerryOrder
import me.yazak.niyami.rtl.domain.FerryTrip
import me.yazak.niyami.rtl.domain.Line
import me.yazak.niyami.rtl.domain.LngLat
import me.yazak.niyami.rtl.domain.PassengerError
import me.yazak.niyami.rtl.domain.SeatsTaken
import me.yazak.niyami.rtl.domain.Stop
import me.yazak.niyami.rtl.domain.TicketOrder
import me.yazak.niyami.rtl.domain.TransportError
import me.yazak.niyami.rtl.domain.island
import me.yazak.niyami.rtl.domain.metres
import me.yazak.niyami.rtl.domain.mvr
import me.yazak.niyami.rtl.domain.priceOf

/** What a page is about. Buses and ferries share one, and each has its own trip, favourites, routes and tickets. */
enum class Mode { BUSES, FERRIES, TAXIS }

@Serializable
sealed interface Screen {
    @Serializable
    data class Home(val tab: Tab = Tab.MAP) : Screen

    @Serializable
    /** On a phone it is shown in short on the map, or [full]. The same goes for the two below. */
    data class Route(val id: String, val timetable: Boolean = false, val full: Boolean = false) : Screen

    @Serializable
    /** A ticket for a route, for the trip that was searched for if there was one. Places are by name. */
    data class Ticket(val lineId: String, val from: String = "", val to: String = "", val count: Int = 1, val round: Boolean = false) : Screen

    @Serializable
    data class StopBoard(val id: String, val full: Boolean = false) : Screen

    @Serializable
    data class Sailing(val id: String, val full: Boolean = false) : Screen

    @Serializable
    /** A ticket that was bought. */
    data class Bought(val id: String) : Screen
}

/** What a search found: the routes between two places, for someone who is [here]. */
class Found(val from: TravelPlace, val to: TravelPlace, private val here: LngLat, val lines: List<Line>) {
    private val stops = lines.associate { it.id to from.boarding(it, here, to) }

    /** Where to get on. */
    fun boarding(line: Line) = stops[line.id]
}

/** What is open, and the choices kept between visits. */
class RtlModel(application: Application, private val state: SavedStateHandle) : AndroidViewModel(application) {
    private val services = RtlServices.get(application)
    val rtl = services.transport
    val ferries = services.ferries
    val locations = services.locations
    val wallet = services.wallet
    private val choices = services.choices

    // --- Screens ---------------------------------------------------------------------

    /** Kept when Android closes the app to free memory. */
    private var stack by mutableStateOf(
        state.get<String>("stack")?.let { Json.decodeFromString<List<Screen>>(it) } ?: listOf(Screen.Home()),
    )
    val screen get() = stack.last()
    val canGoBack get() = stack.size > 1

    private fun show(next: List<Screen>) {
        stack = next
        if (paymentUrl == null && next.none { it is Screen.Ticket }) checkout.card.clear()
        ferryForm?.let { form -> if (next.none { it is Screen.Ticket && it.lineId == form.line.id }) closeFerryForm() }
        state["stack"] = Json.encodeToString(next)
    }

    fun open(next: Screen) {
        if (next != screen) show(stack + next)
    }

    val tab get() = tabOf(screen)

    private fun tabOf(screen: Screen) = when (screen) {
        is Screen.Home -> screen.tab
        is Screen.Ticket -> Tab.ROUTES
        is Screen.Bought -> Tab.TICKETS
        is Screen.Route -> if (screen.full) Tab.ROUTES else Tab.MAP
        is Screen.StopBoard -> if (screen.full) Tab.ROUTES else Tab.MAP
        is Screen.Sailing -> if (screen.full) Tab.ROUTES else Tab.MAP
    }

    /** Back leads to the map from everything else. */
    fun choose(next: Tab) = show(listOfNotNull(Screen.Home(), Screen.Home(next).takeIf { next != Tab.MAP }))

    /** Closes what is open on the map. */
    fun closeCard() {
        show(listOf(Screen.Home()))
    }

    fun back() {
        if (canGoBack) show(stack.dropLast(1))
    }

    /** Switching between stops and timetable is not a step to go back through. */
    fun showTimetable(timetable: Boolean) {
        val route = screen as? Screen.Route ?: return
        show(stack.dropLast(1) + route.copy(timetable = timetable))
    }

    var mode by mutableStateOf(Mode.valueOf(state["mode"] ?: Mode.BUSES.name))
        private set

    /** Whether buses or ferries were open last, for coming back from taxis. */
    var lastMode = Mode.valueOf(state["lastMode"] ?: Mode.BUSES.name)
        private set

    fun choose(next: Mode) {
        if (next != mode) clearFound()
        mode = next
        state["mode"] = next.name
        if (next != Mode.TAXIS) {
            lastMode = next
            state["lastMode"] = next.name
        }
    }

    /** Opens a page from outside: where it was left, or else from its start. */
    fun openPage(next: Mode) {
        if (next == mode || ordering) return
        search = ""
        show(listOf(Screen.Home()))
        choose(next)
    }

    var search by mutableStateOf("")

    /** True while the page is pulled down to show the map. */
    var mapOpen by mutableStateOf(false)
        internal set

    /** True while a page about taxis covers their map. */
    var taxiOpen by mutableStateOf(false)
        internal set

    /** True on the first page, where the bar that all services share is. */
    val isAtRoot get() = paymentUrl == null && screen == Screen.Home() && !mapOpen && !(mode == Mode.TAXIS && taxiOpen)

    // --- The trip that is searched for -------------------------------------------------

    private class Trip(val from: String? = null, val to: String? = null, val picked: Boolean = false)

    /** Apart for buses and ferries. */
    private val trips = mutableStateMapOf<Mode, Trip>()
    private val trip get() = trips[mode] ?: Trip()

    /** The IDs of the [TravelPlace]s it goes between. */
    val from get() = trip.from
    val to get() = trip.to
    var round by mutableStateOf(false)
    var count by mutableIntStateOf(1)

    /** Null is today, whichever day that is by then. */
    var date by mutableStateOf<LocalDate?>(null)

    fun pick(from: String?, to: String?) {
        val again = mapOpen && (found != null || noRoute)
        trips[mode] = Trip(from, to, picked = true)
        clearFound()
        // With the map open the new trip shows on it right away.
        if (again && from != null && to != null) wantsSearch = true
    }

    /** Starts with where the visitor is, unless they chose something themselves. */
    fun suggest(networks: List<Network>, here: LngLat) {
        val near = networks.near(here) ?: return
        val kept = trip.takeIf { old -> networks.any { network -> network.places.any { it.id == old.from } } }
        if (kept != null && (kept.picked || near.places.minByOrNull { it.distance(here) }?.id == kept.from)) return
        near.suggest(here)?.let { (from, to) ->
            trips[mode] = Trip(from.id, to.id)
            clearFound()
        }
    }

    /** Set when a search has to be made again. */
    var wantsSearch by mutableStateOf(false)
    var searching by mutableStateOf(false)
        private set

    /** The last search found nothing. */
    var noRoute by mutableStateOf(false)
        private set
    var found by mutableStateOf<Found?>(null)
        private set

    /** The one of the found routes that is on the map. */
    var shownLine by mutableStateOf<String?>(null)
        private set

    /** What each found route last said about its buses. */
    val heard = mutableStateMapOf<String, LiveLine>()
    private var looking: Job? = null

    fun show(lineId: String) {
        if (found?.lines?.any { it.id == lineId } == true) shownLine = lineId
    }

    private fun clearFound() {
        looking?.cancel()
        searching = false
        wantsSearch = false
        noRoute = false
        found = null
        shownLine = null
        heard.clear()
    }

    /** Finds the routes between the two places: the one that comes first, and then the one that stops closest. */
    fun search(networks: List<Network>, here: LngLat, now: Now, onFound: () -> Unit) {
        clearFound()
        val network = networks.find { network -> network.places.any { it.id == from } } ?: return
        val start = network.places.find { it.id == from } ?: return
        val end = network.places.find { it.id == to }
        val lines = if (end == null) emptyList() else network.routes(start, end)
        if (end == null || lines.isEmpty()) {
            noRoute = true
            return
        }
        searching = true
        looking = viewModelScope.launch {
            val live = coroutineScope {
                lines.filter { it.service == Service.BUS }.map { line ->
                    async {
                        try {
                            withTimeoutOrNull(LIVE_WAIT) { line.id to rtl.live(line.id) }
                        } catch (_: TransportError) {
                            // The timetable does without it.
                            null
                        }
                    }
                }.awaitAll().filterNotNull().toMap()
            }
            heard.putAll(live)
            val next = Found(start, end, here, lines)
            val today = date?.let { it == now.date } ?: true
            val ranked = lines.sortedWith(
                compareBy(
                    { if (today) comingTo(it, next.boarding(it)?.id, live[it.id], now).wait else 0 },
                    { line -> next.boarding(line)?.let { metres(it.point, here) } ?: Double.MAX_VALUE },
                ),
            )
            found = Found(start, end, here, ranked)
            shownLine = ranked.first().id
            searching = false
            onFound()
            // So that a ticket opens complete.
            for (line in ranked) if (line.service != Service.ATOLL_FERRY) launch {
                try {
                    rtl.tickets(line.id)
                } catch (_: TransportError) {
                    // Its page asks again, and says what is wrong.
                }
            }
        }
    }

    fun openTicket(line: Line) {
        val trip = found ?: return open(Screen.Ticket(line.id))
        open(Screen.Ticket(line.id, trip.from.name, trip.to.name, count, round))
    }

    /** The area that is open in each list. Most bus routes are in Malé, so it starts open. */
    val openAreas = mutableStateMapOf<Mode, String?>(Mode.BUSES to CAPITAL)
    private val placedAreas = mutableSetOf<Mode>()

    /** Opens the list at the island or atoll the visitor is in, once, so that it doesn't undo what they open. */
    fun openAreaAround(place: LngLat, stops: List<Stop>) {
        val nearest = stops.minByOrNull { metres(place, it.point) } ?: return
        if (placedAreas.add(mode)) openAreas[mode] = nearest.area
    }

    // --- Choices ---------------------------------------------------------------------

    /** Where the visitor was the last time, to start the map there while their position is being found. */
    val lastPlace = choices.place

    fun keepPlace(place: LngLat) {
        choices.place = place
    }

    var savedLines by mutableStateOf(choices.saved)
        private set

    fun toggleSaved(lineId: String) {
        savedLines = if (lineId in savedLines) savedLines - lineId else savedLines + lineId
        choices.saved = savedLines
    }

    // --- Tickets ---------------------------------------------------------------------

    /** True from ordering until the payment page opens. It lives here so that turning the phone can't order twice. */
    var ordering by mutableStateOf(false)
        private set
    var orderError by mutableStateOf<TransportError?>(null)
        private set

    /** Where tickets were sent the last time. */
    var email
        get() = choices.email
        set(next) { choices.email = next }

    val checkout = Checkout(state, services::bank) { buying?.let(services.wallet::paid) }

    /** The booking being paid. */
    private var buying: String?
        get() = state["buying"]
        set(id) { state["buying"] = id }

    /** What the payment is for, which can sail on another route than the one that was opened. */
    val beingBought get() = buying?.let { id -> wallet.tickets.value.find { it.id == id } }

    private fun pay(url: String, ticket: BoughtTicket, amount: Double? = null) {
        wallet.ordered(ticket)
        buying = ticket.id
        checkout.open(url, amount)
    }

    val paymentUrl get() = checkout.url
    val paid get() = checkout.paid

    /** Orders a ticket. With an [amount], the card that was typed pays it, if that is what the bank asks for. */
    fun order(order: TicketOrder, amount: Double? = null) {
        if (ordering || paymentUrl != null) return
        ordering = true
        orderError = null
        viewModelScope.launch {
            try {
                rtl.buy(order).let { pay(it.url, it.ticket, amount) }
            } catch (error: TransportError) {
                orderError = error
            } finally {
                ordering = false
            }
        }
    }

    /** The atoll ferry being booked. It lives here so that turning the phone keeps what was typed. */
    private var ferryForm: FerryForm? = null

    fun ferryForm(line: Line, rules: BookingRules, trips: List<FerryTrip>?): FerryForm {
        ferryForm?.takeIf { it.line.id == line.id }?.let { return it }
        closeFerryForm()
        return FerryForm(line, rules, trips).also { form ->
            // Starts with the trip that was searched for.
            val ticket = screen as? Screen.Ticket
            val searched = this.trips[Mode.FERRIES]
            val from = form.islands.find { it.id == searched?.from }
            val to = form.islands.find { it.id == searched?.to }
            if (ticket?.from?.isNotEmpty() == true && from != null && to != null) {
                form.from = from
                form.to = to
                form.date = date
                form.setCount(rules.types.first(), ticket.count.coerceAtMost(rules.maxPassengers))
            }
            ferryForm = form
        }
    }

    private fun closeFerryForm() {
        ferryForm?.let(::release)
        ferryForm = null
    }

    private fun travelling(form: FerryForm) = getApplication<Application>()
        .getString(R.string.from_to, island(form.from.name).name, island(form.to.name).name)

    private fun bought(form: FerryForm, order: FerryOrder, id: Long, discounts: List<Discount>) = BoughtTicket(
        id = id.toString(),
        service = form.line.service,
        number = order.journey.routes(form.line.number),
        color = form.line.color,
        title = travelling(form),
        from = island(form.from.name).name,
        to = island(form.to.name).name,
        detail = order.passengers.joinToString { it.name },
        price = mvr(priceOf(order.journey, discounts)),
        boughtAt = System.currentTimeMillis(),
    )

    override fun onCleared() {
        closeFerryForm()
        checkout.abandon()
    }

    fun release(form: FerryForm) {
        // Once the payment page was opened it can have been paid, so then RTL decides.
        if (form.paying == null) form.held?.let { ferries.release(it.id) }
        form.held = null
        form.paying = null
    }

    /** Holds the seats, checks the passengers and opens the payment page, or shows what stops it. */
    fun order(form: FerryForm, order: FerryOrder) {
        if (ordering || paymentUrl != null) return
        ordering = true
        orderError = null
        viewModelScope.launch {
            try {
                val key = listOf(order.from, order.to, order.seats, order.journey.boats.map { it.scheduleId })
                val now = SystemClock.elapsedRealtime()
                if (form.held?.let { it.key != key || now > it.until } == true) release(form)
                // A minute less than RTL holds them, to leave time for what follows.
                val held = form.held
                    ?: Held(ferries.hold(order), key, now + (form.rules.holdMinutes - 1) * 60_000L).also { form.held = it }
                // The form was closed meanwhile.
                if (ferryForm !== form) return@launch release(form)
                val check = form.offers ?: ferries.check(held.id, order)
                if (form.offers == null && check.discounts.isNotEmpty()) {
                    form.offers = check
                    return@launch
                }
                if (ferryForm !== form) return@launch release(form)
                val discounts = form.wanted
                // The same booking can only start one payment.
                val payKey = listOf(order.passengers, order.email, order.phone, discounts)
                val paying = form.paying?.takeIf { it.key == payKey }
                    ?: Paying(ferries.pay(held.id, order, discounts, check.verified), payKey).also { form.paying = it }
                pay(paying.url, bought(form, order, held.id, discounts))
            } catch (error: TransportError) {
                orderError = error
                if (error is PassengerError) form.problems = error.problems
                if (error is SeatsTaken) {
                    form.journey = null
                    form.step = FerryStep.SAILING
                }
            } finally {
                ordering = false
            }
        }
    }

    /** Goes back to the route after paying, or to the ticket to change it or try again. */
    fun closePayment() {
        val done = paid == true
        if (!checkout.close()) return
        if (done && screen is Screen.Ticket) back()
    }

    /** Opens what was just paid for. */
    fun viewTicket() {
        val id = buying
        if (!checkout.close()) return
        show(listOfNotNull(Screen.Home(), Screen.Home(Tab.TICKETS), id?.let(Screen::Bought)))
    }

    fun removeTicket(id: String) {
        wallet.remove(id)
        back()
    }

    fun clearOrderError() {
        orderError = null
    }

    companion object {
        const val CAPITAL = "Greater Male'"

        /** How long a search waits for RTL to say where the buses are. */
        private const val LIVE_WAIT = 5_000L
    }
}
