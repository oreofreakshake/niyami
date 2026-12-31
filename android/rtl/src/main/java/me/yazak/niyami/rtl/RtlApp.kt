package me.yazak.niyami.rtl

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import me.yazak.niyami.rtl.R
import me.yazak.niyami.rtl.domain.FerrySchedules
import me.yazak.niyami.rtl.domain.FerryTracking
import me.yazak.niyami.rtl.domain.Line
import me.yazak.niyami.rtl.domain.LineDetail
import me.yazak.niyami.rtl.domain.LinePath
import me.yazak.niyami.rtl.domain.LiveFerry
import me.yazak.niyami.rtl.domain.LiveLine
import me.yazak.niyami.rtl.domain.LngLat
import me.yazak.niyami.rtl.domain.MALE_CITY
import me.yazak.niyami.rtl.domain.Network
import me.yazak.niyami.rtl.domain.Now
import me.yazak.niyami.rtl.domain.Sailing
import me.yazak.niyami.rtl.domain.Service
import me.yazak.niyami.rtl.domain.Stop
import me.yazak.niyami.rtl.domain.StopBoard
import me.yazak.niyami.rtl.domain.isServed
import me.yazak.niyami.rtl.domain.island
import me.yazak.niyami.rtl.domain.metres
import me.yazak.niyami.rtl.domain.networksOf
import me.yazak.niyami.rtl.domain.shortCode
import me.yazak.niyami.rtl.domain.stopName
import me.yazak.niyami.rtl.domain.stopsOf
import me.yazak.niyami.rtl.domain.title
import me.yazak.niyami.support.BOTTOM_BAR
import me.yazak.niyami.support.HomeStyle
import me.yazak.niyami.support.LocalMorph
import me.yazak.niyami.support.NiyamiScreen
import me.yazak.niyami.support.Theme
import me.yazak.niyami.taxi.ui.FollowTrip
import me.yazak.niyami.taxi.ui.TaxiModel
import me.yazak.niyami.taxi.ui.TaxiPage
import me.yazak.niyami.taxi.ui.TaxiPages
import me.yazak.niyami.taxi.ui.TaxiPanel
import me.yazak.niyami.taxi.ui.TaxiPaymentScreen
import me.yazak.niyami.taxi.ui.TaxiSearchSheet

private const val MINUTE = 60_000L

/** Buses report about every 10 seconds, at different moments. */
private const val LIVE_INTERVAL = 2_000L

/** How long to keep showing the last positions when refreshing fails. */
private const val KEEP_LIVE = 12_000L

