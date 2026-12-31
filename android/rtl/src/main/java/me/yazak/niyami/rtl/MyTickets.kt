package me.yazak.niyami.rtl

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.yazak.niyami.rtl.domain.BoughtTicket
import me.yazak.niyami.rtl.domain.Pass
import me.yazak.niyami.rtl.domain.Service
import me.yazak.niyami.rtl.domain.shortCode
import me.yazak.niyami.support.ActiveTicket
import me.yazak.niyami.support.DialogAction
import me.yazak.niyami.support.FormSection
import me.yazak.niyami.support.HomeDialog
import me.yazak.niyami.support.RowDivider
import me.yazak.niyami.support.Theme

private val WHEN = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.UK).withZone(ZoneId.of("Indian/Maldives"))

private fun moment(millis: Long) = WHEN.format(Instant.ofEpochMilli(millis))

@Composable
private fun BoughtTicket.name() =
    title ?: passes.firstOrNull()?.type ?: stringResource(if (service == Service.BUS) R.string.bus_ticket else R.string.ferry_ticket)

/** Every ticket that was bought on this page, with those that can still be used first. */
@Composable
fun TicketsScreen(model: RtlModel, back: () -> Unit) {
    val kept by model.wallet.tickets.collectAsState()
    val now = System.currentTimeMillis()
    val (old, current) = kept.filter { it.paid && it.service.isIn(model.mode) }.partition { it.expired(now) }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(back, Modifier.padding(start = 8.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            Box(Modifier.weight(1f)) { PageTitle(stringResource(if (model.mode == Mode.BUSES) R.string.bus_tickets else R.string.ferry_tickets)) }
        }
        if (current.isEmpty() && old.isEmpty()) {
            Notice(stringResource(R.string.no_bought), stringResource(R.string.no_bought_detail))
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = Theme.gutter, end = Theme.gutter, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(current, { _, it -> it.id }) { index, it -> TicketPass(it, false, strong = index == 0) { model.open(Screen.Bought(it.id)) } }
                if (old.isNotEmpty()) {
                    item {
                        Text(stringResource(R.string.expired_tickets), Modifier.padding(top = 16.dp), Theme.ink, style = Theme.heading(20))
                    }
                }
                items(old, { it.id }) { TicketPass(it, true, strong = false) { model.open(Screen.Bought(it.id)) } }
            }
        }
    }
}

/** The same boarding pass that flights have. */
@Composable
private fun TicketPass(ticket: BoughtTicket, expired: Boolean, strong: Boolean, onOpen: (() -> Unit)? = null) {
    val boat = ticket.service != Service.BUS
    val pass = ticket.passes.firstOrNull()
    val kind = stringResource(if (boat) R.string.ferry_short else R.string.bus_short)
    val from = ticket.from
    val to = ticket.to
    val until = ticket.until
    BoardingPass(
        names = if (from != null && to != null) codes(from, to) else Ends(kind, ticket.number.ifEmpty { stringResource(R.string.rtl_short) }),
        details = if (from != null && to != null) Ends(from, to)
        else Ends(ticket.detail ?: pass?.type ?: ticket.name(), pass?.routes?.joinToString() ?: ""),
        labels = Ends(
            stringResource(R.string.paid_price),
            stringResource(if (until == null) R.string.bought_on else if (expired) R.string.expired_tickets else R.string.valid_to),
        ),
        values = Ends(ticket.price ?: pass?.price ?: "–", moment(until ?: ticket.boughtAt)),
        stub = stringResource(R.string.rtl_short),
        boat = boat,
        strong = strong && !expired,
        modifier = Modifier.alpha(if (expired) 0.55f else 1f),
        note = when {
            ticket.passes.size > 1 -> pluralStringResource(R.plurals.passes, ticket.passes.size, ticket.passes.size)
            else -> pass?.trips?.toIntOrNull()?.let { pluralStringResource(R.plurals.trip_count, it, it) }
        },
        onClick = onOpen,
    )
}

private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.UK).withZone(ZoneId.of("Indian/Maldives"))

