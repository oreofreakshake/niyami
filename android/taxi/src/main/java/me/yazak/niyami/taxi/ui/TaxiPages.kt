package me.yazak.niyami.taxi.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.yazak.niyami.support.BeaconButton
import me.yazak.niyami.support.DialogAction
import me.yazak.niyami.support.Form
import me.yazak.niyami.support.FormSection
import me.yazak.niyami.support.HomeDialog
import me.yazak.niyami.support.HomeLink
import me.yazak.niyami.support.HomeSearch
import me.yazak.niyami.support.HomeSheet
import me.yazak.niyami.support.HomeStyle
import me.yazak.niyami.support.LinkRow
import me.yazak.niyami.support.NiyamiScreen
import me.yazak.niyami.support.PlaceRow
import me.yazak.niyami.support.RoundButton
import me.yazak.niyami.support.RowDivider
import me.yazak.niyami.support.TextRow
import me.yazak.niyami.support.Theme
import me.yazak.niyami.support.ValueRow
import me.yazak.niyami.support.homeFrame
import me.yazak.niyami.taxi.data.Account
import me.yazak.niyami.taxi.data.PastTrip
import me.yazak.niyami.taxi.data.TaxiPlace
import me.yazak.niyami.taxi.data.TaxiPoint
import me.yazak.niyami.taxi.logic.money
import me.yazak.niyami.taxi.logic.reasonText

/** The taxi page that is open, on the whole screen. It looks like the pages for buses and ferries. */
@Composable
fun TaxiPages(model: TaxiModel) {
    val page = model.page ?: return
    BackHandler(onBack = model::back)
    NiyamiScreen(
        when (page) {
            TaxiPage.SEARCH -> return
            TaxiPage.ACCOUNT -> "Your taxi account"
            TaxiPage.TRIPS -> "Your trips"
            TaxiPage.CHAT -> model.trip?.driver?.name ?: "Driver"
        },
        model::back,
    ) { padding ->
        when (page) {
            TaxiPage.SEARCH -> Unit
            TaxiPage.ACCOUNT -> AccountPage(model, padding)
            TaxiPage.TRIPS -> Trips(model, padding)
            TaxiPage.CHAT -> Chat(model, Modifier.padding(padding))
        }
    }
}

/** Asks who is travelling, as part of planning the trip. */
@Composable
internal fun Identify(model: TaxiModel) {
    var phone by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val isCode = model.pending != null
    BackHandler(onBack = model::stopIdentifying)
    LaunchedEffect(isCode) { focus.requestFocus() }
    Row(Modifier.padding(start = Theme.gutter, end = Theme.gutter, top = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onClick = model::stopIdentifying)
        Title(if (isCode) "Enter the code" else "Your number")
    }
    Column(Modifier.padding(start = Theme.gutter, end = Theme.gutter, top = HomeStyle.gap), Arrangement.spacedBy(HomeStyle.gap)) {
        if (isCode) {
            Quiet("Sent by SMS to +960 $phone.")
            val send: () -> Unit = { if (code.length in 4..6) model.confirm(code, name.trim(), phone) }
            Column(Modifier.homeFrame()) {
                TextRow(
                    "Code", code, { text -> code = text.filter { it.isDigit() }.take(6) }, Modifier.focusRequester(focus),
                    keyboard = KeyboardType.NumberPassword, autofill = ContentType.SmsOtpCode, onDone = send,
                )
            }
            Problem(model.error, Modifier)
            MainButton("Continue", model.busy, code.length in 4..6) { send() }
            return@Column
        }
        val complete = phone.length == 7 && (!model.isNew || name.trim().length in 2..100 && (email.isBlank() || "@" in email))
        val next: () -> Unit = {
            if (complete) {
                code = ""
                if (model.isNew) model.register(name.trim(), email.trim(), phone) else model.signIn(phone)
            }
        }
        Column(Modifier.homeFrame()) {
            TextRow(
                "Mobile number", phone,
                { text ->
                    phone = text.filter { it.isDigit() }.take(7)
                    // Another number can have an account.
                    if (model.isNew && model.error != null) model.askName(false)
                },
                Modifier.focusRequester(focus),
                keyboard = KeyboardType.Phone, autofill = ContentType.PhoneNumberDevice, prefix = "+960 ", onDone = next.takeIf { !model.isNew },
            )
            if (model.isNew) {
                RowDivider()
                TextRow("Name", name, { name = it }, capitalization = KeyboardCapitalization.Words, autofill = ContentType.PersonFullName)
                RowDivider()
                TextRow("Email (optional)", email, { email = it }, keyboard = KeyboardType.Email, autofill = ContentType.EmailAddress, onDone = next)
            }
        }
        Problem(model.error, Modifier)
        MainButton("Send me a code", model.busy, complete, onClick = next)
        HomeLink(if (model.isNew) "I have used this number before" else "First time? Add your name", enabled = !model.busy) { model.askName(!model.isNew) }
        Quiet("Malé Taxi drives you. It gets your number, trips and places, and its terms apply.")
    }
}

/**
 * Chooses a place, in the same sheet as for buses and ferries. [here] is where the visitor is, when
 * that is known, and [find] looks for places that the app knows by itself.
 */