/** RTL's buses and ferries, as one of Niyami's services. */
@Composable
fun RtlApp(onClose: () -> Unit, onFlights: () -> Unit = onClose, model: RtlModel = viewModel(), taxi: TaxiModel = viewModel()) {
    val rtl = model.rtl
    val screen = model.screen
    val now by produceState(Now.get()) {
        while (true) {
            delay(5_000)
            value = Now.get()
        }
    }
    val me = rememberMe(model.locations)
    val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } >= 640.dp
    val onMap = wide || model.tab == Tab.MAP
    // The map starts where the visitor is.
    LaunchedEffect(Unit) { if (screen is Screen.Home && me.place == null) me.locate(quietly = true) }
    LaunchedEffect(me.place) { me.place?.let { if (it.accuracy != null) model.keepPlace(it.point) } }
    // Kept while a new position is being found, so the map stays where it is.
    var found by remember { mutableStateOf<LngLat?>(null) }
    LaunchedEffect(me.place) { me.place?.let { found = it.point } }

    // --- Data ------------------------------------------------------------------------

    val lines = rememberLoaded("lines", every = 2 * MINUTE) { rtl.lines() }
    val stops = remember(lines.data) { stopsOf(lines.data.orEmpty()) }

    val sheet = rememberSheet()
    val taxis = model.mode == Mode.TAXIS
    // The driver sees where the visitor waits.
    LaunchedEffect(me.place) { taxi.here = me.place?.point?.toTaxi() }
    // Trips are followed whatever else is open.
    FollowTrip(taxi)
    // A place is chosen in a sheet over the page.
    val taxiPage = taxis && taxi.page != null && taxi.page != TaxiPage.SEARCH
    val taxiCovers = taxiPage || taxi.payment != null
    LaunchedEffect(taxiCovers) { model.taxiOpen = taxiCovers }
    val mapCovered = !wide && (!onMap || taxiPage || (!taxis && screen is Screen.Home && sheet.rested == Rise.FULL && sheet.rise == Rise.FULL))
    // A route that was found shows on the map, below what is opened there.
    val shownLine = model.shownLine.takeIf { screen == Screen.Home() }
    val lineId = (screen as? Screen.Route)?.id ?: (screen as? Screen.Ticket)?.lineId ?: shownLine
    val line = rememberLoaded(lineId, every = 2 * MINUTE) { rtl.line(lineId.orEmpty()) }
    val isBus = lineId?.startsWith(Service.BUS.id) == true
    val live = rememberLoaded(lineId.takeIf { isBus && (shownLine == null || !mapCovered) }, LIVE_INTERVAL, KEEP_LIVE) { rtl.live(lineId.orEmpty()) }

    val stopId = (screen as? Screen.StopBoard)?.id
    val board = rememberLoaded(stopId, every = 2 * MINUTE) { rtl.stop(stopId.orEmpty()) }

    val wantsFerries = model.mode == Mode.FERRIES || listOfNotNull(lineId, stopId).any { it.startsWith(Service.ATOLL_FERRY.id) }
    // Only the areas that could not be read are asked for again.
    val schedules = rememberLoaded("schedules".takeIf { wantsFerries }, every = 15_000) { rtl.ferrySchedules() }
    val sailingId = (screen as? Screen.Sailing)?.id
    val liveFerries = rememberLoaded("ferries".takeIf { wantsFerries || sailingId != null }, 30_000, MINUTE) { rtl.liveFerries() }
    val ferry = liveFerries.data?.find { it.id == sailingId }
    val tracking = rememberLoaded(ferry?.id, 10_000, 30_000) { rtl.track(checkNotNull(ferry)) }

    // --- Map -------------------------------------------------------------------------

    val area = model.openAreas[model.mode]
    val inMode = remember(stops, model.mode) { stops.filter { (it.service == Service.BUS) == (model.mode != Mode.FERRIES) } }
    val detail = line.data
    var inView by remember { mutableStateOf<Bounds?>(null) }
    // With a route open, other buses would only be in the way.
    val showAll = onMap && model.mode == Mode.BUSES && lineId == null && sailingId == null
    val allBuses = rememberAllBuses(rtl, lines.data, { inView }, showAll, mapCovered)
    val showFerries = onMap && model.mode == Mode.FERRIES && lineId == null && sailingId == null
    val allFerries = rememberAllFerries(rtl, liveFerries.data.orEmpty(), lines.data.orEmpty(), { inView }, showFerries, mapCovered)
    val here = (found ?: model.lastPlace)?.takeIf { isServed(it, inMode) }
    LaunchedEffect(here, inMode, model.mode) { here?.let { model.openAreaAround(it, inMode) } }
    val boarding = model.found?.takeIf { shownLine != null }?.let { found -> found.lines.find { it.id == shownLine }?.let(found::boarding) }
    LaunchedEffect(live.data) { live.data?.let { if (shownLine != null) model.heard[shownLine] = it } }

    // Where trips start: the visitor's place, or Malé if RTL doesn't run there.
    val start = here ?: MALE_CITY
    val networks by produceState(emptyList<Network>(), lines.data, model.mode, start) {
        val mine = lines.data.orEmpty().filter { it.isIn(model.mode) }
        value = withContext(Dispatchers.Default) { networksOf(mine).sortedBy { network -> network.places.minOf { it.distance(start) } } }
    }
    val known = networks.takeIf { it.firstOrNull()?.lines?.firstOrNull()?.isIn(model.mode) == true }.orEmpty()
    LaunchedEffect(known, start) {
        if (known.isEmpty()) return@LaunchedEffect
        // Gives the first position a moment, before settling for Malé.
        if (here == null && model.from == null && me.locating) delay(4_000)
        model.suggest(known, start)
    }
    val search = { model.search(known, start, now) { sheet.to(Rise.PEEK) } }
    LaunchedEffect(model.wantsSearch) { if (model.wantsSearch) search() }
    LaunchedEffect(sheet, wide, taxis) { snapshotFlow { !wide && !taxis && sheet.rise == Rise.PEEK }.collect { model.mapOpen = it } }

    val findPlaces = remember(stops) { taxiPlaces(stops) }

    val scene = when {
        taxis -> taxiScene(taxi, found ?: model.lastPlace)
        ferry != null -> remember(ferry, tracking.data) {
            val color = ferry.color(lines.data.orEmpty())
            ferryScene(ferry, lines.data.orEmpty()).copy(vehicles = tracking.data?.boats.orEmpty().map { MapVehicle(it, color) })
        }
        lineId != null -> remember(detail, live.data, boarding) {
            if (detail == null) {
                MapScene()
            } else {
                MapScene(
                    // A circular route can call at a stop twice, which needs only one dot.
                    stops = detail.line.stops.distinctBy { it.id }
                        .map { MapStop(it.id, stopName(detail.line.service, it.name).name, it.point) },
                    path = detail.path,
                    color = detail.line.color,
                    vehicles = live.data?.vehicles.orEmpty().map { bus ->
                        MapVehicle(bus, detail.line.color, detail.path.takeUnless { it.isApproximate }?.segments?.singleOrNull())
                    },
                    focus = boarding?.let { Focus("found $lineId ${it.id}", listOf(it.point)) } ?: Focus("line $lineId", detail.line.stops.map { it.point }),
                )
            }
        }
        else -> {
            val vehicles = if (showFerries) allFerries else allBuses
            val still = remember(inMode, area, board.data, stopId, lines.data, here, found != null) {
            val open = board.data?.stop
            MapScene(
                stops = inMode.map { MapStop(it.id, stopName(it.service, it.name).name, it.point) },
                selected = open?.point,
                focus = when {
                    open != null -> Focus("stop ${open.id}", listOf(open.point))
                    stopId != null -> null
                    here != null -> Focus("me ${model.mode} ${found != null}", listOf(here), around = true)
                    else -> areaFocus(area ?: RtlModel.CAPITAL.takeIf { model.mode != Mode.FERRIES }, inMode, lines.data.orEmpty(), model.mode)
                },
            )
        }
            remember(still, vehicles, showFerries) { still.copy(vehicles = vehicles, boats = showFerries) }
        }
    }
    var followed by remember { mutableStateOf<String?>(null) }
    // Opening something else and going to the visitor's location both move the map elsewhere.
    LaunchedEffect(scene.focus?.key, me.request) { followed = null }

    // --- Page ------------------------------------------------------------------------

    BackHandler {
        when {
            model.canGoBack -> model.back()
            !wide && !taxis && sheet.rise == Rise.PEEK -> sheet.to(Rise.FULL)
            else -> onClose()
        }
    }

    val choose = { tab: ServiceTab ->
        when (tab) {
            ServiceTab.FLIGHTS -> onFlights()
            ServiceTab.RTL -> model.choose(model.lastMode)
            ServiceTab.TAXI -> model.choose(Mode.TAXIS)
        }
    }
    val saved = rememberSaveableStateHolder()
    // A ferry ticket has steps of its own to go back through.
    val backPress = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val page: @Composable () -> Unit = {
        // Each screen keeps its scroll position, so that going back returns to the same place.
        val key = if (screen is Screen.Route) "Route ${screen.id}" else screen.toString()
        saved.SaveableStateProvider(key) {
            // Only the search has twins on the page for flights.
            CompositionLocalProvider(LocalMorph provides LocalMorph.current.takeIf { screen is Screen.Home }) { when (screen) {
                is Screen.Home -> Column(Modifier.fillMaxSize().background(HomeStyle.page).statusBarsPadding()) {
                    when (screen.tab) {
                        Tab.TICKETS -> TicketsScreen(model, model::back)
                        else -> {
                            ServiceBar(ServiceTab.RTL, onSelect = choose)
                            BrowseScreen(model, lines, stops, known, here, liveFerries.data.orEmpty(), now, sheet = null, search)
                        }
                    }
                }
                is Screen.Route -> Page(
                    stringResource(R.string.route),
                    model::back,
                    star = { StarButton(screen.id in model.savedLines) { model.toggleSaved(screen.id) } },
                ) {
                    Show(line, stringResource(R.string.loading_route)) { RouteScreen(it, screen.timetable, live, schedules, now, model) }
                }
                is Screen.Ticket -> Page(stringResource(R.string.book_ticket), { if (!model.ordering) backPress?.onBackPressed() }) {
                    Show(line, stringResource(R.string.loading_route)) { TicketScreen(it.line, schedules.data?.byLine?.get(it.line.id), now, model) }
                }
                is Screen.Bought -> Page(stringResource(R.string.ticket), model::back) { BoughtScreen(screen.id, model) }
                is Screen.StopBoard -> Page(stringResource(R.string.stop), model::back) {
                    Show(board, stringResource(R.string.loading_stop)) { StopScreen(it, schedules, now, model::open) }
                }
                is Screen.Sailing -> Page(stringResource(R.string.sailing), model::back) {
                    Show(liveFerries, stringResource(R.string.loading_sailing)) {
                        if (ferry == null) {
                            Notice(stringResource(R.string.sailing_ended), stringResource(R.string.sailing_ended_detail))
                        } else {
                            SailingScreen(ferry, ferry.color(lines.data.orEmpty()), tracking)
                        }
                    }
                }
            }
            }
        }
    }

    val taxiPages: @Composable () -> Unit = { TaxiPages(taxi) }

    val paymentUrl = model.paymentUrl
    // Screen readers should not reach what is behind the payment.
    val behind = if (paymentUrl == null && taxi.payment == null) Modifier else Modifier.clearAndSetSemantics {}
    val arrival = rememberArrival()
    // Until here the flights still show, and from here the map does.
    val arrived by remember(arrival) { derivedStateOf { arrival.value >= TURN } }
    // What can't be seen yet waits for the move to end, as making it would hold that up.
    var settled by remember { mutableStateOf(arrival.value == 1f) }
    var mapReady by remember { mutableStateOf(settled) }
    LaunchedEffect(arrival) {
        snapshotFlow { arrival.value }.first { it == 1f }
        settled = true
        repeat(2) { withFrameNanos {} }
        mapReady = true
    }
    Box(behind.fillMaxSize()) {
        val status = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
        var bar by remember { mutableStateOf(64.dp) }
        val atHome = !wide && onMap && screen is Screen.Home
        val top = if (atHome) status + bar else status
        val map: @Composable (Dp) -> Unit = { covered ->
            if (!mapReady) {
                if (arrived) Box(Modifier.fillMaxSize().background(SEA))
            } else TransitMap(
                scene,
                me,
                covered,
                top,
                followed,
                onFollow = { followed = it },
                onStop = { model.open(Screen.StopBoard(it)) },
                onView = { inView = it },
                Modifier.fillMaxSize(),
                onTap = if (taxis && taxi.onMap) ({ taxi.tap(it.toTaxi()) }) else null,
                visible = arrived,
                hidden = mapCovered,
            )
        }
        val followedVehicle = scene.vehicles.find { it.vehicle.id == followed }
        val overlay: @Composable (Modifier) -> Unit = { modifier ->
            Overlay(me, modifier) {
                // The card of a found route shows it by itself.
                if (followedVehicle != null && shownLine == null) {
                    Following(followedVehicle, scene, model::open) { followed = null }
                }
            }
        }
        val cards: @Composable (Modifier) -> Unit = { modifier ->
            val found = model.found
            Box(modifier) {
                if (screen != Screen.Home()) Unit
                else if (model.noRoute) NoRoute()
                else if (found != null) FoundCards(
                    found, model, schedules.data, now, followed != null,
                    scene.vehicles.takeIf { it.isNotEmpty() }?.let { buses ->
                        { followed = if (followed != null) null else buses.minBy { bus -> boarding?.let { metres(it.point, bus.vehicle.point) } ?: 0.0 }.vehicle.id }
                    },
                )
            }
        }
        if (wide) {
            // Beside the map on wide screens.
            Row(Modifier.fillMaxSize().graphicsLayer { alpha = arrival.value }.background(Theme.paper)) {
                Column(
                    Modifier
                        .width(360.dp)
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start)),
                ) {
                    if (!taxis) page()
                    else if (taxiPage) taxiPages()
                    else Column(Modifier.fillMaxSize().background(HomeStyle.page).statusBarsPadding()) {
                        ServiceBar(ServiceTab.TAXI, onSelect = choose)
                        TaxiPanel(taxi, ::shortCode, Modifier.padding(bottom = BOTTOM_BAR))
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    map(0.dp)
                    overlay(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End)))
                    Column(Modifier.align(Alignment.BottomStart).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(bottom = BOTTOM_BAR)) {
                        cards(Modifier.widthIn(max = 460.dp).padding(bottom = 8.dp))
                        MapCredit(Modifier)
                    }
                }
            }
        } else {
            val density = LocalDensity.current
            var dock by remember { mutableStateOf(0.dp) }
            // Screen readers should not reach the map behind a page.
            Box(if (onMap) Modifier.fillMaxSize() else Modifier.fillMaxSize().clearAndSetSemantics {}) {
                map(dock)
                if (onMap && arrived) overlay(Modifier.padding(top = top).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)))
            }
            when {
                taxiPage -> Surface(Modifier.fillMaxSize(), color = Theme.paper) { taxiPages() }
                taxis && atHome -> {
                    TaxiHome(taxi, arrival::value, top, onCovered = { dock = it }) { MapCredit(Modifier) }
                    ServiceBar(
                        ServiceTab.TAXI,
                        Modifier.graphicsLayer { alpha = (arrival.value / TURN).coerceIn(0f, 1f) }
                            .padding(top = status).onSizeChanged { bar = with(density) { it.height.toDp() } },
                        onSelect = choose,
                    )
                }
                atHome -> HomeSheet(sheet, arrival::value, status, bar, { bar = it }, choose, model.found != null || model.noRoute, cards, onCovered = { dock = it }) { measured ->
                    saved.SaveableStateProvider("sheet") {
                        BrowseScreen(model, lines, stops, known, here, liveFerries.data.orEmpty(), now, sheet, search, settled, measured)
                    }
                }
                onMap -> Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .onSizeChanged { dock = with(density) { it.height.toDp() } }
                        .widthIn(max = 520.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MapCredit(Modifier.padding(horizontal = 12.dp))
                    Card(model, line, live, board, liveFerries, ferry, tracking, schedules, lines.data.orEmpty(), now)
                }
                // A surface, so that taps don't reach the map.
                else -> Surface(Modifier.fillMaxSize(), color = Theme.paper) { page() }
            }

        }
    }
    if (paymentUrl != null) PaymentScreen(paymentUrl, line.data?.line, model)
    if (taxis) TaxiSearchSheet(taxi, found?.toTaxi(), findPlaces)
    TaxiPaymentScreen(taxi)
}