/** Where it goes, or what it is for when RTL doesn't say. */
@Composable
fun BoughtTicket.trip(): String {
    val from = from
    val to = to
    return if (from != null && to != null) "$from – $to" else name()
}

@Composable
fun BoughtTicket.validity() = until?.let { stringResource(R.string.valid_until, DAY.format(Instant.ofEpochMilli(it))) }
    ?: stringResource(R.string.bought_at, DAY.format(Instant.ofEpochMilli(boughtAt)))

/** What shows of it under the search. */
@Composable
fun BoughtTicket.active(onOpen: () -> Unit): ActiveTicket {
    val boat = service != Service.BUS
    val from = from
    val to = to
    val kind = stringResource(if (boat) R.string.ferry_short else R.string.bus_short)
    return ActiveTicket(
        id,
        if (number.isBlank()) stringResource(if (boat) R.string.ferry else R.string.bus) else stringResource(if (boat) R.string.ferry else R.string.bus) + " " + number,
        validity(),
        if (from != null && to != null) shortCode(from) to shortCode(to) else kind to stringResource(R.string.rtl_short),
        if (from != null && to != null) from to to else "" to "",
        painterResource(if (boat) R.drawable.ic_boat else R.drawable.ic_bus),
        price ?: (stringResource(R.string.booking) + " " + id),
        hasCode = true,
        onOpen = onOpen,
    )
}

/** One purchase: the codes to show on board, and what RTL printed with them. */
@Composable
fun BoughtScreen(id: String, model: RtlModel, onGone: () -> Unit = model::back) {
    val tickets by model.wallet.tickets.collectAsState()
    val fetching by model.wallet.fetching.collectAsState()
    val ticket = tickets.find { it.id == id }
        ?: return Notice(stringResource(R.string.no_bought), action = stringResource(R.string.back), onAction = onGone)
    val document = remember(ticket, id in fetching) { model.wallet.document(id) }
    val expired = ticket.expired(System.currentTimeMillis())
    var original by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(id) { if (document == null) model.wallet.fetch(id) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Theme.gutter, vertical = 12.dp).navigationBarsPadding(),
        Arrangement.spacedBy(20.dp),
        Alignment.CenterHorizontally,
    ) {
        val pages = rememberPagerState { ticket.passes.size.coerceAtLeast(1) }
        val pass = ticket.passes.getOrNull(pages.currentPage)
        TicketPass(ticket, expired, strong = true)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Theme.cardRadius)).background(Theme.surface).padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                ticket.passes.isNotEmpty() -> {
                    if (!expired) FullBrightness()
                    HorizontalPager(pages, Modifier.fillMaxWidth()) { Code(ticket.passes[it], expired) }
                    if (ticket.passes.size > 1) {
                        Muted(stringResource(R.string.code_of, pages.currentPage + 1, ticket.passes.size), Modifier.padding(bottom = 8.dp))
                    }
                }
                // Not laid out as expected, so RTL's own page is the ticket.
                document != null -> Original(document, Modifier.padding(horizontal = 12.dp))
                id in fetching -> Column(
                    Modifier.padding(vertical = 40.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                    Muted(stringResource(R.string.getting_ticket))
                }
                else -> Notice(
                    stringResource(R.string.ticket_waiting),
                    stringResource(R.string.ticket_waiting_detail, ticket.id),
                    stringResource(R.string.try_again),
                ) { model.wallet.fetch(id) }
            }
        }

        FormSection {
            val facts = listOfNotNull(
                ticket.detail?.takeIf { ticket.from != null }?.let { stringResource(R.string.passengers) to it },
                (pass?.type)?.let { stringResource(R.string.ticket_type) to it },
                (pass?.trips)?.let { stringResource(R.string.trips) to it },
                (pass?.from)?.let { stringResource(R.string.valid_from) to moment(it) },
                (pass?.until)?.let { stringResource(R.string.valid_to) to moment(it) },
                (pass?.price ?: ticket.price)?.let { stringResource(R.string.paid_price) to it },
                stringResource(R.string.booking) to ticket.id,
            )
            facts.forEachIndexed { index, (label, value) ->
                if (index > 0) RowDivider()
                Fact(label) { Text(value, style = Theme.sans(15, FontWeight.SemiBold).tabular(), color = Theme.ink, textAlign = TextAlign.End) }
            }
            if (!pass?.routes.isNullOrEmpty()) {
                RowDivider()
                Fact(stringResource(R.string.valid_on)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (route in pass.routes) {
                            Text(
                                route,
                                Modifier.background(Theme.wash, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                                style = Theme.sans(13, FontWeight.Bold), color = Theme.accent,
                            )
                        }
                    }
                }
            }
        }
        if (!pass?.terms.isNullOrEmpty()) {
            FormSection(stringResource(R.string.terms)) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(6.dp)) { for (term in pass.terms) Muted(term) }
            }
        }
        if (document != null && ticket.passes.isNotEmpty()) {
            FilledTonalButton({ original = !original }) {
                Text(stringResource(if (original) R.string.hide_original else R.string.original))
            }
            if (original) Original(document, Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, Theme.line, RoundedCornerShape(12.dp)))
        }
        TextButton({ removing = true }) { Text(stringResource(R.string.remove_ticket), color = Theme.error) }
    }

    if (removing) {
        HomeDialog(
            stringResource(R.string.remove_ticket),
            stringResource(R.string.remove_ticket_detail),
            listOf(DialogAction(stringResource(R.string.remove)) {
                removing = false
                model.removeTicket(id)
                onGone()
            }),
            stringResource(R.string.cancel),
            onCancel = { removing = false },
        )
    }
}

