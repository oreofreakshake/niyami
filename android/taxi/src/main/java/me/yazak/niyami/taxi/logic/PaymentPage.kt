package me.yazak.niyami.taxi.logic

import java.net.URI
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

private const val SERVER = "api.maletaxi.com"

/** What Malé Taxi wants agreed to, and what makes the payment at the bank after that. */
class PaymentOrder(val terms: String, val url: String, val body: JsonObject)

// The page writes it as a script does, with names that aren't quoted.
private val script = Json { isLenient = true }
private val TERMS = Regex("""<div class="terms-box">(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
private val HEADING = Regex("<strong>.*?</strong>", RegexOption.DOT_MATCHES_ALL)
private val TAG = Regex("<[^>]*>")
private val SPACE = Regex("\\s+")
private val CALL = Regex("""fetch\("([^"]+)".*?JSON\.stringify\((\{.*?\})\)""", RegexOption.DOT_MATCHES_ALL)

/** Reads Malé Taxi's payment page, so that it never has to be shown. Null if it isn't for [amount], or isn't understood. */
fun readPaymentPage(html: String, amount: Double): PaymentOrder? {
    val (url, body) = CALL.find(html)?.destructured ?: return null
    val at = address(url) ?: return null
    if (at.scheme != "https" || at.host != SERVER) return null
    val order = runCatching { script.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
    val asked = (order["amount"] as? JsonPrimitive)?.doubleOrNull ?: return null
    if (abs(asked - amount) >= .005 || (order["currency"] as? JsonPrimitive)?.contentOrNull != "MVR") return null
    return PaymentOrder(TERMS.find(html)?.groupValues?.get(1).orEmpty().replace(HEADING, " ").plain(), url, order)
}

private fun String.plain() = replace(TAG, " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
    .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace(SPACE, " ").trim()

/** The address without what follows it, which can hold characters that Java refuses. */
private fun address(url: String) = runCatching { URI(url.substringBefore('?').substringBefore('#')) }.getOrNull()

/** Whether the bank is done and hands back to Malé Taxi, whose pages the app never shows. */
fun isBackAtMaleTaxi(url: String): Boolean {
    val at = address(url) ?: return false
    return at.scheme == "maletaxi" || at.scheme == "https" && at.host.equals(SERVER, true)
}

/** Whether the bank's page may lead here: one of the [banks], or what is under them. */
fun isBankSite(url: String, banks: Set<String>): Boolean {
    val at = address(url) ?: return false
    val host = at.host?.lowercase() ?: return false
    return at.scheme == "https" && banks.any { host == it || host.endsWith(".$it") }
}