/** Where the flights stop showing and the map starts, on the way from one to the other. */
private const val TURN = 0.35f

/**
 * The page, which covers the map below the services until it is pulled down. Then only where the
 * trip goes still shows, with the found routes on [cards] above it.
 */
@Composable
private fun HomeSheet(
    sheet: SheetState,
    arrival: () -> Float,
    status: Dp,
    bar: Dp,
    onBar: (Dp) -> Unit,
    onChoose: (ServiceTab) -> Unit,
    hasCards: Boolean,
    cards: @Composable (Modifier) -> Unit,
    onCovered: (Dp) -> Unit,
    content: @Composable (onMeasured: (Int?, Int?) -> Unit) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val height = constraints.maxHeight.toFloat()
    val foot = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
    // Close to what they turn out to be, so that nothing jumps once they are measured.
    var head by remember { mutableIntStateOf(with(density) { 75.dp.roundToPx() }) }
    var places by remember { mutableIntStateOf(with(density) { 130.dp.roundToPx() }) }
    val full = with(density) { (status + bar).toPx() }
    val peek = (height - head - places - with(density) { foot.toPx() }).coerceAtLeast(full)
    // Before anything is placed, as the parts that travel need to know where to.
    remember(sheet, peek, full) { sheet.also { it.measure(peek, full) } }
    val shown = with(density) { (height - peek).toDp() }
    val covered = shown + if (hasCards) FOUND_CARD + FOUND_GAP else 0.dp
    LaunchedEffect(covered) { onCovered(covered) }

    val open by remember { derivedStateOf { sheet.opened > 0f } }
    if (open) {
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = shown + 8.dp).graphicsLayer { alpha = (sheet.opened * 2 - 1).coerceIn(0f, 1f) }) {
            MapCredit(Modifier.padding(horizontal = 12.dp))
            if (hasCards) cards(Modifier.padding(top = 8.dp, bottom = FOUND_GAP - 8.dp))
        }
    }
    // The services stay where they are, and the page behind them goes.
    Box(Modifier.fillMaxWidth().graphicsLayer { alpha = (arrival() / TURN).coerceIn(0f, 1f) }) {
        Box(Modifier.matchParentSize().drawBehind { drawRect(HomeStyle.page, alpha = (1 - sheet.opened * 4).coerceIn(0f, 1f)) })
        ServiceBar(
            ServiceTab.RTL,
            Modifier.padding(top = status).onSizeChanged { onBar(with(density) { it.height.toDp() }) },
            onSelect = onChoose,
        )
    }
    val top = { sheet.top ?: full }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = top()
                alpha = (arrival() / TURN).coerceIn(0f, 1f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .drawBehind {
                // Square while it joins the services above it.
                val round = CornerRadius(SHEET_CORNER.toPx() * (sheet.opened * 8).coerceIn(0f, 1f))
                drawRoundRect(HomeStyle.page, size = Size(size.width, size.height + SHEET_CORNER.toPx()), cornerRadius = round)
            },
    )
    Box(
        Modifier
            .offset { IntOffset(0, top().roundToInt()) }
            .fillMaxWidth()
            .height(with(density) { (height - full).toDp() })
            .graphicsLayer {
                // Gone before the parts that travel pass over it.
                alpha = ((arrival() - .6f) / .4f).coerceIn(0f, 1f)
            },
    ) {
        content { newHead, newPlaces ->
            newHead?.let { head = it }
            newPlaces?.let { places = it }
        }
    }
}