@Composable
private fun Fact(label: String, value: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Text(label, style = Theme.sans(15, FontWeight.Normal), color = Theme.inkDim)
        Box(Modifier.weight(1f), Alignment.CenterEnd) { value() }
    }

@Composable
private fun Code(pass: Pass, expired: Boolean) {
    val picture = remember(pass.code) {
        val png = Base64.getDecoder().decode(pass.code)
        BitmapFactory.decodeByteArray(png, 0, png.size)?.asImageBitmap()
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterHorizontally,
    ) {
        if (picture != null) {
            // White all around, as scanners need it, and sharp however large it is drawn.
            Image(
                picture,
                stringResource(R.string.qr_code),
                Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f).background(Color.White).padding(12.dp).alpha(if (expired) 0.25f else 1f),
                filterQuality = FilterQuality.None,
            )
        }
        pass.number?.let { Text(it, style = Theme.heading(20).tabular(), color = Theme.ink) }
        if (!expired) Muted(stringResource(R.string.show_code), textAlign = TextAlign.Center)
    }
}

/** Codes scan best on a bright screen, that stays on. */
@Composable
private fun FullBrightness() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val before = window.attributes.screenBrightness
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window.attributes = window.attributes.apply { screenBrightness = before }
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

/** RTL's document as it is, drawn by Android. */
@Composable
private fun Original(document: File, modifier: Modifier) {
    val pages by produceState(emptyList<Bitmap>(), document) {
        value = withContext(Dispatchers.IO) { runCatching { draw(document) }.getOrDefault(emptyList()) }
    }
    Column(modifier) {
        for (page in pages) {
            Image(page.asImageBitmap(), stringResource(R.string.original_label), Modifier.fillMaxWidth().aspectRatio(page.width.toFloat() / page.height))
        }
    }
}

private const val PAGE_WIDTH = 1200
private const val MOST_PAGES = 10

private fun draw(document: File): List<Bitmap> =
    ParcelFileDescriptor.open(document, ParcelFileDescriptor.MODE_READ_ONLY).use { file ->
        PdfRenderer(file).use { pdf ->
            (0 until minOf(pdf.pageCount, MOST_PAGES)).map { index ->
                pdf.openPage(index).use { page ->
                    Bitmap.createBitmap(PAGE_WIDTH, PAGE_WIDTH * page.height / page.width, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(android.graphics.Color.WHITE)
                        page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
    }
