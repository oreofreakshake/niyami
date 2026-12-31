package me.yazak.niyami.taxi.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.ViewGroup.LayoutParams
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import me.yazak.niyami.pay.BankCheckPage
import me.yazak.niyami.pay.BankQuestions
import me.yazak.niyami.pay.CardFields
import me.yazak.niyami.support.BottomAction
import me.yazak.niyami.support.DialogAction
import me.yazak.niyami.support.Form
import me.yazak.niyami.support.FormSection
import me.yazak.niyami.support.HomeDialog
import me.yazak.niyami.support.HomeLink
import me.yazak.niyami.support.NiyamiScreen
import me.yazak.niyami.support.Notice
import me.yazak.niyami.support.RowDivider
import me.yazak.niyami.support.Theme
import me.yazak.niyami.support.ValueRow
import me.yazak.niyami.taxi.logic.isBackAtMaleTaxi
import me.yazak.niyami.taxi.logic.isBankSite
import me.yazak.niyami.taxi.logic.money

private class PayPage(url: String) {
    var host by mutableStateOf(url.toUri().host.orEmpty())
    var progress by mutableIntStateOf(0)

    /** Why the page can't go on. */
    var problem by mutableStateOf<String?>(null)
}

/** Paying by card, over everything else, and how it ended. */
@Composable
fun TaxiPaymentScreen(model: TaxiModel) {
    val payment = model.payment ?: return
    val checkout = model.checkout ?: return
    var leaving by remember { mutableStateOf(false) }
    val address = checkout.address
    val page = remember(address) { PayPage(address.orEmpty()) }
    // Only then can there be a payment that this app doesn't know of.
    val mayBePaid = !payment.isPaid && page.problem == null && (checkout.step == TaxiCheckout.Step.WEB || checkout.unsure)
    val close = {
        when {
            checkout.card.check?.shown == true -> checkout.card.abandon()
            checkout.busy -> Unit
            mayBePaid -> leaving = true
            else -> model.closePayment()
        }
    }
    // The amount was typed on the page before.
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() }
    BackHandler(onBack = close)
    val problem = page.problem
    Box(Modifier.fillMaxSize()) {
        BankCheckPage(checkout.card)
        when {
            payment.isPaid -> Ended(payment, checkout, model::closePayment)
            checkout.step == TaxiCheckout.Step.TERMS -> Terms(payment, checkout, close)
            checkout.step == TaxiCheckout.Step.BANK_ONLY ->
                Message("Pay on the bank's page", "Bank of Maldives asks for this payment on its own page.", "Open the bank's page", close, checkout::payOnWeb)
            checkout.step == TaxiCheckout.Step.WEB && problem != null -> Message("The bank's page stopped", problem, "Check the payment", close, checkout::backFromBank)
            checkout.step == TaxiCheckout.Step.WEB && address != null -> OnWeb(model, checkout, page, address, close)
            checkout.step == TaxiCheckout.Step.FAILED && checkout.wasOnWeb ->
                Message("The bank did not answer", "Check how the payment ended before you pay again.", "Check the payment", close, checkout::tryAgain)
            checkout.step == TaxiCheckout.Step.FAILED ->
                Message("The payment didn't open", "Nothing was charged. " + (checkout.problem ?: "Check your connection."), "Try again", close, checkout::tryAgain)
            checkout.step == TaxiCheckout.Step.CARD -> CardEntry(payment, checkout, close)
            else -> Waiting(close)
        }
    }
    BankQuestions(checkout.card)
    if (leaving && mayBePaid) {
        HomeDialog(
            "Leave payment?", "If you have already confirmed the payment, stay until it finishes.",
            listOf(DialogAction("Stay") { leaving = false }),
            cancel = "Leave", onCancel = model::closePayment, onDismiss = { leaving = false },
        )
    }
}

/** Malé Taxi's refund terms, which have to be agreed to before it makes the payment. */
@Composable
private fun Terms(payment: TaxiPayment, checkout: TaxiCheckout, close: () -> Unit) {
    var reading by remember { mutableStateOf(false) }
    NiyamiScreen("Payment", close, bottomBar = { BottomAction("Agree and continue", checkout::agree) }) { padding ->
        Form(padding) {
            FormSection {
                ValueRow("For", if (payment.forTrip) "Your taxi" else "Your taxi wallet")
                RowDivider()
                ValueRow("Pay Malé Taxi", money(payment.amount))
            }
            HomeLink("By continuing you agree to the refund terms") { reading = true }
        }
    }
    if (reading) HomeDialog("Refund terms", checkout.terms, cancel = "Close", onCancel = { reading = false })
}

