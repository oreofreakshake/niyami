package me.yazak.niyami.rtl

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup.LayoutParams
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import me.yazak.niyami.engine.BmlCardPayClient
import me.yazak.niyami.pay.BankCheckPage
import me.yazak.niyami.pay.BankQuestions
import me.yazak.niyami.pay.CardFields
import me.yazak.niyami.rtl.domain.BoughtTicket
import me.yazak.niyami.rtl.domain.Line
import me.yazak.niyami.rtl.domain.Reason
import me.yazak.niyami.rtl.domain.TransportError
import me.yazak.niyami.rtl.domain.paymentResult
import me.yazak.niyami.support.BottomAction
import me.yazak.niyami.support.DialogAction
import me.yazak.niyami.support.Form
import me.yazak.niyami.support.FormSection
import me.yazak.niyami.support.HomeDialog
import me.yazak.niyami.support.NiyamiScreen
import me.yazak.niyami.support.Theme
import me.yazak.niyami.support.ValueRow

/** What the payment page is doing. */
private class PageState(url: String) {
    var host by mutableStateOf(url.toUri().host.orEmpty())
    var progress by mutableIntStateOf(0)
    var failed by mutableStateOf(false)
    var view: WebView? = null

    /** Goes up to start again with a new page. */
    var attempt by mutableIntStateOf(0)
}

/**
 * Paying for a ticket, and how it ended.
 *
 * The card is asked for here and goes straight to the bank. Only an order that can't be paid
 * that way opens the page itself, and then the app doesn't read or change what is typed there.
 */
@Composable
fun PaymentScreen(url: String, line: Line?, model: RtlModel) {
    val checkout = model.checkout
    val onWeb = checkout.paid == null && checkout.step == Checkout.Step.WEB
    var leaving by rememberSaveable { mutableStateOf(false) }
    // Only then can there be a payment that this app doesn't know of.
    val mayBePaid = checkout.paid == null && (onWeb || checkout.problem is PayProblem.Unsure)
    val close = {
        when {
            checkout.card.check?.shown == true -> checkout.card.abandon()
            checkout.busy -> Unit
            mayBePaid -> leaving = true
            else -> model.closePayment()
        }
    }
    BackHandler(onBack = close)

    Box(Modifier.fillMaxSize()) {
        BankCheckPage(checkout.card)
        if (onWeb) WebPayment(url, checkout, close) else CardCheckout(line, model.beingBought, checkout, close, model::viewTicket)
    }
    BankQuestions(checkout.card)

    if (leaving && mayBePaid) {
        HomeDialog(
            stringResource(R.string.leave_payment),
            stringResource(R.string.leave_payment_detail),
            listOf(DialogAction(stringResource(R.string.stay)) { leaving = false }),
            stringResource(R.string.leave),
            onCancel = {
                leaving = false
                model.closePayment()
            },
            onDismiss = { leaving = false },
        )
    }
}

/** The native payment: the ticket, the card, and the result. */
@Composable
private fun CardCheckout(line: Line?, ticket: BoughtTicket?, checkout: Checkout, close: () -> Unit, viewTicket: () -> Unit) {
    val page = checkout.page
    NiyamiScreen(
        title = stringResource(R.string.payment),
        onBack = close,
        bottomBar = {
            when {
                checkout.untold && checkout.busy -> Unit
                checkout.untold -> BottomAction(stringResource(R.string.tell_again), checkout::tellAgain, busy = checkout.busy)
                checkout.paid == true -> BottomAction(stringResource(R.string.view_ticket), viewTicket, icon = Icons.Outlined.ConfirmationNumber)
                checkout.paid == false -> BottomAction(stringResource(R.string.back_to_ticket), close)
                page == null -> Unit
                checkout.problem is PayProblem.Unsure ->
                    BottomAction(stringResource(R.string.check_payment), checkout::pay, busy = checkout.busy)
                else -> BottomAction(
                    stringResource(R.string.pay_amount, page.amountText), checkout::pay,
                    enabled = checkout.card.isValid, busy = checkout.busy, icon = Icons.Default.CreditCard,
                )
            }
        },
    ) { padding ->
        Form(padding) {
            if (page != null) Bought(line, ticket, page)
            when {
                checkout.untold && checkout.busy -> Loading(stringResource(R.string.telling))
                checkout.untold -> Notice(
                    stringResource(R.string.told_later),
                    stringResource(R.string.told_later_detail, checkout.url?.let(BmlCardPayClient::transactionAt).orEmpty()),
                )
                checkout.paid == true -> Notice(stringResource(R.string.paid), stringResource(R.string.paid_detail))
                checkout.paid == false -> Notice(stringResource(R.string.not_paid), stringResource(R.string.not_paid_detail))
                page != null -> {
                    CardFields(checkout.card, enabled = !checkout.busy)
                    Problem(checkout.problem?.text())
                    if (checkout.busy) {
                        Muted(stringResource(R.string.paying))
                    } else if (checkout.problem !is PayProblem.Unsure) {
                        TextButton(checkout::payOnWeb, Modifier.align(Alignment.CenterHorizontally)) {
                            Text(stringResource(R.string.pay_on_page))
                        }
                    }
                }
                checkout.step == Checkout.Step.FAILED -> Notice(
                    stringResource(R.string.page_failed),
                    stringResource(R.string.pay_not_sent),
                    stringResource(R.string.try_again),
                    checkout::retry,
                )
                else -> Loading(stringResource(R.string.opening_bank))
            }
        }
    }
}