private fun ferryScene(ferry: LiveFerry, lines: List<Line>): MapScene {
    val stops = ferry.stops.mapNotNull { stop -> stop.point?.let { MapStop(null, island(stop.name.orEmpty()).name, it) } }
    val points = stops.map { it.point }
    return MapScene(
        stops = stops,
        path = LinePath(listOf(points), isApproximate = true).takeIf { points.size > 1 },
        color = ferry.color(lines),
        boats = true,
        focus = Focus("sailing ${ferry.id}", points),
    )
}

/** The open area, as buses run on islands far apart, or everything. */
private fun areaFocus(area: String?, stops: List<Stop>, lines: List<Line>, mode: Mode): Focus {
    val ids = lines.filter { it.area == area }.map { it.id }.toSet()
    val inArea = stops.filter { stop -> stop.lineIds.any { it in ids } }
    return Focus("area $mode $area", inArea.ifEmpty { stops }.map { it.point })
}

/** One of Niyami's titled screens, whose content fills what is left. */
@Composable
private fun Page(title: String, onBack: () -> Unit, star: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) =
    NiyamiScreen(title, onBack, actions = star) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), content = content)
    }

@Composable
private fun StarButton(saved: Boolean, onSave: () -> Unit) = IconButton(onSave) {
    if (saved) {
        Icon(Icons.Filled.Star, stringResource(R.string.remove_favourite), tint = Theme.accent)
    } else {
        Icon(Icons.Outlined.StarOutline, stringResource(R.string.add_favourite))
    }
}

