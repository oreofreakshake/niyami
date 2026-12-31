package me.yazak.niyami

import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.yazak.niyami.pay.BankCheckPage
import me.yazak.niyami.pay.BankQuestions
import me.yazak.niyami.rtl.RtlModel
import me.yazak.niyami.rtl.ServiceBar
import me.yazak.niyami.rtl.ServiceTab
import me.yazak.niyami.support.BOTTOM_BAR
import me.yazak.niyami.support.HomeNotice
import me.yazak.niyami.support.HomeStyle
import me.yazak.niyami.support.MORPH_MILLIS
import me.yazak.niyami.support.MorphPage
import me.yazak.niyami.support.NiyamiTypography
import me.yazak.niyami.support.Theme

val Ink = Color(0xff16161f)
val LineColor = Color(0xffe3e6ec)
val Dim = Color(0xff868c98)
val Accent = Color(0xff4b57d6)
val Wash = Color(0xffeceefb)
val Paper = Color.White
val Round = RoundedCornerShape(22.dp)
val Gray = Color(0xffeef0f5)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.light(0, 0))
        // The app draws its own over all of it.
        window.setBackgroundDrawable(null)

        setContent {
            val scope = rememberCoroutineScope()
            val b = remember { Booking(Engine(WebView(this)), scope) }
            SideEffect {
                val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
                if (b.screen in listOf(Screen.Search, Screen.Results))
                    window.clearFlags(flag)
                else window.addFlags(flag)
                b.engine.web.importantForAccessibility = if (b.browser) 1 else 4
                b.engine.web.isFocusable = b.browser
                b.engine.web.isFocusableInTouchMode = b.browser
            }
            DisposableEffect(b) { onDispose { b.engine.close() } }
            MaterialTheme(
                colorScheme = lightColorScheme(primary = Accent, onSurface = Ink, surface = Paper),
                typography = NiyamiTypography,
            ) { Home(b) { ViewModelProvider(this)[RtlModel::class.java] } }
        }
    }
}

@Composable
fun Title(text: String, size: Int = 30) =
    Text(text, fontSize = size.sp, lineHeight = (size + 5).sp, fontWeight = FontWeight.Bold)

@Composable
fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Paper, Round).padding(17.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun Action(text: String, enabled: Boolean = true, click: () -> Unit) {
    Button(
        click,
        Modifier.fillMaxWidth().height(56.dp),
        enabled,
        shape = CircleShape,
    ) {
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Line(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically, content)
}

/** How long the airline's page is kept while another service is open. */
internal var keepsPageFor = 45_000L

/**
 * The airline's page takes more memory than all the rest, so it is only kept while it can be needed.
 * It is never touched while a search, booking or payment is going on.
 */
@Composable
private fun SaveBrowser(b: Booking, shown: Boolean) {
    // A visit that has begun still helps the search that was just started.
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val choosing = b.screen == Screen.Results && b.busy.isEmpty()
    LaunchedEffect(b, b.idle, choosing, b.engine.web, shown, lifecycle) {
        if (choosing && shown)
            lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }.distinctUntilChanged().collectLatest { onScreen ->
                // After the results have been drawn.
                delay(700)
                if (onScreen) b.engine.readyNext()
            }
        if (!b.idle) return@LaunchedEffect
        if (!shown) {
            // Whoever looks at the buses for a moment finds the flights ready.
            b.engine.rest()
            delay(keepsPageFor)
            return@LaunchedEffect b.engine.release()
        }
        lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }.distinctUntilChanged().collectLatest { onScreen ->
            if (onScreen) {
                scope.launch { b.engine.greet() }
                // Nobody chooses a flight for longer than this without a pause.
                repeat(4) { round ->
                    b.engine.warm()
                    if (round == 0) b.refreshAirports()
                    val left = b.engine.checkAhead()
                    b.engine.rest()
                    delay(left.coerceAtLeast(30_000))
                }
            } else {
                delay(60_000)
                if (b.idle) b.engine.release()
            }
        }
    }
}