@Composable
fun TaxiSearchSheet(model: TaxiModel, here: TaxiPoint?, find: (String) -> List<TaxiPlace>) {
    if (model.page != TaxiPage.SEARCH) return
    var text by rememberSaveable(model.choosing) { mutableStateOf("") }
    val known = remember(text, find) { if (text.trim().length < 2) emptyList() else find(text).take(5) }
    HomeSheet(placeLabel(model.choosing, model.places.size), model::back, isFull = true) {
        HomeSearch(
            text,
            {
                text = it
                model.search(it)
            },
            "Search a street, building or place",
        )
        Problem(model.error)
        val hints = model.hints
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = Theme.gutter, end = Theme.gutter, top = 6.dp, bottom = 24.dp)) {
            items(known) { place -> Found(place.name, Icons.Outlined.DirectionsBus, "Bus stop", !model.busy) { model.set(place) } }
            if (hints != null) {
                items(hints, key = { it.id }) { hint -> Found(hint.name.removeSuffix(", Maldives"), Icons.Outlined.Place, enabled = !model.busy) { model.take(hint) } }
                if (hints.isEmpty() && known.isEmpty()) item { Quiet("Nothing found. Try another name, or choose it on the map.", Modifier.padding(vertical = 16.dp)) }
            }
            if (here != null) item { Found("My location", Icons.Outlined.MyLocation) { model.takeHere(here) } }
            item { Found("Choose on the map", Icons.Outlined.Map, onClick = model::chooseOnMap) }
            if (hints == null) items(model.recent) { place -> Found(place.name, Icons.Outlined.History) { model.set(place) } }
        }
    }
}

@Composable
private fun Found(name: String, icon: ImageVector, detail: String? = null, enabled: Boolean = true, onClick: () -> Unit) =
    PlaceRow(name, detail, enabled = enabled, onClick = onClick) { Icon(icon, null, Modifier.size(20.dp), tint = it) }

@Composable
private fun AccountPage(model: TaxiModel, padding: PaddingValues) {
    val account: Account = model.account ?: return
    var amount by rememberSaveable { mutableStateOf("") }
    val isRight = (amount.toIntOrNull() ?: 0) in 30..50_000
    val add = { if (isRight) model.topUp(amount.toDouble()) }
    Form(padding) {
        FormSection {
            ValueRow("Name", account.name.ifEmpty { "Malé Taxi customer" })
            RowDivider()
            ValueRow("Mobile number", account.phone)
            if (account.email.isNotEmpty()) {
                RowDivider()
                ValueRow("Email", account.email)
            }
        }
        FormSection { LinkRow("Your trips") { model.open(TaxiPage.TRIPS) } }
        FormSection("Wallet") {
            ValueRow("Balance", account.wallet?.let(::money) ?: "–")
            RowDivider()
            TextRow(
                "Amount to add", amount, { text -> amount = text.filter { it.isDigit() }.take(5) },
                keyboard = KeyboardType.Number, help = "From MVR 30 to MVR 50,000", prefix = "MVR ", onDone = add,
            )
        }
        Problem(model.error, Modifier)
        BeaconButton("Add to wallet", add, enabled = isRight, busy = model.busy)
        HomeLink("Sign out", enabled = !model.busy, onClick = model::signOut)
    }
}

@Composable
private fun Trips(model: TaxiModel, padding: PaddingValues) {
    var cancelling by remember { mutableStateOf<PastTrip?>(null) }
    val trips = model.trips
    LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = Theme.gutter, vertical = 12.dp)) {
        item { Problem(model.error, Modifier.padding(bottom = 12.dp)) }
        if (trips == null && model.error == null) item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() } }
        if (trips?.isEmpty() == true) item { Quiet("No trips yet.") }
        itemsIndexed(trips.orEmpty(), key = { _, trip -> trip.id }) { index, trip ->
            val top = if (index == 0) Theme.cardRadius else 0.dp
            val bottom = if (index == trips.orEmpty().lastIndex) Theme.cardRadius else 0.dp
            Column(Modifier.clip(RoundedCornerShape(top, top, bottom, bottom)).background(Theme.surface)) {
                if (index > 0) RowDivider()
                ListItem(
                    { Text("${trip.from} – ${trip.to}", style = Theme.body) },
                    supportingContent = {
                        val status = trip.status.replace('_', ' ').replaceFirstChar { it.uppercase() }
                        Text(listOfNotNull(trip.date?.take(16)?.replace('T', ' '), status, reasonText(trip.why)).joinToString(" · "))
                    },
                    trailingContent = {
                        if (trip.scheduled && trip.status in setOf("pending", "requested", "scheduled")) {
                            FilledTonalButton({ cancelling = trip }, enabled = !model.busy) { Text("Cancel") }
                        } else if (trip.fare != null) {
                            Text(money(trip.fare))
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
    cancelling?.let { trip ->
        HomeDialog(
            "Cancel this booking?", "${trip.from} – ${trip.to}",
            listOf(DialogAction("Cancel booking") {
                cancelling = null
                model.cancelScheduled(trip.id)
            }),
            cancel = "Keep", onCancel = { cancelling = null },
        )
    }
}

@Composable
private fun Chat(model: TaxiModel, modifier: Modifier) {
    var text by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(model.trip?.id) {
        while (true) {
            model.loadChat()
            delay(5_000)
        }
    }
    Column(modifier.fillMaxSize()) {
        // From the bottom, so that the newest is always in view.
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true) {
            items(model.chat.asReversed()) { message ->
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = Theme.gutter, vertical = 4.dp),
                    if (message.mine) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (message.mine) Theme.accent else Theme.surface,
                    ) { Text(message.text, Modifier.widthIn(max = 280.dp).padding(horizontal = 14.dp, vertical = 8.dp)) }
                }
            }
        }
        Problem(model.error)
        Row(Modifier.padding(start = Theme.gutter, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Theme.surface)) {
                TextRow("Message", text, { text = it }, capitalization = KeyboardCapitalization.Sentences)
            }
            IconButton({ model.say(text.trim()) { text = "" } }, enabled = text.isNotBlank() && !model.busy) {
                Icon(Icons.AutoMirrored.Outlined.Send, "Send")
            }
        }
    }
}
