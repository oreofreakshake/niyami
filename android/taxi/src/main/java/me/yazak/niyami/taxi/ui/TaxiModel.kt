package me.yazak.niyami.taxi.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import android.location.Geocoder
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import me.yazak.niyami.taxi.TaxiServices
import me.yazak.niyami.taxi.data.Account
import me.yazak.niyami.taxi.data.AlreadyEnded
import me.yazak.niyami.taxi.data.ChatMessage
import me.yazak.niyami.taxi.data.NoAccount
import me.yazak.niyami.taxi.data.NoAnswer
import me.yazak.niyami.taxi.data.NoDriver
import me.yazak.niyami.taxi.data.PastTrip
import me.yazak.niyami.taxi.data.PendingSignIn
import me.yazak.niyami.taxi.data.PlaceHint
import me.yazak.niyami.taxi.data.ServiceArea
import me.yazak.niyami.taxi.data.SignedOut
import me.yazak.niyami.taxi.data.TaxiError
import me.yazak.niyami.taxi.data.TaxiPlace
import me.yazak.niyami.taxi.data.TaxiPoint
import me.yazak.niyami.taxi.data.TaxiRoute
import me.yazak.niyami.taxi.data.TaxiTrip
import me.yazak.niyami.taxi.data.TripStage
import me.yazak.niyami.taxi.data.VehicleType
import me.yazak.niyami.taxi.logic.after
import me.yazak.niyami.taxi.logic.isKnown
import me.yazak.niyami.taxi.logic.isNearTaxis
import me.yazak.niyami.taxi.logic.isTurnedDown
import me.yazak.niyami.taxi.logic.problemWith

enum class TaxiPage { SEARCH, ACCOUNT, TRIPS, CHAT }

/** A payment by card. [isPaid] is what the bank said, which Malé Taxi has yet to confirm. */
data class TaxiPayment(val forTrip: Boolean, val amount: Double, val isPaid: Boolean = false)

/** An order on its way to a driver. [attempt] goes up while every driver is busy. */
data class TaxiSearch(
    val places: List<TaxiPlace>,
    val vehicle: String,
    val fare: Double,
    val attempt: Int = 1,
    val gaveUp: Boolean = false,
    val stopping: Boolean = false,
)

const val MAX_PLACES = 6

/** As in Malé Taxi's own app: how often to ask for a driver, and how long to wait in between. */
const val TRIES = 6
private const val BETWEEN_TRIES = 10_000L

/** How often to look whether a driver took the trip before asking what to do. */
private const val LOOKS = 60

/** How many looks in a row a trip can be turned down before it is given up. */
private const val TURNED_DOWN = 9
private const val RECENT = 6
private val json = Json { ignoreUnknownKeys = true }
internal val MALDIVES: ZoneId = ZoneId.of("Indian/Maldives")

/** The banks that Malé Taxi uses, for when its list can't be loaded. */
private val BANKS = setOf(
    "bml.com.mv", "bankofmaldives.com.mv", "bmlislamic.com.mv", "wibmo.com", "cardinalcommerce.com",
    "visa.com", "mastercard.com", "securecode.com", "3dsecure.io",
)

/** Everything about taxis that is open. */
class TaxiModel(application: Application) : AndroidViewModel(application) {
    private val services = TaxiServices.get(application)
    private val client = services.client
    private val store = services.store

    var page by mutableStateOf<TaxiPage?>(null)
        private set

    /** Something is being sent. It also keeps a second press from sending it again. */
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun open(next: TaxiPage?) {
        page = next
        error = null
        if (next == TaxiPage.TRIPS) loadTrips()
        if (next == TaxiPage.ACCOUNT) refreshAccount()
    }

    fun back() {
        if (page == TaxiPage.SEARCH) dropEmptyStop()
        open(if (page == TaxiPage.TRIPS) TaxiPage.ACCOUNT else null)
    }

    fun clearError() {
        error = null
    }

