package me.yazak.niyami.pay

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PhonelinkLock
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import me.yazak.niyami.support.Choice
import me.yazak.niyami.support.ChoiceList
import me.yazak.niyami.support.HomeButton
import me.yazak.niyami.support.HomeDialog
import me.yazak.niyami.support.HomeLink
import me.yazak.niyami.support.HomeStyle
import me.yazak.niyami.support.Theme
import me.yazak.niyami.support.homeBox

/** How a code reaches the passenger. */
enum class CodeWay(internal val icon: ImageVector) {
    TEXT(Icons.AutoMirrored.Outlined.Message),
    EMAIL(Icons.Outlined.Email),
    APP(Icons.Outlined.PhonelinkLock),
    OTHER(Icons.Outlined.Key),
}

/** One of the bank's choices, as it is shown. */
data class CodeChoice(val way: CodeWay, val title: String, val detail: String?)

private val HIDDEN = Regex("""\+?[^\s:()]*[*•●]+[^\s:()]*(?: ?[*•●\d]+)*""")
private val SAYS_TEXT = Regex("""\b(sms|text|mobile|phone)\b""", RegexOption.IGNORE_CASE)
private val SAYS_EMAIL = Regex("""\be-?mail\b|@""", RegexOption.IGNORE_CASE)
private val SAYS_APP = Regex("""\b(token|authenticator|app)\b""", RegexOption.IGNORE_CASE)

/** Splits the bank's words into the way and the address. Anything unusual is shown as the bank wrote it. */
fun codeChoice(label: String): CodeChoice {
    val said = label.trim()
    val ways = listOfNotNull(
        CodeWay.TEXT.takeIf { SAYS_TEXT.containsMatchIn(said) },
        CodeWay.EMAIL.takeIf { SAYS_EMAIL.containsMatchIn(said) },
        CodeWay.APP.takeIf { SAYS_APP.containsMatchIn(said) },
    )
    val hidden = HIDDEN.find(said)?.value
    val way = ways.singleOrNull()
        ?: (CodeWay.TEXT.takeIf { ways.isEmpty() && hidden != null })
        ?: return CodeChoice(CodeWay.OTHER, said, null)
    val title = when (way) {
        CodeWay.TEXT -> "Text message"
        CodeWay.EMAIL -> "Email"
        else -> "Authenticator app"
    }
    if (hidden != null) return CodeChoice(way, title, hidden)
    // A plain name needs no repeating, but a sentence can say something that matters.
    if (said.length > 24) return CodeChoice(way, said, null)
    return CodeChoice(
        way, title,
        when (way) {
            CodeWay.TEXT -> "To the number your bank has for you"
            CodeWay.EMAIL -> "To the address your bank has for you"
            else -> "Use the code it shows you"
        },
    )
}

/** Asks where the bank should send its code. [choices] are the values to answer with, and the bank's words. */
@Composable
fun BankChannelSheet(choices: List<Pair<String, String>>, onChoose: (String) -> Unit, onCancel: () -> Unit) =
    // A stray tap or back press must not cancel a payment, so only Cancel does.
    BankDialog("Where should the bank send your code?", onCancel) {
        ChoiceList(choices.map { (value, label) -> codeChoice(label).let { Choice(value, it.title, rememberVectorPainter(it.way.icon), it.detail) } }, onPick = onChoose)
    }

/** Asks for the code itself. [hint] is what the bank said about it. */
@Composable
fun BankCodeSheet(
    code: String,
    onCode: (String) -> Unit,
    rejected: Boolean,
    hint: String?,
    onSubmit: () -> Unit,
    onCancel: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val complete = code.length >= 4
    BankDialog("Confirm payment", onCancel) {
        BasicTextField(
            code,
            { typed -> onCode(typed.filter { it in '0'..'9' }.take(10)) },
            Modifier.fillMaxWidth().focusRequester(focus).semantics {
                contentDescription = "Code"
                contentType = ContentType.SmsOtpCode
            },
            singleLine = true,
            textStyle = Theme.sans(22, FontWeight.SemiBold).copy(color = HomeStyle.ink, letterSpacing = 2.sp),
            cursorBrush = SolidColor(HomeStyle.sky),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (complete) onSubmit() }),
            decorationBox = { field ->
                Box(Modifier.fillMaxWidth().homeBox()) {
                    if (code.isEmpty()) Text("Code", style = Theme.sans(22, FontWeight.SemiBold), color = HomeStyle.dim.copy(alpha = .6f))
                    field()
                }
            },
        )
        Text(
            if (rejected) "That code wasn't accepted. Check it, or wait for a new one, and try again."
            else hint ?: "Your bank just sent a one-time code to confirm this payment.",
            Modifier.semantics { if (rejected) liveRegion = LiveRegionMode.Assertive },
            color = if (rejected) HomeStyle.bad else HomeStyle.dim,
            style = Theme.sans(13, FontWeight.Normal),
        )
        HomeButton("Submit", enabled = complete, onClick = onSubmit)
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** A question from the bank, over whatever is being paid. */
@Composable
private fun BankDialog(title: String, onCancel: () -> Unit, content: @Composable ColumnScope.() -> Unit) = HomeDialog(title) {
    content()
    HomeLink("Cancel", onClick = onCancel)
}
