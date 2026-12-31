package me.yazak.niyami.rtl

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import me.yazak.niyami.rtl.R
import me.yazak.niyami.rtl.domain.Line
import me.yazak.niyami.rtl.domain.LiveFerry
import me.yazak.niyami.rtl.domain.LngLat
import me.yazak.niyami.rtl.domain.Matcher
import me.yazak.niyami.rtl.domain.Network
import me.yazak.niyami.rtl.domain.Now
import me.yazak.niyami.rtl.domain.Sailing
import me.yazak.niyami.rtl.domain.Service
import me.yazak.niyami.rtl.domain.Stop
import me.yazak.niyami.rtl.domain.StopBoard
import me.yazak.niyami.rtl.domain.areaName
import me.yazak.niyami.rtl.domain.atollsOf
import me.yazak.niyami.rtl.domain.stopName
import me.yazak.niyami.rtl.domain.title
import me.yazak.niyami.support.BOTTOM_BAR
import me.yazak.niyami.support.HomeStyle
import me.yazak.niyami.support.RowDivider
import me.yazak.niyami.support.Theme

private const val MAX_STOPS = 20
private val PlainItem @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

/**
 * Buses or ferries: the search for a trip, then tickets, favourites and every route by area. In a
 * [sheet] its head pulls the sheet down from the map, and [onMeasured] gets the heights of the head
 * and of the places, which still show then.
 */
@Composable
fun BrowseScreen(
    model: RtlModel,
    lines: Loaded<List<Line>>,
    stops: List<Stop>,
    /** Nearest first, to [here] if that is known. */
    networks: List<Network>,
    here: LngLat?,
    liveFerries: List<LiveFerry>,
    now: Now,
    sheet: SheetState?,
    onSearch: () -> Unit,
    /** False while the page still moves in, when only the search can be seen. */
    settled: Boolean = true,
    onMeasured: (head: Int?, places: Int?) -> Unit = { _, _ -> },
) {
    var elsewhere by rememberSaveable { mutableStateOf(false) }
    // The buses that can be reached from here. In steps of a kilometre, so that they keep their order on a walk.
    val step = here?.let { (it.lat * 100).roundToInt() to (it.lng * 100).roundToInt() }
    val near = remember(networks.firstOrNull()?.lines, step) {
        here?.takeIf { model.mode == Mode.BUSES }?.let { networks.firstOrNull()?.linesFrom(it) }.orEmpty()
    }
    var searching by rememberSaveable { mutableStateOf(model.search.isNotEmpty()) }
    fun search(on: Boolean) {
        searching = on
        model.search = ""
        if (on) sheet?.to(Rise.FULL)
    }
    BackHandler(searching) { search(false) }
    // What is cut off by the foot of the screen fades instead.
    fun Modifier.fades() = if (sheet == null) this else graphicsLayer { alpha = (sheet.raisedBy / 64.dp.toPx()).coerceIn(0f, 1f) }
    Column(if (sheet == null) Modifier.fillMaxSize() else Modifier.fillMaxSize().nestedScroll(sheet.scrolling)) {
        Column((if (sheet == null) Modifier else Modifier.pulls(sheet)).fillMaxWidth().onSizeChanged { onMeasured(it.height, null) }) {
            if (sheet != null) {
                val closed = sheet.rise == Rise.FULL
                Handle(stringResource(if (closed) R.string.show_map else R.string.hide_map)) { sheet.to(if (closed) Rise.PEEK else Rise.FULL) }
            }
            if (searching) SearchBox(model.search, { model.search = it }) { search(false) }
            else ModePicker(model.mode, model::choose)
        }
        val state = rememberLazyListState()
        LaunchedEffect(model.mode, model.search, searching) { state.scrollToItem(0) }
        // Only the whole page scrolls, so a lowered one starts at the search again.
        LaunchedEffect(sheet?.rise) { if (sheet != null && sheet.rise != Rise.FULL) state.animateScrollToItem(0) }
        Show(lines, stringResource(R.string.loading_routes)) { all ->
            LazyColumn(
                Modifier.fillMaxSize(),
                state,
                WindowInsets.navigationBars.add(WindowInsets(bottom = BOTTOM_BAR + 24.dp)).asPaddingValues(),
            ) {
                if (searching) {
                    if (model.search.isNotBlank()) results(
                        model.search,
                        all.filter { it.isIn(model.mode) },
                        stops.filter { it.service.isIn(model.mode) },
                        book = true,
                        model::open,
                    )
                    return@LazyColumn
                }
                item(key = "places") {
                    Box(Modifier.onSizeChanged { onMeasured(null, it.height) }.padding(horizontal = Theme.gutter)) { TripPlaces(model, networks) }
                }
                item(key = "options") { TripOptions(model, now, Modifier.fades().padding(horizontal = Theme.gutter), onSearch) }
                if (settled) {
                    item(key = "tickets") { YourTickets(model, Modifier.fades()) }
                    routes(model, all, near, liveFerries, elsewhere, { elsewhere = !elsewhere }) { search(true) }
                    item { Credit() }
                }
            }
        }
    }
}

