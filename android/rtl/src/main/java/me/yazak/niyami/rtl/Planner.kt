package me.yazak.niyami.rtl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.People
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter
import java.util.Locale
import me.yazak.niyami.rtl.domain.Matcher
import me.yazak.niyami.rtl.domain.Network
import me.yazak.niyami.rtl.domain.Now
import me.yazak.niyami.rtl.domain.TravelPlace
import me.yazak.niyami.rtl.domain.areaName
import me.yazak.niyami.rtl.domain.shortCode
import me.yazak.niyami.support.ActiveTickets
import me.yazak.niyami.support.CountRow
import me.yazak.niyami.support.DateSheet
import me.yazak.niyami.support.FieldRow
import me.yazak.niyami.support.HomeButton
import me.yazak.niyami.support.HomeField
import me.yazak.niyami.support.HomeSheet
import me.yazak.niyami.support.HomeStyle
import me.yazak.niyami.support.LocalActiveTickets
import me.yazak.niyami.support.PlaceList
import me.yazak.niyami.support.PlaceOption
import me.yazak.niyami.support.RoutePicker
import me.yazak.niyami.support.Theme
import me.yazak.niyami.support.TripEnd
import me.yazak.niyami.support.TripField
import me.yazak.niyami.support.morph

/** A place to choose, with the [detail] that tells it from others of the same name. */
data class Spot(val id: String, val name: String, val detail: String? = null, val code: String = shortCode(name))

/** From and to, each chosen from the places that are possible there. */
@Composable
fun PlacePicker(
    from: Spot?,
    to: Spot?,
    origins: List<Spot>,
    destinations: List<Spot>,
    canSwap: Boolean,
    onSwap: () -> Unit,
    enabled: Boolean = true,
    showsNames: Boolean = true,
    onFrom: (Spot) -> Unit,
    onTo: (Spot) -> Unit,
) {
    // The end being chosen: true is where the trip starts.
    var choosing by remember { mutableStateOf<Boolean?>(null) }
    @Composable
    fun end(spot: Spot?, start: Boolean) = TripEnd(
        stringResource(if (start) R.string.from else R.string.to),
        spot?.code,
        spot?.name ?: stringResource(R.string.choose),
        showsNames,
    ) { if (enabled) choosing = start }
    RoutePicker(end(from, true), end(to, false), stringResource(R.string.swap), canSwap && enabled, onSwap)
    val start = choosing ?: return
    SpotSheet(stringResource(if (start) R.string.from else R.string.to), if (start) origins else destinations, (if (start) from else to)?.id, { choosing = null }) {
        choosing = null
        if (start) onFrom(it) else onTo(it)
    }
}

@Composable
private fun SpotSheet(title: String, spots: List<Spot>, selected: String?, onClose: () -> Unit, onPick: (Spot) -> Unit) =
    HomeSheet(title, onClose, isFull = true, stringResource(R.string.close)) {
        PlaceList(
            spots.map { PlaceOption(it.id, it.code, it.name, it.detail) }, selected, stringResource(R.string.search_places), stringResource(R.string.nothing_found),
            find = { typed, it -> Matcher(typed).matches(it.name, it.detail, it.code) },
        ) { id -> spots.find { it.id == id }?.let(onPick) }
    }

private fun TravelPlace.spot(area: String?) = Spot(id, name, listOfNotNull(detail, area).distinct().joinToString().ifEmpty { null }, code)