    private fun send(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                work()
            } catch (problem: TaxiError) {
                fail(problem)
            } finally {
                busy = false
            }
        }
    }

    private fun fail(problem: TaxiError) {
        if (problem is SignedOut) expire()
        error = problem.message
    }

    private inline fun <reified T> kept(key: String): T? = try {
        store[key]?.let { json.decodeFromString<T>(it) }
    } catch (_: SerializationException) {
        null
    }

    // --- Account ---------------------------------------------------------------------

    var account by mutableStateOf(kept<Account>("account").takeIf { client.token != null })
        private set
    var pending by mutableStateOf<PendingSignIn?>(null)
        private set

    /** The number is being asked for, in place of the plan. */
    var identifying by mutableStateOf(false)
        private set

    /** The number has no account yet, so a name is asked for too. */
    var isNew by mutableStateOf(false)
        private set

    private fun keep(next: Account) {
        account = next
        store["account"] = json.encodeToString(next)
    }

    fun identify() {
        open(null)
        isNew = false
        identifying = true
    }

    /** From the code to the number, and from there to the plan. */
    fun stopIdentifying() {
        if (pending == null) identifying = false
        pending = null
        error = null
    }

    fun askName(asked: Boolean) {
        isNew = asked
        error = null
    }

    fun signIn(phone: String) = send {
        try {
            pending = client.signIn(phone)
        } catch (problem: NoAccount) {
            isNew = true
            throw problem
        }
    }

    fun register(name: String, email: String, phone: String) =
        send { pending = client.register(name, email, phone, UUID.randomUUID().toString()) }

    fun confirm(code: String, name: String, phone: String) = send {
        val opened = client.confirm(pending ?: return@send, code)
        keep(opened.copy(name = name, phone = phone))
        pending = null
        identifying = false
        page = null
        refreshAccount()
        findTrip()
        loadFares()
    }

    fun refreshAccount() {
        val before = account ?: return
        viewModelScope.launch {
            try {
                val next = client.account(before)
                if (account?.uuid == next.uuid) keep(next)
            } catch (problem: SignedOut) {
                fail(problem)
            } catch (_: TaxiError) {
                // What was known before still shows.
            }
        }
    }

    fun signOut() {
        leave()
        recent = emptyList()
        startOver()
    }

    /** The session ended by itself. What was planned stays, and goes on once the number is confirmed. */
    private fun expire() {
        leave()
        store["recent"] = json.encodeToString(recent)
        identify()
    }

    private fun leave() {
        loading?.cancel()
        searchingDriver?.cancel()
        search = null
        waitedLong = false
        client.signOut()
        account = null
        pending = null
        identifying = false
        trip = null
        trips = null
        vehicles = null
        chat = emptyList()
        checkout?.close()
        checkout = null
        payment = null
        page = null
    }

    // --- Planning --------------------------------------------------------------------

    /** The pickup, any stops, and the drop-off. Null where nothing is chosen yet. */
    var places by mutableStateOf<List<TaxiPlace?>>(listOf(null, null))
        private set
    val chosen get() = places.filterNotNull().takeIf { it.size == places.size }

    /** Which of the places is being chosen. */
    var choosing by mutableStateOf(0)
        private set

    /** True while the place is tapped on the map. */
    var onMap by mutableStateOf(false)
        private set

    /** What was tapped, until it is confirmed. */
    var tapped by mutableStateOf<TaxiPlace?>(null)
        private set
    var recent by mutableStateOf(kept<List<TaxiPlace>>("recent").orEmpty())
        private set
    var hints by mutableStateOf<List<PlaceHint>?>(null)
        private set
    var route by mutableStateOf<TaxiRoute?>(null)
        private set

    /** Null until loaded. */
    var vehicles by mutableStateOf<List<VehicleType>?>(null)
        private set
    /** Null means any that is available. */
    var vehicle by mutableStateOf<VehicleType?>(null)

    /** The lowest fare is what "any" starts from. */
    val fare get() = vehicle?.fare ?: vehicles?.minOfOrNull { it.fare }

    /** In the Maldives. Null means now. */
    var time by mutableStateOf<LocalDateTime?>(null)

    /** Said once a taxi is booked for later. */
    var booked by mutableStateOf(false)
        private set
    private var areas = emptyList<ServiceArea>()

    fun choose(index: Int) {
        choosing = index
        hints = null
        open(TaxiPage.SEARCH)
    }

    private var searching: Job? = null

    fun search(text: String) {
        searching?.cancel()
        if (text.trim().length < 2) {
            hints = null
            return
        }
        searching = viewModelScope.launch {
            // Until typing pauses.
            delay(350)
            try {
                hints = if (account == null) searchPhone(text.trim()) else client.search(text.trim())
                error = null
            } catch (problem: TaxiError) {
                fail(problem)
            }
        }
    }

    /** Malé Taxi only searches for its customers. Until then the phone's own service does. */
    private suspend fun searchPhone(text: String): List<PlaceHint> = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext emptyList()
        try {
            @Suppress("DEPRECATION")
            Geocoder(getApplication(), Locale.ENGLISH).getFromLocationName(text, 5, 4.16, 73.48, 4.26, 73.56).orEmpty()
                .map { PlaceHint("${it.latitude},${it.longitude}", it.getAddressLine(0) ?: text, TaxiPoint(it.latitude, it.longitude)) }
                .filter { isNearTaxis(checkNotNull(it.point)) }
                .distinctBy { it.id }
        } catch (_: IOException) {
            emptyList()
        }
    }

    fun take(hint: PlaceHint) = send {
        set(hint.point?.let { TaxiPlace(hint.name.removeSuffix(", Maldives"), it) } ?: client.place(hint))
    }

    fun chooseOnMap() {
        open(null)
        tapped = null
        onMap = true
    }

    fun tap(point: TaxiPoint) {
        if (!onMap) return
        tapped = TaxiPlace("Place on the map", point)
        viewModelScope.launch {
            val name = nameOf(point) ?: return@launch
            if (tapped?.point == point) tapped = TaxiPlace(name, point)
        }
    }

    fun confirmTap() {
        tapped?.let(::set)
        stopTapping()
    }

    fun stopTapping() {
        dropEmptyStop()
        onMap = false
        tapped = null
    }

    /** Uses the phone's own service. Not every phone has one. */
    private suspend fun nameOf(point: TaxiPoint): String? = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null
        try {
            @Suppress("DEPRECATION")
            Geocoder(getApplication(), Locale.ENGLISH).getFromLocation(point.lat, point.lng, 1)?.firstOrNull()
                ?.getAddressLine(0)?.removeSuffix(", Maldives")
        } catch (_: IOException) {
            null
        }
    }

    fun takeHere(point: TaxiPoint) {
        val index = choosing
        set(TaxiPlace("My location", point))
        viewModelScope.launch {
            val name = nameOf(point) ?: return@launch
            // The driver reads this, and "My location" would mean little to them.
            if (places.getOrNull(index)?.point == point) change(places.toMutableList().also { it[index] = TaxiPlace(name, point) }, false)
        }
    }

    fun set(place: TaxiPlace) {
        val index = choosing
        if (index !in places.indices) return
        change(places.toMutableList().also { it[index] = place })
        if (place.name != "My location") {
            recent = (listOf(place) + recent.filter { it.point != place.point }).take(RECENT)
            store["recent"] = json.encodeToString(recent)
        }
        page = null
    }

    fun addStop() {
        if (places.size >= MAX_PLACES) return
        val at = places.lastIndex
        change(places.toMutableList().also { it.add(at, null) })
        choose(at)
    }

    fun removeStop(index: Int) = change(places.filterIndexed { at, _ -> at != index })

    /** A stop that was added, and then not chosen after all. */
    private fun dropEmptyStop() {
        if (choosing in 1 until places.lastIndex && places[choosing] == null) removeStop(choosing)
    }

    fun swap() = change(places.reversed())

    /** An order that may have gone through keeps its key, so that trying again can't order a second taxi. */
    private var orderKey: String? = null

    private fun change(next: List<TaxiPlace?>, reload: Boolean = true) {
        places = next
        orderKey = null
        error = null
        booked = false
        if (reload) loadFares()
    }

    fun startOver() {
        time = null
        vehicle = null
        stopTapping()
        change(listOf(null, null))
    }

    private var loading: Job? = null

    /** The fares and the road for what is chosen. */
    fun loadFares() {
        loading?.cancel()
        vehicles = null
        vehicle = null
        route = null
        val uuid = account?.uuid
        val through = chosen ?: return
        error = null
        loading = viewModelScope.launch {
            launch {
                route = try {
                    client.route(through.map { it.point })
                } catch (_: TaxiError) {
                    // The map then shows straight lines.
                    null
                }
            }
            try {
                if (areas.isEmpty()) {
                    areas = try {
                        client.areas()
                    } catch (_: TaxiError) {
                        emptyList()
                    }
                }
                problemWith(through.map { it.point }, areas)?.let { throw TaxiError(it) }
                // Fares are only for customers. The road and its problems show without.
                if (uuid == null) return@launch
                vehicles = client.vehicles(uuid, through)
            } catch (problem: TaxiError) {
                fail(problem)
            }
        }
    }

    // --- The trip --------------------------------------------------------------------

    var trip by mutableStateOf(kept<TaxiTrip>("trip").takeIf { account != null })
        private set

    private fun keep(next: TaxiTrip?) {
        trip = next
        store["trip"] = next?.let { json.encodeToString(it) }
        if (next?.stage != TripStage.SEARCHING) waitedLong = false
    }

    /** A taxi is being ordered. */
    var search by mutableStateOf<TaxiSearch?>(null)
        private set

    /** No driver took the trip for so long that the visitor is asked what to do. */
    var waitedLong by mutableStateOf(false)
        private set
    private var searchingDriver: Job? = null
    private var searchedAt = 0L

    fun order() {
        val uuid = account?.uuid ?: return
        val through = chosen ?: return
        if (trip != null || search != null || fare == null) return
        val later = time
        send {
            if (later != null && later < LocalDateTime.now(MALDIVES).plusHours(3)) throw TaxiError("Book at least 3 hours ahead, or choose Now.")
            checkOffer(uuid, through)
            val type = vehicle
            if (later == null) {
                findDriver(uuid, TaxiSearch(through, type?.name ?: "any", fare ?: return@send))
                return@send
            }
            try {
                client.schedule(uuid, through, type?.id ?: "any", later.format(TIME))
            } catch (_: NoAnswer) {
                throw TaxiError("There was no answer. Look at Your trips before you book again.")
            }
            startOver()
            booked = true
        }
    }

    /**
     * Makes sure that what was chosen can still be had, for the fare that was shown. Malé Taxi
     * only tells whether a driver is free by ordering, so this is all that can be known before.
     */
    private suspend fun checkOffer(uuid: String, through: List<TaxiPlace>) {
        val before = fare
        val picked = vehicle
        val found = client.vehicles(uuid, through)
        // Something else was planned meanwhile.
        if (chosen != through) throw TaxiError("The trip has changed. Nothing was ordered.")
        val same = picked?.let { found.find { type -> type.id == it.id && type.name == it.name } }
        vehicles = found
        vehicle = same?.takeIf { it.bookable }
        if (found.isEmpty()) throw TaxiError("No taxis are available for this trip right now. Nothing was ordered.")
        if (picked != null && vehicle == null) {
            throw TaxiError("${picked.title} is not available for this trip right now. Nothing was ordered. Choose another type.")
        }
        if (fare != before) throw TaxiError("The fare has changed. Nothing was ordered yet. Press again if you agree.")
    }

    private fun findDriver(uuid: String, start: TaxiSearch) {
        val key = orderKey ?: "cust-${UUID.randomUUID()}".also { orderKey = it }
        searchedAt = SystemClock.elapsedRealtime()
        search = start.copy(attempt = 1, gaveUp = false, stopping = false)
        error = null
        searchingDriver = viewModelScope.launch {
            for (attempt in 1..TRIES) {
                try {
                    val id = try {
                        client.request(uuid, start.places, start.vehicle, key)
                    } catch (problem: NoAnswer) {
                        // It can have gone through all the same.
                        findOrdered(uuid, start.places) ?: throw problem
                    }
                    val isStopped = search?.stopping == true
                    endSearch()
                    keep(TaxiTrip(id, start.places, start.fare, vehicle = start.vehicle))
                    // It went through after all. If this fails, the trip shows with its own way to cancel.
                    if (isStopped) leaveTrip("Customer cancelled before driver assignment")
                    return@launch
                } catch (_: NoDriver) {
                    if (search?.stopping == true) return@launch endSearch()
                } catch (problem: TaxiError) {
                    val wasStopping = search?.stopping == true
                    search = null
                    fail(problem)
                    if (wasStopping && problem is NoAnswer) error = "There was no answer. Look at Your trips to be sure that no taxi is coming."
                    return@launch
                }
                if (attempt == TRIES) break
                // Says so while it waits, not only once it tries again.
                search = search?.copy(attempt = attempt + 1)
                val until = SystemClock.elapsedRealtime() + BETWEEN_TRIES
                while (SystemClock.elapsedRealtime() < until && search?.stopping == false) delay(100)
                if (search?.stopping != false) return@launch endSearch()
            }
            search = search?.copy(gaveUp = true)
        }
    }

    private fun endSearch() {
        orderKey = null
        search = null
    }

    /** An order that is on its way can't be called back, so it is cancelled when it arrives. */
    fun stopSearch() {
        // Cancel appears where Order was, so the second half of a double press would land on it.
        if (SystemClock.elapsedRealtime() - searchedAt < 800) return
        if (search?.gaveUp == true) endSearch() else search = search?.copy(stopping = true)
    }

    /** After no driver was found, for an order or for a trip. */
    fun searchAgain() {
        looks = 0
        waitedLong = false
        search?.takeIf { it.gaveUp }?.let { findDriver(account?.uuid ?: return, it) }
    }

    /** Orders the same again after Malé Taxi gave up on it, if the fare is still the same. */
    fun orderAgain() {
        val uuid = account?.uuid ?: return
        val old = trip?.takeIf { it.foundNobody } ?: return
        send {
            keep(null)
            change(old.places, reload = false)
            loading?.cancel()
            vehicles = client.vehicles(uuid, old.places)
            vehicle = vehicles?.find { it.name == old.vehicle }
            if (vehicles.isNullOrEmpty()) throw TaxiError("No taxis are available for this trip right now. Nothing was ordered.")
            if (old.vehicle != "any" && vehicle?.bookable != true) throw TaxiError("That type is not available right now. Nothing was ordered. Choose another one.")
            val now = fare
            if (now == null || now != old.fare) throw TaxiError("The fare has changed. Nothing was ordered yet. Press Order if you agree.")
            findDriver(uuid, TaxiSearch(old.places, old.vehicle, now))
        }
    }

    /** Closes a trip that is over, and keeps its places to plan with. */
    fun planAgain() {
        val old = trip ?: return
        keep(null)
        change(old.places)
    }

    /** Back to the plan, to choose another type of taxi. */
    fun goBack() = leaveTrip("Customer cancelled — no vehicle available")

    private fun leaveTrip(reason: String) {
        val uuid = account?.uuid ?: return
        val open = trip ?: return
        send {
            if (!cancelOpen(uuid, open.id, reason)) return@send
            keep(null)
            chat = emptyList()
            if (page == TaxiPage.CHAT) page = null
            change(open.places)
        }
    }

    private var looks = 0

    private suspend fun findOrdered(uuid: String, through: List<TaxiPlace>): String? = try {
        delay(2_000)
        client.trips(uuid).find {
            !it.scheduled && it.status in setOf("pending", "requested", "accepted", "assigned") &&
                it.from == through.first().name && it.to == through.last().name
        }?.id
    } catch (_: TaxiError) {
        null
    }

    /** Where the customer is, when that is known. The driver sees it while on the way. */
    var here: TaxiPoint? = null
    private var turnedDown = 0

    /** Keeps the open trip up to date until it is cancelled. The socket is quick, and asking makes sure. */
    suspend fun follow() = coroutineScope {
        val id = trip?.id ?: return@coroutineScope
        account?.phone?.takeIf { it.isNotEmpty() }?.let { phone ->
            launch {
                client.events(phone).collect { event ->
                    client.note("heard ${event.type} ${event.status.orEmpty()} by=${event.by} mine=${event.tripId == id}")
                    if (event.tripId != null && event.tripId != id) return@collect
                    // It can be about another trip, so the trip itself is asked.
                    if (event.tripId == null && event.type.startsWith("trip_")) {
                        refresh(id)
                        return@collect
                    }
                    val now = trip?.takeIf { it.id == id } ?: return@collect
                    when (event.type) {
                        "driver_location" -> event.point?.let { trip = now.copy(taxi = it) } // Too often to write each down.
                        "trip_started" -> keep(now.copy(stage = now.stage.after("STARTED")))
                        "trip_completed" -> keep(now.copy(stage = now.stage.after("COMPLETED")))
                        "trip_cancelled" -> keep(now.copy(stage = now.stage.after("CANCELLED"), cancelledBy = event.by))
                        "trip_status_update" -> keep(now.copy(stage = now.stage.after(event.status)))
                        "new_chat_message" -> loadChat()
                    }
                    if (event.type.startsWith("trip_")) refresh(id)
                }
            }
        }
        launch {
            while (trip?.takeIf { it.id == id }?.let { it.stage < TripStage.STARTED } == true) {
                val uuid = account?.uuid
                val point = here
                if (uuid != null && point != null) client.hereIam(uuid, id, point)
                delay(2_000)
            }
        }
        while (trip?.takeIf { it.id == id }?.isOver == false) {
            refresh(id)
            if (trip?.stage != TripStage.SEARCHING) looks = 0 else if (++looks >= LOOKS) waitedLong = true
            delay(5_000)
        }
    }

    private suspend fun refresh(id: String) {
        val uuid = account?.uuid ?: return
        try {
            val news = client.news(uuid, id)
            // The status of a trip without a driver, or with one that has finished, comes from elsewhere.
            val status = news?.status?.takeIf(::isKnown) ?: client.status(uuid, id)
            val now = trip?.takeIf { it.id == id } ?: return
            turnedDown = if (news == null && now.stage == TripStage.SEARCHING && isTurnedDown(status)) turnedDown + 1 else 0
            // Another driver can still take it, unless nothing changes for a while.
            val nobody = turnedDown >= TURNED_DOWN
            val stage = if (nobody) TripStage.CANCELLED else (if (news == null) now.stage else now.stage.after("ASSIGNED")).after(status)
            if (stage != now.stage || turnedDown == 1) client.note("status=$status driver=${news != null} ${now.stage} > $stage")
            // Only the list of trips says why.
            val ended = if (stage == TripStage.CANCELLED && now.why == null && !nobody) client.trips(uuid).find { it.id == id } else null
            keep(
                now.copy(
                    stage = stage,
                    cancelledBy = if (nobody) "nobody" else now.cancelledBy ?: ended?.cancelledBy,
                    why = now.why ?: ended?.why,
                    driver = news?.driver?.let { it.copy(vehicleId = it.vehicleId ?: now.driver?.vehicleId) } ?: now.driver,
                    pin = news?.pin ?: now.pin,
                    eta = news?.eta ?: now.eta,
                    fare = news?.fare ?: now.fare,
                    taxi = news?.taxi ?: now.taxi,
                    paid = now.paid || news?.paid == true || status.equals("paid", ignoreCase = true),
                ),
            )
        } catch (problem: SignedOut) {
            fail(problem)
        } catch (_: TaxiError) {
            // Asked again in a moment.
        }
    }

    /** Opens a trip that was ordered elsewhere, or for later, once a driver has it. */
    fun findTrip() {
        val uuid = account?.uuid ?: return
        if (trip != null) return
        viewModelScope.launch {
            try {
                val found = client.trips(uuid).find { it.isUnderWay && it.places.size == 2 } ?: return@launch
                if (trip == null && !busy) keep(TaxiTrip(found.id, found.places, found.fare))
            } catch (_: TaxiError) {
                // Looked for again the next time.
            }
        }
    }

    fun cancel(reason: String) {
        val uuid = account?.uuid ?: return
        val open = trip ?: return
        send {
            if (cancelOpen(uuid, open.id, reason)) closeTrip()
        }
    }

    /** False when the trip had ended by itself, which then shows with how it ended. */
    private suspend fun cancelOpen(uuid: String, id: String, reason: String): Boolean {
        try {
            client.cancel(uuid, id, reason)
            return true
        } catch (_: AlreadyEnded) {
            refresh(id)
        }
        // Nothing says how it ended, only that it did.
        trip?.takeIf { it.id == id && it.stage < TripStage.COMPLETED }?.let { keep(it.copy(stage = TripStage.CANCELLED, cancelledBy = "ended")) }
        return false
    }

    fun rate(vehicle: Int, driver: Int, driving: Int, manner: Int, message: String) {
        val uuid = account?.uuid ?: return
        val done = trip ?: return
        send {
            client.rate(uuid, done, vehicle, driver, driving, manner, message)
            closeTrip()
        }
    }

    fun closeTrip() {
        keep(null)
        chat = emptyList()
        if (page == TaxiPage.CHAT) page = null
        startOver()
    }

    // --- Messages --------------------------------------------------------------------

    var chat by mutableStateOf<List<ChatMessage>>(emptyList())
        private set

    suspend fun loadChat() {
        val uuid = account?.uuid ?: return
        val id = trip?.id ?: return
        try {
            chat = client.chat(uuid, id)
        } catch (problem: SignedOut) {
            fail(problem)
        } catch (_: TaxiError) {
            // Asked again in a moment.
        }
    }

    fun say(text: String, onSent: () -> Unit) {
        val uuid = account?.uuid ?: return
        val id = trip?.id ?: return
        send {
            client.say(uuid, id, text)
            onSent()
            loadChat()
        }
    }

    // --- Trips before and to come ----------------------------------------------------

    var trips by mutableStateOf<List<PastTrip>?>(null)
        private set

    fun loadTrips() {
        val uuid = account?.uuid ?: return
        viewModelScope.launch {
            try {
                trips = client.trips(uuid)
            } catch (problem: TaxiError) {
                fail(problem)
            }
        }
    }

    fun cancelScheduled(id: String) {
        val uuid = account?.uuid ?: return
        send {
            try {
                client.cancel(uuid, id, "Customer cancelled scheduled ride")
            } catch (_: AlreadyEnded) {
                // The list then shows how it ended.
            }
            trips = client.trips(uuid)
        }
    }

    // --- Payment ---------------------------------------------------------------------

    var payment by mutableStateOf<TaxiPayment?>(null)
        private set
    /** Paying by card in the app itself. */
    var checkout by mutableStateOf<TaxiCheckout?>(null)
        private set
    var banks by mutableStateOf(BANKS)
        private set

    private fun openPayment(path: String, amount: Double, forTrip: Boolean) {
        if (payment != null) return
        checkout = TaxiCheckout(TaxiServices.makeBank, amount, { client.paymentOrder(path, amount) }, client::openPayment, ::paid)
        payment = TaxiPayment(forTrip, amount)
        viewModelScope.launch {
            try {
                client.paymentSites().takeIf { it.isNotEmpty() }?.let { banks = it }
            } catch (_: TaxiError) {
                // The list in the app is used.
            }
        }
    }

    fun payByCard() {
        val open = trip?.takeIf { it.canPay } ?: return
        val uuid = account?.uuid ?: return
        openPayment("bml-card?trip_id=${open.id}&customer_uuid=$uuid", open.fare ?: return, true)
    }

    fun topUp(amount: Double) {
        openPayment("wallet-topup?customer_uuid=${account?.uuid ?: return}", amount, false)
    }

    fun payFromWallet() {
        val open = trip?.takeIf { it.canPay } ?: return
        send {
            try {
                client.payFromWallet(open.id)
                trip?.takeIf { it.id == open.id }?.let { keep(it.copy(paid = true)) }
            } catch (_: NoAnswer) {
                throw TaxiError("There was no answer. Check your wallet before you pay again.")
            } finally {
                refresh(open.id)
                refreshAccount()
            }
        }
    }

    private fun paid() {
        payment = payment?.takeIf { !it.isPaid }?.copy(isPaid = true) ?: return
        // Whether Malé Taxi knows is asked from its server.
        viewModelScope.launch { trip?.let { refresh(it.id) } }
        refreshAccount()
    }

    fun closePayment() {
        // Never while the bank is being talked to about the money.
        if (checkout?.close() == false) return
        checkout = null
        payment = null
        refreshAccount()
        viewModelScope.launch { trip?.let { refresh(it.id) } }
    }

    override fun onCleared() {
        checkout?.abandon()
    }

    init {
        if (application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) client.note = { Log.i("NiyamiTaxi", it) }
        refreshAccount()
        findTrip()
    }

    private companion object {
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:00", Locale.US)
    }
}