/** Buses or ferries, which are both on this page. */
@Composable
private fun ModePicker(mode: Mode, onChoose: (Mode) -> Unit) = Row(
    Modifier.padding(start = Theme.gutter, end = Theme.gutter, bottom = HomeStyle.gap).fillMaxWidth().background(HomeStyle.wash, CircleShape).padding(4.dp).selectableGroup(),
    Arrangement.spacedBy(4.dp),
) {
    for ((item, name, icon) in listOf(Triple(Mode.BUSES, R.string.buses, R.drawable.ic_bus), Triple(Mode.FERRIES, R.string.ferries, R.drawable.ic_boat))) {
        val active = item == mode
        val color = if (active) Color.White else HomeStyle.ink
        Row(
            Modifier.weight(1f).clip(CircleShape).background(if (active) HomeStyle.ink else Color.Transparent)
                .selectable(active, role = Role.Tab) { onChoose(item) }.heightIn(min = 34.dp),
            Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null, Modifier.size(16.dp), tint = color)
            Text(stringResource(name), color = color, style = Theme.sans(14, FontWeight.Medium))
        }
    }
}

@Composable
private fun SearchBox(search: String, onSearch: (String) -> Unit, onClose: () -> Unit) {
    val focus = LocalFocusManager.current
    // Opened by pressing search, so it is ready to type in. Coming back to a search leaves the keyboard closed.
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (search.isEmpty()) field.requestFocus() }
    TextField(
        value = search,
        onValueChange = onSearch,
        modifier = Modifier
            .focusRequester(field)
            .fillMaxWidth()
            .padding(horizontal = Theme.gutter)
            .border(1.dp, Theme.line, CircleShape),
        placeholder = { Text(stringResource(R.string.search), color = Theme.inkFaint) },
        leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Theme.inkFaint) },
        trailingIcon = {
            IconButton({ if (search.isEmpty()) onClose() else onSearch("") }) {
                Icon(Icons.Outlined.Close, stringResource(if (search.isEmpty()) R.string.close_search else R.string.clear_search))
            }
        },
        singleLine = true,
        shape = CircleShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Theme.surface,
            unfocusedContainerColor = Theme.surface,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

internal fun Service.isIn(mode: Mode) = mode != Mode.TAXIS && (this == Service.BUS) == (mode == Mode.BUSES)

internal fun Line.isIn(mode: Mode) = service.isIn(mode)

private fun LazyListScope.routes(
    model: RtlModel,
    all: List<Line>,
    near: List<Line>,
    liveFerries: List<LiveFerry>,
    elsewhere: Boolean,
    onElsewhere: () -> Unit,
    onSearch: () -> Unit,
) {
    val saved = model.savedLines.mapNotNull { id -> all.find { it.id == id && it.isIn(model.mode) } }
    if (saved.isNotEmpty()) {
        item(key = "saved") { SectionTitle(stringResource(R.string.favourites)) }
        lineCard(saved, "saved", model::open, book = true)
    }
    if (model.mode == Mode.FERRIES && liveFerries.isNotEmpty()) {
        item(key = "live") { SectionTitle(stringResource(R.string.at_sea)) }
        itemsIndexed(liveFerries, key = { _, ferry -> "live ${ferry.id}" }) { index, ferry ->
            ListItem(
                headlineContent = { Text(ferry.title()) },
                modifier = Modifier.cardRow(index == 0, index == liveFerries.lastIndex).clickable { model.open(Screen.Sailing(ferry.id)) },
                leadingContent = { LineSign(ferry.route ?: stringResource(R.string.ferry), ferry.color(all)) },
                trailingContent = { LiveDot() },
                colors = PlainItem,
            )
        }
    }
    item(key = "routes") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(
                stringResource(if (near.isNotEmpty()) R.string.near_routes else if (model.mode == Mode.BUSES) R.string.bus_routes else R.string.ferry_routes),
                Modifier.weight(1f),
            )
            IconButton(onSearch, Modifier.padding(top = 12.dp, end = 12.dp)) { Icon(Icons.Outlined.Search, stringResource(R.string.search)) }
        }
    }
    if (near.isNotEmpty()) {
        lineCard(near, "near", model::open, book = true)
        item(key = "elsewhere") {
            Spacer(Modifier.height(10.dp))
            val state = stringResource(if (elsewhere) R.string.open else R.string.closed)
            ListItem(
                headlineContent = { Text(stringResource(R.string.other_routes), style = Theme.sans(16, FontWeight.SemiBold)) },
                modifier = Modifier.cardRow(first = true, last = true).clickable(onClick = onElsewhere).semantics { stateDescription = state },
                trailingContent = { Icon(if (elsewhere) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) },
                colors = PlainItem,
            )
        }
        if (!elsewhere) return
    }
    val shown = near.map { it.id }.toSet()
    for ((area, lines) in all.filter { it.isIn(model.mode) && it.id !in shown }.groupBy { it.area }) {
        val open = model.openAreas[model.mode] == area
        item(key = "area $area") {
            Spacer(Modifier.height(10.dp))
            val state = if (open) stringResource(R.string.open) else stringResource(R.string.closed)
            val atolls = remember(lines) { atollsOf(lines).joinToString() }
            ListItem(
                headlineContent = { Text(areaName(area), style = Theme.sans(16, FontWeight.SemiBold)) },
                modifier = Modifier
                    .cardRow(first = true, last = !open)
                    .clickable { model.openAreas[model.mode] = if (open) null else area }
                    .semantics { stateDescription = state },
                supportingContent = if (atolls.isEmpty()) null else ({ Text(atolls) }),
                trailingContent = { Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) },
                colors = PlainItem,
            )
        }
        if (open) lineCard(lines, "line", model::open, book = true, under = true)
    }
}

