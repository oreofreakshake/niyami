package me.yazak.niyami.taxi.ui

import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.yazak.niyami.engine.BmlCardPayClient
import me.yazak.niyami.engine.BmlCardPayClient.PageResult
import me.yazak.niyami.engine.BmlCardPayClient.PayResult
import me.yazak.niyami.pay.CardPayment
import me.yazak.niyami.taxi.data.TaxiError
import me.yazak.niyami.taxi.logic.PaymentOrder

/** The bank can take a moment to record a payment. */
private const val ASK_TIMES = 4
private const val ASK_EVERY = 3_000L

/**
 * Pays for a taxi in the app, through Bank of Maldives as flights and RTL's tickets are. Malé
 * Taxi wants its refund terms agreed to first, and then makes the payment at the bank. No page of
 * Malé Taxi is ever shown, and the bank's own only when it won't take a card from the app.
 */
@Stable
class TaxiCheckout(
    private val makeBank: () -> BmlCardPayClient,
    private val amount: Double,
    private val ask: suspend () -> PaymentOrder,
    private val open: suspend (PaymentOrder) -> String,
    private val onPaid: () -> Unit,
) {
    /** [BANK_ONLY] is when the bank wants to be paid on its own page, which is [WEB]. */
    enum class Step { OPENING, TERMS, READING, CARD, BANK_ONLY, WEB, FAILED }

    var step by mutableStateOf(Step.OPENING)
        private set
    var page by mutableStateOf<BmlCardPayClient.PayPage?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    /** The card was used, and the bank hasn't said how it ended. */
    var unsure by mutableStateOf(false)
        private set

    /** The bank is being talked to about the money, so leaving has to wait. */
    var busy by mutableStateOf(false)
        private set

    /** Paid, but Malé Taxi hasn't confirmed that it knows. */
    var untold by mutableStateOf(false)
        private set

    /** Malé Taxi's refund terms. */
    var terms by mutableStateOf("")
        private set

    /** The bank's page, once it is known. */
    var address by mutableStateOf<String?>(null)
        private set
    val card = CardPayment()

    private var paid = false
    private var order: PaymentOrder? = null

    /** The bank's page was open, where it can have been paid. */
    var wasOnWeb by mutableStateOf(false)
        private set
    private var bank = makeBank()
    private var job: Job? = null

    // Not the screen's: leaving it must not stop a payment before Malé Taxi hears of it.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        start()
    }

    private fun failed(error: TaxiError) {
        problem = error.message
        step = Step.FAILED
    }

    private fun start() {
        step = Step.OPENING
        problem = null
        job = scope.launch {
            try {
                val made = ask()
                order = made
                terms = made.terms
                if (made.terms.isEmpty()) agree() else step = Step.TERMS
            } catch (error: TaxiError) {
                failed(error)
            }
        }
    }

    /** The terms are agreed to, so the payment is made at the bank. */
    fun agree() {
        val made = order ?: return
        order = null
        step = Step.READING
        job = scope.launch {
            try {
                val url = open(made)
                if (BmlCardPayClient.transactionAt(url) == null) throw TaxiError("The bank did not open the payment.")
                address = url
                read()
            } catch (error: TaxiError) {
                failed(error)
            }
        }
    }

    /** Goes on from where it stopped. */
    fun tryAgain() = if (address == null) start() else read()

    private fun read() {
        val id = address?.let(BmlCardPayClient::transactionAt) ?: return
        step = Step.READING
        problem = null
        job = scope.launch {
            bank = makeBank()
            when (val result = bank.fetchPayPage(id)) {
                is PageResult.Ready -> when {
                    result.page.isPaid -> finish(id)
                    result.page.supportsCard -> {
                        page = result.page
                        step = Step.CARD
                        if (wasOnWeb) {
                            unsure = true
                            problem = "The bank hasn't confirmed a payment. If you paid on its page, check again in a moment."
                        } else if (result.page.currency != "MVR" || abs(result.page.amount - amount) >= .005) {
                            problem = "The bank asks for ${result.page.amountText}, which is not the amount you chose."
                        }
                    }
                    else -> step = Step.BANK_ONLY
                }
                PageResult.Blocked -> step = Step.BANK_ONLY
                is PageResult.Error -> step = Step.FAILED
            }
        }
    }

    /** Shows the bank's page itself, which has its other ways to pay. */
    fun payOnWeb() {
        wasOnWeb = true
        card.clear()
        problem = null
        step = Step.WEB
    }

    /** The bank's page is done. How it went is asked from the bank, not from where the page led. */
    fun backFromBank() {
        if (step == Step.WEB) read()
    }

    /** Pays, or first finds out how the last try ended if that isn't known. */
    fun pay() {
        val id = page?.transactionId ?: return
        val details = card.card()
        if (busy || paid || !unsure && details == null) return
        val before = problem
        busy = true
        problem = null
        job = scope.launch {
            try {
                // Never sends a card for something that is paid, and renews the bank's session.
                val now = bank.fetchPayPage(id)
                when {
                    now !is PageResult.Ready -> problem = if (unsure) before else "The bank did not answer. Your card was not used."
                    now.page.isPaid -> finish(id)
                    unsure -> {
                        unsure = false
                        wasOnWeb = false
                        problem = "The bank has no payment for this, so you can try again."
                    }
                    details != null -> {
                        page = now.page
                        send(now.page, details)
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    private suspend fun send(page: BmlCardPayClient.PayPage, details: BmlCardPayClient.Card) {
        val result = bank.pay(page, details, card)
        // Steps and status codes only, never what was typed.
        Log.i("NiyamiPay", "taxi ${result.javaClass.simpleName}: ${bank.trace}")
        when (result) {
            is PayResult.Success -> ended(told = result.returnedTo != null)
            is PayResult.Failure -> if (result.unknown) ask(page.transactionId, result.message) else problem = result.message
            PayResult.CloudflareBlocked -> problem = BmlCardPayClient.BLOCKED_MESSAGE
            PayResult.Cancelled -> Unit
        }
    }

    /** Asks the bank after a lost reply. */
    private suspend fun ask(id: String, why: String) {
        repeat(ASK_TIMES) { time ->
            if (time > 0) delay(ASK_EVERY)
            val now = bank.fetchPayPage(id)
            if (now is PageResult.Ready && now.page.isPaid) return finish(id)
        }
        unsure = true
        problem = "$why. Your card may have been charged. Check the payment before you try again."
    }

    private suspend fun finish(id: String) {
        busy = true
        try {
            ended(told = bank.returnToMerchant(id) != null)
        } finally {
            busy = false
        }
    }

    private fun ended(told: Boolean) {
        card.clear()
        problem = null
        unsure = false
        untold = !told
        if (!paid) {
            paid = true
            onPaid()
        }
    }

    /** Tells Malé Taxi again that it was paid. This charges nothing. */
    fun tellAgain() {
        val id = address?.let(BmlCardPayClient::transactionAt) ?: return
        if (!busy) job = scope.launch { finish(id) }
    }

    /** False if the bank is still being talked to. */
    fun close(): Boolean {
        if (busy) return false
        job?.cancel()
        card.clear()
        return true
    }

    /** The app is closing. Nobody is left to answer the bank's questions. */
    fun abandon() {
        if (busy) card.abandon() else job?.cancel()
    }
}
