package me.yazak.niyami.rtl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.People
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale
import me.yazak.niyami.pay.CardFields
import me.yazak.niyami.rtl.R
import me.yazak.niyami.rtl.domain.FerryTrip
import me.yazak.niyami.rtl.domain.Line
import me.yazak.niyami.rtl.domain.Now
import me.yazak.niyami.rtl.domain.Place
import me.yazak.niyami.rtl.domain.Service
import me.yazak.niyami.rtl.domain.TicketOrder
import me.yazak.niyami.rtl.domain.TicketType
import me.yazak.niyami.rtl.domain.Tickets
import me.yazak.niyami.rtl.domain.isEmail
import me.yazak.niyami.rtl.domain.islandKey
import me.yazak.niyami.rtl.domain.tidy
import me.yazak.niyami.support.BottomAction
import me.yazak.niyami.support.Choice
import me.yazak.niyami.support.ChoiceList
import me.yazak.niyami.support.CountRow
import me.yazak.niyami.support.FieldRow
import me.yazak.niyami.support.FormSection
import me.yazak.niyami.support.HomeButton
import me.yazak.niyami.support.HomeField
import me.yazak.niyami.support.HomeLink
import me.yazak.niyami.support.HomeSheet
import me.yazak.niyami.support.TextRow
import me.yazak.niyami.support.Theme

/** Orders tickets and pays for them, starting from the trip that was searched for. */
@Composable
fun TicketScreen(line: Line, trips: List<FerryTrip>?, now: Now, model: RtlModel) {
    DisposableEffect(Unit) { onDispose(model::clearOrderError) }
    if (line.service == Service.ATOLL_FERRY) return FerryTicketScreen(line, trips, now, model)
    val tickets = rememberLoaded("tickets ${line.id}") { model.rtl.tickets(line.id) }
    Show(tickets, stringResource(R.string.loading_tickets)) {
        if (it.types.isEmpty()) {
            Notice(
                stringResource(R.string.no_tickets),
                stringResource(R.string.no_tickets_detail),
                stringResource(R.string.back_to_route),
                model::back,
            )
        } else {
            Order(line, it, model)
        }
    }
}