/** Says which vehicle the map goes along with. */
@Composable
private fun Following(vehicle: MapVehicle, scene: MapScene, onOpen: (Screen) -> Unit, onStop: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = Theme.surface, border = BorderStroke(1.dp, Theme.line)) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    scene.taxi -> stringResource(R.string.following_taxi)
                    scene.boats -> stringResource(R.string.following_boat, vehicle.vehicle.id)
                    else -> stringResource(R.string.following_bus, vehicle.vehicle.id)
                },
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = Theme.caption,
            )
            vehicle.line?.let { line ->
                LineSign(
                    line.number,
                    line.color,
                    Modifier.padding(start = 10.dp).clickable(onClickLabel = stringResource(R.string.open_route)) { onOpen(Screen.Route(line.id)) },
                )
            }
            IconButton(onStop) { Icon(Icons.Outlined.Close, stringResource(R.string.stop_following)) }
        }
    }
}

/** What is open on the map, in short, with the way to the rest. */
@Composable
private fun Card(
    model: RtlModel,
    line: Loaded<LineDetail>,
    live: Loaded<LiveLine>,
    board: Loaded<StopBoard>,
    ferries: Loaded<List<LiveFerry>>,
    ferry: LiveFerry?,
    tracking: Loaded<FerryTracking>,
    schedules: Loaded<FerrySchedules>,
    lines: List<Line>,
    now: Now,
) {
    val close = model::closeCard
    when (val screen = model.screen) {
        is Screen.Home, is Screen.Ticket, is Screen.Bought -> Unit
        is Screen.Route -> {
            val open = line.data?.line
            if (open == null) return MapCard(stringResource(R.string.route), close) { Show(line, stringResource(R.string.loading_route)) {} }
            val saved = open.id in model.savedLines
            MapCard(open.title(), close, { model.open(screen.copy(full = true)) }, open.number, open.color, star = { StarButton(saved) { model.toggleSaved(open.id) } }) {
                if (open.service == Service.BUS) {
                    val count = live.data?.vehicles?.size ?: 0
                    Status(
                        when {
                            count > 0 -> pluralStringResource(R.plurals.buses_follow, count, count)
                            live.error != null -> stringResource(R.string.buses_unavailable)
                            live.data == null -> stringResource(R.string.looking_for_buses)
                            else -> stringResource(R.string.no_live_buses)
                        },
                        live = count > 0,
                    )
                }
                val isAtoll = open.service == Service.ATOLL_FERRY
                Actions {
                    OutlinedButton({ model.open(screen.copy(full = true)) }, Modifier.weight(1f)) {
                        Text(if (isAtoll) stringResource(R.string.timetable) else stringResource(R.string.stops_and_times))
                    }
                    Button({ model.open(Screen.Ticket(open.id)) }, Modifier.weight(1f)) {
                        Text(stringResource(R.string.book_ticket))
                    }
                }
            }
        }
        is Screen.StopBoard -> {
            val open = board.data ?: return MapCard(stringResource(R.string.stop), close) { Show(board, stringResource(R.string.loading_stop)) {} }
            MapCard(stopName(open.stop.service, open.stop.name).name, close, { model.open(screen.copy(full = true)) }) {
                NextDepartures(open, schedules, now, model::open)
                Actions { Button({ model.open(screen.copy(full = true)) }, Modifier.weight(1f)) { Text(stringResource(R.string.all_departures)) } }
            }
        }
        is Screen.Sailing -> {
            if (ferry == null) {
                return MapCard(stringResource(R.string.sailing), close) {
                    Show(ferries, stringResource(R.string.loading_sailing)) { Notice(stringResource(R.string.sailing_ended), stringResource(R.string.sailing_ended_detail)) }
                }
            }
            MapCard(ferry.title(), close, { model.open(screen.copy(full = true)) }, ferry.route ?: stringResource(R.string.ferry), ferry.color(lines)) {
                val isLive = !tracking.data?.boats.isNullOrEmpty()
                Status(
                    when {
                        isLive -> stringResource(R.string.live_on_map)
                        tracking.data == null && tracking.error == null -> stringResource(R.string.looking_for_boat)
                        else -> stringResource(R.string.boat_unavailable)
                    },
                    live = isLive,
                )
                Actions { Button({ model.open(screen.copy(full = true)) }, Modifier.weight(1f)) { Text(stringResource(R.string.stops_and_times)) } }
            }
        }
    }
}