@Composable
internal fun App(b: Booking, shown: Boolean = true, openPage: (ServiceTab) -> Unit = {}) {
    // The app opens on the search, so going back from there leaves it.
    BackHandler(b.screen != Screen.Search || (b.busy.isNotEmpty() && !b.connecting)) { b.back() }
    LaunchedEffect(b) { if (b.airports.isEmpty()) b.open() }
    SaveBrowser(b, shown)
    Box(
        Modifier.fillMaxSize()
            .then(if (b.screen == Screen.Search || b.browser) Modifier.background(HomeStyle.page) else Modifier.background(Brush.verticalGradient(listOf(Gray, Color(0xffe7e9ef)))))
            .safeDrawingPadding()
            .imePadding()
    ) {
        // Keep the same browser attached and laid out while the native flow covers it.
        Column(Modifier.fillMaxSize()) {
            if (b.browser) QuickCheck(b::back)
            Box(Modifier.fillMaxSize()) {
                val next = b.engine.next
                for (page in listOfNotNull(b.engine.web, next)) key(page) {
                    AndroidView(
                        { ctx -> android.widget.FrameLayout(ctx).apply { addView(page) } },
                        Modifier.fillMaxSize(),
                        update = {
                            // A hidden page is slowed down, and then the airline's check can't finish.
                            val used = if (page === next) b.engine.checking else b.browser || b.busy.isNotEmpty() || (b.engine.checking && next == null)
                            it.visibility = if (used) android.view.View.VISIBLE else android.view.View.INVISIBLE
                        },
                    )
                }
            }
        }
        if (!b.browser)
            Box(
                Modifier.fillMaxSize()
                    .then(if (b.screen == Screen.Search) Modifier.background(HomeStyle.page) else Modifier.background(Brush.verticalGradient(listOf(Gray, Color(0xffe7e9ef)))))
                    // Keeps taps from reaching the page behind.
                    .pointerInput(Unit) {}
            ) {
                AnimatedVisibility(shown, enter = fadeIn(tween(MORPH_MILLIS / 2)), exit = fadeOut(tween(MORPH_MILLIS / 2))) {
                    MorphPage(b.screen == Screen.Search) {
                Column(Modifier.fillMaxSize()) {
                        if (b.screen == Screen.Search) ServiceBar(ServiceTab.FLIGHTS, onSelect = openPage)
                        else Line {
                            if (b.screen == Screen.Confirmed) Spacer(Modifier.width(48.dp))
                            else IconButton(b::back) { Icon(Icons.Default.ChevronLeft, "Back") }
                            Title(b.screen.title, 17)
                            Spacer(Modifier.width(48.dp))
                        }
                    key(b.screen) {
                        Column(
                            Modifier.weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalArrangement =
                                Arrangement.spacedBy(
                                    when (b.screen) {
                                        Screen.Search -> HomeStyle.gap
                                        else -> 16.dp
                                    }
                                ),
                        ) {
                            when (b.screen) {
                                Screen.Search -> Search(b)
                                Screen.Results -> Results(b)
                                else -> PassengerScreens(b)
                            }
                            Spacer(Modifier.height(if (b.screen == Screen.Search) BOTTOM_BAR else 20.dp))
                        }
                        BookingFooter(b)
                    }
                }
                    }
                }
                // Paying says so on its own page.
                if (b.busy.isNotEmpty() && !b.connecting && b.screen != Screen.Payment)
                    Box(
                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = .15f)).clickable(
                            interactionSource = null,
                            indication = null,
                        ) {},
                        Alignment.Center,
                    ) {
                        Column(
                            Modifier.background(HomeStyle.page, RoundedCornerShape(20.dp)).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(color = HomeStyle.sky)
                            Text(b.busy, style = Theme.sans(14, FontWeight.Medium), color = HomeStyle.ink)
                            if (b.canCancel) TextButton(b::back) { Text("Cancel", color = HomeStyle.dim) }
                        }
                    }
            }
        BankCheckPage(b.card)
        BankQuestions(b.card)
        if (b.error.isNotBlank())
            HomeNotice(if (b.screen == Screen.Payment) "Payment" else "That didn't work", b.error) { b.error = "" }
    }
}

/** Over the airline's Cloudflare check, which is all that shows of its page. */
@Composable
private fun QuickCheck(cancel: () -> Unit) =
    Column(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Line {
            IconButton(cancel) { Icon(Icons.Default.ChevronLeft, "Cancel") }
            Title("Quick check", 17)
            Spacer(Modifier.width(48.dp))
        }
        Icon(
            Icons.Default.Flight,
            null,
            Modifier.padding(top = 24.dp).size(64.dp).background(HomeStyle.wash, CircleShape).padding(18.dp).rotate(90f),
            tint = HomeStyle.sky,
        )
        Title("Confirm you're a person", 22)
        Text(
            "Maldivian asks for this now and then. Tick the box below and your flights load by themselves.",
            color = Dim,
            fontSize = 14.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