@Composable
private fun CardEntry(payment: TaxiPayment, checkout: TaxiCheckout, close: () -> Unit) {
    val page = checkout.page ?: return
    NiyamiScreen(
        "Payment",
        close,
        bottomBar = {
            if (checkout.unsure) {
                BottomAction("Check the payment", checkout::pay, busy = checkout.busy)
            } else {
                BottomAction("Pay ${page.amountText}", checkout::pay, checkout.card.isValid, checkout.busy, Icons.Default.CreditCard)
            }
        },
    ) { padding ->
        Form(padding) {
            FormSection {
                ValueRow("For", if (payment.forTrip) "Your taxi" else "Your taxi wallet")
                RowDivider()
                ValueRow("Pay ${page.merchantName.ifEmpty { "Malé Taxi" }}", page.amountText)
            }
            CardFields(checkout.card, enabled = !checkout.busy)
            Problem(checkout.problem, Modifier)
            if (checkout.busy) {
                Quiet("Talking to your bank. Keep the app open.")
            } else if (!checkout.unsure) {
                TextButton(checkout::payOnWeb, Modifier.align(Alignment.CenterHorizontally)) { Text("Pay on the bank's page instead") }
            }
        }
    }
}

@Composable
private fun Waiting(close: () -> Unit) = NiyamiScreen("Payment", close) { padding ->
    Column(Modifier.fillMaxSize().padding(padding), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Quiet("Opening the bank")
    }
}

@Composable
private fun Message(title: String, text: String, action: String, close: () -> Unit, onAction: () -> Unit = close) =
    NiyamiScreen("Payment", close, bottomBar = { BottomAction(action, onAction) }) { padding ->
        Notice(Icons.Default.CreditCard, title, text, Modifier.padding(padding))
    }

@Composable
private fun Ended(payment: TaxiPayment, checkout: TaxiCheckout, close: () -> Unit) {
    when {
        checkout.busy -> Waiting(close)
        checkout.untold -> Message(
            "Paid, but not confirmed",
            "Your bank took the payment, and Malé Taxi hasn't confirmed it yet. Don't pay again.",
            "Tell Malé Taxi again",
            close,
            checkout::tellAgain,
        )
        else -> Message(
            "Paid",
            if (payment.forTrip) "Your trip shows it once Malé Taxi confirms it." else "Your wallet shows it once Malé Taxi confirms it.",
            "Done",
            close,
        )
    }
}

/** The bank's page, for when it won't take a card from the app. */
@Composable
private fun OnWeb(model: TaxiModel, checkout: TaxiCheckout, page: PayPage, address: String, close: () -> Unit) =
    Surface(Modifier.fillMaxSize(), color = Theme.paper) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(Icons.Outlined.Close, "Close") }
                Column(Modifier.padding(horizontal = 8.dp)) {
                    Title("Payment")
                    Quiet(page.host)
                }
            }
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    { context -> payView(context, page, { model.banks }, checkout::backFromBank).apply { loadUrl(address) } },
                    Modifier.fillMaxSize().clipToBounds(),
                    onRelease = { it.destroy() },
                )
                if (page.progress < 100) LinearProgressIndicator({ page.progress / 100f }, Modifier.fillMaxWidth())
            }
        }
    }

// Payment pages and the bank's own check need scripts. Nothing of the app is offered to them.
@SuppressLint("SetJavaScriptEnabled")
private fun payView(
    context: Context,
    page: PayPage,
    banks: () -> Set<String>,
    /** The bank is done, and the app takes over again. */
    onBack: () -> Unit,
) = WebView(context).apply {
    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.setGeolocationEnabled(false)
    // The bank's check runs in a frame from another site.
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, progress: Int) {
            page.progress = progress
        }
    }
    webViewClient = object : WebViewClient() {
        /** True when the page must not go on to [url]. */
        private fun stops(url: String): Boolean {
            if (isBackAtMaleTaxi(url)) {
                onBack()
                return true
            }
            if (url.startsWith("about:") || isBankSite(url, banks())) return false
            page.problem = "It tried to open ${url.toUri().host ?: "an address"}, which is not one of the banks that Malé Taxi uses."
            return true
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
            request.isForMainFrame && stops(request.url.toString())

        // Forms that are posted are only seen here.
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            page.host = url.toUri().host ?: page.host
            if (stops(url)) view.stopLoading()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                page.problem = "Check your connection. If you had already confirmed the payment, check with your bank before you pay again."
            }
        }

        /** Without this, a crash in the page would close the app. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            page.problem = "Open it again. If you had already confirmed the payment, check with your bank first."
            return true
        }
    }
}