/** Routes as the rows of one card, or [under] the row that opened them. */
fun LazyListScope.lineCard(lines: List<Line>, key: String, onOpen: (Screen) -> Unit, book: Boolean = false, under: Boolean = false) =
    itemsIndexed(lines, key = { _, line -> "$key ${line.id}" }) { index, line ->
        Column(Modifier.animateItem().cardRow(first = index == 0 && !under, last = index == lines.lastIndex)) {
            if (index > 0 || under) RowDivider()
            LineRow(line, onOpen, book = book)
        }
    }

@Composable
private fun LineRow(line: Line, onOpen: (Screen) -> Unit, modifier: Modifier = Modifier, book: Boolean = false) = ListItem(
    headlineContent = { Text(line.title(), style = Theme.body) },
    modifier = modifier.clickable { onOpen(Screen.Route(line.id)) },
    leadingContent = { LineSign(line.number, line.color) },
    trailingContent = if (!book) {
        null
    } else {
        {
            val label = stringResource(R.string.book_line, line.number, line.title())
            FilledTonalButton(
                { onOpen(Screen.Ticket(line.id)) },
                Modifier.semantics { contentDescription = label },
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) { Text(stringResource(R.string.book)) }
        }
    },
    colors = PlainItem,
)

/** What matches among the routes and stops of the page. */
private fun LazyListScope.results(search: String, lines: List<Line>, stops: List<Stop>, book: Boolean, onOpen: (Screen) -> Unit) {
    val matcher = Matcher(search)
    val found = lines.filter { matcher.matches(it.number, it.name, it.title(), areaName(it.area)) }
    val foundStops = stops.filter { stop ->
        val place = stopName(stop.service, stop.name)
        matcher.matches(stop.name, place.name, place.atoll)
    }
    if (found.isNotEmpty()) {
        item { SectionTitle(stringResource(R.string.routes)) }
        lineCard(found, "line", onOpen, book)
    }
    if (foundStops.isNotEmpty()) {
        item { SectionTitle(stringResource(R.string.stops)) }
        val some = foundStops.take(MAX_STOPS)
        itemsIndexed(some, key = { _, stop -> "stop ${stop.id}" }) { index, stop ->
            val place = stopName(stop.service, stop.name)
            ListItem(
                headlineContent = { Text(place.name) },
                modifier = Modifier.cardRow(index == 0, index == some.lastIndex).clickable { onOpen(Screen.StopBoard(stop.id)) },
                trailingContent = { Text(place.atoll ?: areaName(stop.area)) },
                colors = PlainItem,
            )
        }
        if (foundStops.size > MAX_STOPS) {
            item { Muted(pluralStringResource(R.plurals.more_stops, foundStops.size - MAX_STOPS, foundStops.size - MAX_STOPS), Modifier.padding(Theme.gutter)) }
        }
    }
    if (found.isEmpty() && foundStops.isEmpty()) {
        item { Notice(stringResource(R.string.nothing_found), stringResource(R.string.nothing_found_detail)) }
    }
}

@Composable
fun Credit(modifier: Modifier = Modifier.padding(horizontal = Theme.gutter, vertical = 20.dp)) {
    val site = "rtl.mv"
    val text = stringResource(R.string.data_from, site)
    val underlined = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
    Text(
        buildAnnotatedString {
            append(text.substringBefore(site))
            withLink(LinkAnnotation.Url("https://rtl.mv/", underlined)) { append(site) }
            append(text.substringAfter(site))
        },
        modifier,
        style = Theme.caption,
        color = Theme.inkDim,
    )
}