/** The ticket, with the amount the bank says it will charge. */
@Composable
private fun Bought(line: Line?, ticket: BoughtTicket?, page: BmlCardPayClient.PayPage) {
    val from = ticket?.from
    val to = ticket?.to
    val trip = if (from != null && to != null) from to to else null
    val payee = page.merchantName.ifEmpty { "RTL" }
    if (line != null) {
        TicketStub(line, stringResource(R.string.pay_to, payee), page.amountText, trip, ticket?.number?.ifBlank { null } ?: line.number)
    } else {
        FormSection { ValueRow(stringResource(R.string.pay_to, payee), page.amountText) }
    }
}

@Composable
private fun PayProblem.text() = when (this) {
    is PayProblem.Said -> words
    is PayProblem.OtherAmount -> stringResource(R.string.other_amount, amount)
    PayProblem.NotSent -> stringResource(R.string.pay_not_sent)
    is PayProblem.Unsure -> stringResource(R.string.pay_unsure, why)
    is PayProblem.NotPaid -> stringResource(R.string.pay_not_paid, why)
}

/** The page itself. The address always shows, so that passengers can see who gets their card details. */
@Composable
private fun WebPayment(url: String, checkout: Checkout, close: () -> Unit) {
    val page = remember(url) { PageState(url) }
    Surface(Modifier.fillMaxSize(), color = Theme.paper) {
        // Includes the keyboard, so that the field being typed in stays in view.
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            TopBar(page.host, close)
            if (WebView.getCurrentWebViewPackage() == null) {
                Notice(TransportError(Reason.NO_WEB_PAGE).text())
            } else {
                Page(url, page, checkout)
            }
        }
    }
}

@Composable
private fun TopBar(host: String?, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClose) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
        Column(Modifier.padding(horizontal = 8.dp)) {
            Text(
                stringResource(R.string.payment),
                Modifier.semantics { heading() },
                style = Theme.sans(17, FontWeight.SemiBold),
                color = Theme.ink,
            )
            if (host != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.Lock,
                        null,
                        Modifier.padding(end = 4.dp).size(14.dp),
                        tint = Theme.inkDim,
                    )
                    Muted(host)
                }
            }
        }
    }
}

@Composable
private fun Page(url: String, page: PageState, checkout: Checkout) {
    val background = Theme.surface.toArgb()
    Box(Modifier.fillMaxSize()) {
        key(page.attempt) {
            AndroidView(
                factory = { context -> paymentView(context, background, page, checkout).apply { loadUrl(url) } },
                // A web page otherwise paints over the bar above it.
                modifier = Modifier.fillMaxSize().clipToBounds(),
                onRelease = {
                    page.view = null
                    it.destroy()
                },
            )
        }
        if (page.failed) {
            Surface(Modifier.fillMaxSize(), color = Theme.paper) {
                Notice(
                    stringResource(R.string.page_failed),
                    stringResource(R.string.page_failed_detail),
                    stringResource(R.string.try_again),
                ) {
                    page.failed = false
                    // Never sends a form again, so this can't pay twice.
                    page.view?.reload() ?: page.attempt++
                }
            }
        } else if (page.progress < 100) {
            LinearProgressIndicator({ page.progress / 100f }, Modifier.fillMaxWidth().height(2.dp), drawStopIndicator = {})
        }
    }
}

// Payment pages and the bank's own check need scripts. Nothing of the app is offered to them.
@SuppressLint("SetJavaScriptEnabled")
private fun paymentView(
    context: Context,
    background: Int,
    page: PageState,
    checkout: Checkout,
): WebView {
    // The page takes light or dark from the theme here, and Niyami is always light.
    return WebView(ContextThemeWrapper(context, android.R.style.Theme_Material_Light_NoActionBar)).apply {
        page.view = this
        // Pages that fill the screen have no height without this.
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        setBackgroundColor(background)
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowContentAccess = false
        settings.setGeolocationEnabled(false)
        // The bank's check runs in a frame from another site.
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, progress: Int) {
                page.progress = progress
            }
        }
        webViewClient = PaymentClient(page, checkout)
    }
}

private class PaymentClient(private val page: PageState, private val checkout: Checkout) : WebViewClient() {
    /** The page is done: it is back at RTL, or at the bank, which the app takes over. */
    private fun ended(url: String): Boolean {
        val paid = paymentResult(url) ?: return checkout.reachedBank(url)
        checkout.webEnded(paid)
        return true
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url
        if (request.isForMainFrame && ended(url.toString())) return true
        when (url.scheme) {
            "https", "about", "blob", "data" -> return false
            "tel", "mailto" -> if (request.hasGesture()) {
                try {
                    view.context.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                    // There is nothing on this phone to call or write with.
                }
            }
        }
        return true
    }

    // Forms that are posted, and moves within RTL's site, are only seen here.
    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        page.host = url.toUri().host ?: page.host
        if (ended(url)) view.stopLoading()
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        ended(url)
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) page.failed = true
    }

    /** Without this, a crash in the page would close the app. */
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        page.view = null
        page.failed = true
        return true
    }
}