@Composable
private fun Order(line: Line, tickets: Tickets, model: RtlModel) {
    val trip = model.screen as? Screen.Ticket
    // A return is only sold on some routes.
    val single = tickets.types.find { it.name.contains("single", ignoreCase = true) } ?: tickets.types.first()
    val both = tickets.types.find { it.name.contains("return", ignoreCase = true) }
    val start = if (trip?.round == true) both ?: single else single
    fun placeOf(name: String?) = name?.ifEmpty { null }?.let { start.places.find { place -> islandKey(place.name) == islandKey(it) }?.code }
    val sold = remember { (placeOf(trip?.from) to placeOf(trip?.to)).takeIf { (a, b) -> start.fares.any { it.from == a && it.to == b } } }
    var code by rememberSaveable { mutableStateOf(start.code) }
    var count by rememberSaveable { mutableIntStateOf((trip?.count ?: 1).coerceIn(1, tickets.maxTickets.coerceAtLeast(1))) }
    var from by rememberSaveable { mutableStateOf(sold?.first) }
    var to by rememberSaveable { mutableStateOf(sold?.second) }
    var email by rememberSaveable { mutableStateOf(model.email) }
    val card = model.checkout.card
    var checked by rememberSaveable { mutableStateOf(false) }
    val busy = model.ordering
    val type = tickets.types.find { it.code == code } ?: tickets.types.first()
    val fare = if (type.fares.isEmpty()) type.fare else type.fares.find { it.from == from && it.to == to }?.fare
    val badEmail = checked && !isEmail(email.trim())
    var sheet by remember { mutableStateOf<TicketSheet?>(null) }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Theme.gutter, vertical = 12.dp),
            Arrangement.spacedBy(20.dp),
        ) {
            FieldRow {
                HomeField(stringResource(R.string.ticket), rememberVectorPainter(Icons.Outlined.ConfirmationNumber), type.name, enabled = !busy) { sheet = TicketSheet.TYPE }
                HomeField(stringResource(R.string.ticket_number), rememberVectorPainter(Icons.Outlined.People), pluralStringResource(R.plurals.ticket_count, count, count), enabled = !busy) { sheet = TicketSheet.COUNT }
            }
            HomeLink(stringResource(R.string.times)) { if (!busy) model.open(Screen.Route(line.id, full = true)) }
            if (type.fares.isNotEmpty()) {
                Journey(type, from, to, !busy) { start, end ->
                    from = start
                    to = end
                }
            }
            FormSection {
                TextRow(
                    stringResource(R.string.email), email, { email = it },
                    hint = stringResource(R.string.email_help).takeIf { badEmail },
                    keyboard = KeyboardType.Email,
                    autofill = ContentType.EmailAddress,
                    enabled = !busy,
                    help = stringResource(R.string.email_order),
                )
            }
            CardFields(card, enabled = !busy)
            TicketStub(line, "$count × ${type.name}", fare?.let { money(it * count) })
            if (trip?.round == true && both == null) Muted(stringResource(R.string.no_return))
            Problem(model.orderError?.let { stringResource(R.string.not_charged, it.text()) })
        }
        BottomAction(
            if (fare == null) stringResource(R.string.pay) else stringResource(R.string.pay_amount, money(fare * count)),
            onClick = {
                checked = true
                if (isEmail(email.trim()) && fare != null) {
                    model.email = email.trim()
                    model.order(TicketOrder(line.id, type.code, count, email.trim(), from, to), fare * count)
                }
            },
            enabled = fare != null && card.isValid,
            icon = Icons.Default.CreditCard,
            busy = busy,
        )
    }
    when (sheet) {
        TicketSheet.TYPE -> HomeSheet(stringResource(R.string.ticket), { sheet = null }, close = stringResource(R.string.close)) {
            ChoiceList(
                tickets.types.map { item -> Choice(item, item.name, detail = item.fare?.let { stringResource(R.string.price, fareText(it)) }) },
                isSelected = { it == type },
            ) {
                if (it != type) {
                    code = it.code
                    from = null
                    to = null
                }
                sheet = null
            }
        }
        TicketSheet.COUNT -> HomeSheet(stringResource(R.string.ticket_number), { sheet = null }, close = stringResource(R.string.close)) {
            CountRow(stringResource(R.string.tickets), count, 1..tickets.maxTickets) { count = it }
            HomeButton(stringResource(R.string.done)) { sheet = null }
        }
        null -> Unit
    }
}

private enum class TicketSheet { TYPE, COUNT }

@Composable
fun money(amount: Double) = stringResource(R.string.price, "%,.2f".format(Locale.UK, amount))

/** Where a ticket priced by distance is from and to. Only offers places that RTL sells a journey between. */
@Composable
private fun Journey(
    type: TicketType,
    from: String?,
    to: String?,
    enabled: Boolean,
    onChange: (String?, String?) -> Unit,
) {
    fun sells(start: String?, end: String?) = type.fares.any { it.from == start && it.to == end }
    val origins = type.places.filter { place -> type.fares.any { it.from == place.code } }
    val destinations = type.places.filter { place ->
        type.fares.any { it.to == place.code && (from == null || it.from == from) }
    }
    fun spot(place: Place) = Spot(place.code, tidy(place.name))
    val starts = origins.map(::spot)
    val ends = destinations.map(::spot)
    PlacePicker(
        starts.find { it.id == from },
        type.places.find { it.code == to }?.let(::spot),
        starts, ends,
        canSwap = sells(to, from),
        onSwap = { onChange(to, from) },
        enabled = enabled,
        onFrom = { onChange(it.id, to.takeIf { end -> sells(it.id, end) }) },
        onTo = { onChange(from, it.id) },
    )
}