/** Where a trip goes. The places around the visitor come first, and then those further away. */
@Composable
fun TripPlaces(model: RtlModel, networks: List<Network>) {
    val near = networks.firstOrNull()
    val spots = remember(networks) { networks.flatMap { network -> network.places.map { it.spot(areaName(network.area).takeIf { network !== near }) } } }
    val from = spots.find { it.id == model.from }
    val to = spots.find { it.id == model.to }
    // Nothing goes from one network to another.
    fun reaches(start: String, end: String) = networks.any { network -> network.places.any { it.id == start } && network.places.any { it.id == end } }
    val destinations = remember(networks, model.from) {
        val network = networks.find { network -> network.places.any { it.id == model.from } } ?: return@remember spots
        val ids = network.places.map { it.id }.toSet()
        spots.filter { it.id in ids }
    }
    PlacePicker(
        from, to, spots, destinations,
        canSwap = from != null || to != null,
        onSwap = { model.pick(model.to, model.from) },
        // Islands are named under their code, and single stops are only the code.
        showsNames = networks.any { network -> network.places.any { it.island != null && (it.id == model.from || it.id == model.to) } },
        onFrom = { chosen -> model.pick(chosen.id, model.to?.takeIf { it != chosen.id && reaches(chosen.id, it) }) },
        onTo = { chosen -> model.pick(model.from?.takeIf { it != chosen.id && reaches(it, chosen.id) }, chosen.id) },
    )
}

/** How a trip is made, and the button that looks for it. */
@Composable
fun TripOptions(model: RtlModel, now: Now, modifier: Modifier = Modifier, onSearch: () -> Unit) = Column(modifier.padding(top = HomeStyle.gap), Arrangement.spacedBy(HomeStyle.gap)) {
    var sheet by remember { mutableStateOf<TripSheet?>(null) }
    FieldRow {
        TripField(stringResource(R.string.trip), model.round, stringResource(R.string.one_way), stringResource(R.string.return_trip)) { model.round = !model.round }
        HomeField(stringResource(R.string.passengers), rememberVectorPainter(Icons.Outlined.People), pluralStringResource(R.plurals.travellers, model.count, model.count)) { sheet = TripSheet.PEOPLE }
    }
    FieldRow {
        HomeField(
            stringResource(R.string.departing_on),
            rememberVectorPainter(Icons.Outlined.CalendarMonth),
            model.date?.takeIf { it > now.date }?.format(SHORT_DATE) ?: stringResource(R.string.today),
            showsArrow = true,
        ) { sheet = TripSheet.DATE }
    }
    HomeButton(
        stringResource(if (model.mode == Mode.FERRIES) R.string.search_ferries else R.string.search_buses),
        Modifier.padding(top = 4.dp).morph("action"),
        enabled = model.from != null && model.to != null,
        busy = model.searching,
        onClick = onSearch,
    )
    if (model.noRoute) Muted(stringResource(R.string.no_direct), Modifier.fillMaxWidth(), TextAlign.Center)
    when (sheet) {
        TripSheet.PEOPLE -> HomeSheet(stringResource(R.string.passengers), { sheet = null }, close = stringResource(R.string.close)) {
            CountRow(stringResource(R.string.passengers), model.count, 1..MOST_PEOPLE) { model.count = it }
            HomeButton(stringResource(R.string.done)) { sheet = null }
        }
        TripSheet.DATE -> DateSheet(
            stringResource(R.string.date), stringResource(R.string.done), model.date?.coerceAtLeast(now.date) ?: now.date, now.date, onClose = { sheet = null },
        ) { model.date = it.takeIf { day -> day != now.date } }
        null -> Unit
    }
}

private enum class TripSheet { PEOPLE, DATE }

private const val MOST_PEOPLE = 10
private val SHORT_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)

/** The tickets that can still be used: those of every service, or only of this page when nobody knows the others. */
@Composable
fun YourTickets(model: RtlModel, modifier: Modifier = Modifier) {
    val place = modifier.padding(start = Theme.gutter, end = Theme.gutter, top = 26.dp)
    LocalActiveTickets.current?.let { return it(place) }
    val kept by model.wallet.tickets.collectAsState()
    val (old, current) = kept.filter { it.paid && it.service.isIn(model.mode) }.partition { it.expired(System.currentTimeMillis()) }
    ActiveTickets(current.map { it.active { model.open(Screen.Bought(it.id)) } }, place, { model.choose(Tab.TICKETS) }.takeIf { old.isNotEmpty() || current.isNotEmpty() })
}