@Composable
private fun Actions(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), Arrangement.spacedBy(8.dp), content = content)

/** The location button, and what to do when there is no location. */
@Composable
private fun Overlay(me: Me, modifier: Modifier, otherwise: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(12.dp)) {
        Box(Modifier.weight(1f).padding(end = 12.dp)) {
            val problem = me.problem
            if (problem != null) {
                Surface(
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    shape = RoundedCornerShape(16.dp),
                    color = Theme.surface,
                    border = BorderStroke(1.dp, Theme.line),
                ) {
                    Row(Modifier.padding(start = 16.dp)) {
                        Text(
                            stringResource(R.string.tap_where, problem),
                            Modifier.weight(1f).padding(vertical = 12.dp),
                            style = Theme.caption,
                        )
                        IconButton(me::stopAsking) { Icon(Icons.Outlined.Close, stringResource(R.string.cancel)) }
                    }
                }
            } else {
                otherwise()
            }
        }
        SmallFloatingActionButton(
            onClick = { if (!me.searching) me.locate() },
            shape = CircleShape,
            containerColor = Theme.surface,
            contentColor = Theme.ink,
            elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
            modifier = Modifier.border(1.dp, Theme.line, CircleShape),
        ) {
            if (me.searching) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Outlined.MyLocation, stringResource(R.string.show_location))
            }
        }
    }
}

/** The credit that the map's makers ask for. */
@Composable
private fun MapCredit(modifier: Modifier) {
    val quiet = TextLinkStyles(SpanStyle(color = Theme.inkDim))
    Surface(
        modifier,
        shape = RoundedCornerShape(8.dp),
        color = Theme.surface.copy(alpha = 0.8f),
    ) {
        Text(
            buildAnnotatedString {
                withLink(LinkAnnotation.Url("https://www.openstreetmap.org/copyright", quiet)) { append("© OpenStreetMap") }
                append("  ")
                withLink(LinkAnnotation.Url("https://carto.com/attributions", quiet)) { append("© CARTO") }
                append("  ")
                withLink(LinkAnnotation.Url("https://openfreemap.org", quiet)) { append("OpenFreeMap") }
                append("  ")
                withLink(LinkAnnotation.Url("https://www.openmaptiles.org/", quiet)) { append("© OpenMapTiles") }
            },
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = Theme.sans(11, FontWeight.Medium),
            color = Theme.inkDim,
        )
    }
}
