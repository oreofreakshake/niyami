package me.yazak.niyami

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAddAlt1
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import java.time.LocalDate
import me.yazak.niyami.support.BeaconButton
import me.yazak.niyami.support.Choice
import me.yazak.niyami.support.ChoiceList
import me.yazak.niyami.support.DateRow
import me.yazak.niyami.support.DialogAction
import me.yazak.niyami.support.HomeButton
import me.yazak.niyami.support.HomeDialog
import me.yazak.niyami.support.HomeLink
import me.yazak.niyami.support.HomeSheet
import me.yazak.niyami.support.HomeStyle
import me.yazak.niyami.support.NiyamiTheme
import me.yazak.niyami.support.PickerRow
import me.yazak.niyami.support.Theme

@Composable
private fun Field(p: Passenger, key: String, label: String, valid: Boolean = p.valid(key)) {
    val invalid = p[key].isNotEmpty() && !valid
    val hint =
        when (key) {
            "FIRST_NAME",
            "LAST_NAME" -> "Use Latin letters."
            "NUMBER" -> "At least 4 letters or digits."
            "email" -> "Enter a valid email address."
            "mobile" -> "Enter a valid mobile number."
            "dial" -> "Use 1 to 4 digits."
            else -> "2-letter country code, e.g. MV."
        }
    val keyboard =
        when (key) {
            "email" -> KeyboardType.Email
            "mobile" -> KeyboardType.Phone
            "dial" -> KeyboardType.Number
            else -> KeyboardType.Text
        }
    OutlinedTextField(
        p[key],
        {
            p.fields[key] =
                when (key) {
                    "NATIONALITY",
                    "ISSUING_COUNTRY" -> it.uppercase().take(2)
                    "mobile",
                    "dial" -> it.filter(Char::isDigit)
                    else -> it
                }
        },
        Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(label) },
        keyboardOptions =
            KeyboardOptions(
                keyboardType = keyboard,
                autoCorrectEnabled = false,
                capitalization =
                    when (key) {
                        "NUMBER",
                        "NATIONALITY",
                        "ISSUING_COUNTRY" -> KeyboardCapitalization.Characters
                        "FIRST_NAME",
                        "LAST_NAME" -> KeyboardCapitalization.Words
                        else -> KeyboardCapitalization.None
                    },
            ),
        isError = invalid,
        supportingText =
            if (invalid) {
                { Text(hint) }
            } else null,
    )
}

/** A choice that opens a sheet, as wide as the fields around it. */
@Composable
private fun Choice(p: Passenger, key: String, label: String, values: Map<String, String>) =
    PickerRow(label, p[key], values.toList()) { p.fields[key] = it }

@Composable
private fun DateButton(label: String, value: LocalDate, min: LocalDate = LocalDate.of(1900, 1, 1), max: LocalDate = LocalDate.of(2100, 12, 31), change: (LocalDate) -> Unit) =
    DateRow(label, value, min, max, onChange = change)

@Composable
private fun Form(p: Passenger, editingProfile: Boolean = false) {
    Choice(p, "TITLE", "Title", listOf("MR", "MRS", "MS", "MSTR", "MISS").associateWith { it })
    Field(p, "FIRST_NAME", "First name")
    Field(p, "LAST_NAME", "Last name")
    Field(p, "NATIONALITY", "Nationality (ISO-2)")
    if (editingProfile || p.type != "ADT")
        DateButton("Date of birth", LocalDate.parse(p["DATE_OF_BIRTH"]), max = LocalDate.now()) {
            p.fields["DATE_OF_BIRTH"] = it.toString()
        }
    Choice(p, "GENDER", "Gender", mapOf("M" to "Male", "F" to "Female"))
    Choice(p, "TYPE", "Document", mapOf("P" to "Passport", "I" to "ID card"))
    Field(p, "NUMBER", "Document number")
    Field(p, "ISSUING_COUNTRY", "Issuing country (ISO-2)")
    DateButton("Expiry", LocalDate.parse(p["EXPIRY_DATE"]), LocalDate.now()) {
        p.fields["EXPIRY_DATE"] = it.toString()
    }
}

private fun Passenger.emailValid() =
    android.util.Patterns.EMAIL_ADDRESS.matcher(this["email"].trim()).matches()

private fun Passenger.contactValid() =
    emailValid() && this["dial"].length in 1..4 && this["mobile"].length in 5..15

@Composable
private fun Contact(p: Passenger) {
    Panel {
        Title("Contact", 18)
        Field(p, "email", "Email", p.emailValid())
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(90.dp)) { Field(p, "dial", "Code", p["dial"].length in 1..4) }
            Box(Modifier.weight(1f)) { Field(p, "mobile", "Mobile", p["mobile"].length in 5..15) }
        }
    }
}

/** Fills this traveller in from a saved one, saves what is typed, or leads to all that are saved. */
@Composable
private fun SavedMenu(b: Booking, p: Passenger) {
    var open by remember { mutableStateOf(false) }
    IconButton({ open = true }) { Icon(Icons.Outlined.PersonAddAlt1, "Saved passengers", tint = HomeStyle.sky) }
    if (open) HomeSheet("Saved passengers", { open = false }) {
        if (b.store.people.isNotEmpty()) {
            ChoiceList(b.store.people.map { Choice(it, it.name, rememberVectorPainter(Icons.Outlined.Person)) }) { saved ->
                p.applySaved(saved, b.contact)
                open = false
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HomeButton("Save these details", enabled = p.canSave) {
                open = false
                b.runStep("Saving…") { b.save(p) }
            }
            HomeLink("Manage saved passengers", color = HomeStyle.sky) {
                open = false
                b.previous = Screen.Details
                b.screen = Screen.Saved
            }
        }
    }
}

@Composable
fun PassengerScreens(b: Booking) {
    when (b.screen) {
        Screen.Saved -> {
            if (b.store.people.isEmpty())
                Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.PersonAddAlt1, null, Modifier.size(38.dp), tint = HomeStyle.sky)
                    Text(
                        "Save a traveller's details here, or from the passenger form, to use them again.",
                        Modifier.widthIn(max = 270.dp), HomeStyle.dim, style = Theme.sans(14, FontWeight.Normal), textAlign = TextAlign.Center,
                    )
                }
            if (b.store.people.isNotEmpty()) Panel {
                b.store.people.forEachIndexed { index, p ->
                    if (index > 0) HorizontalDivider(color = HomeStyle.line)
                    Line {
                        Column(
                            Modifier.weight(1f).clickable {
                                b.draft = Passenger(p.id).apply { fields.putAll(p.fields) }
                                b.screen = Screen.Edit
                            }.padding(vertical = 6.dp),
                            Arrangement.spacedBy(4.dp),
                        ) {
                            Text(p.name, style = Theme.sans(15, FontWeight.Medium), color = HomeStyle.ink)
                            Text("${p["NATIONALITY"]}, document ${p["NUMBER"]}", style = Theme.sans(13, FontWeight.Normal), color = HomeStyle.dim)
                        }
                        IconButton({ b.runStep("Removing…") { b.store.update(p, true) } }) {
                            Icon(Icons.Outlined.Delete, "Delete", tint = HomeStyle.dim)
                        }
                    }
                }
            }
            HomeButton("Add passenger") {
                b.draft = Passenger()
                b.screen = Screen.Edit
            }
        }
        Screen.Edit -> {
            Panel { Form(b.draft, editingProfile = true) }
            Contact(b.draft)
        }
        Screen.Details -> {
            b.people.forEach { person ->
                Panel {
                    Line {
                        Title(person.label, 18)
                        SavedMenu(b, person)
                    }
                    Form(person)
                }
            }
            Contact(b.contact)
        }
        Screen.Payment -> CardScreen(b)
        Screen.Review -> Review(b)
        Screen.Confirmed -> {
            Column(
                Modifier.fillMaxWidth().padding(top = 56.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Icon(Icons.Default.CheckCircle, null, Modifier.size(80.dp), Accent)
                Title(if (b.ticketConfirmed) "You're booked" else "Payment received")
                if (b.reference.isNotBlank()) {
                    Row(
                        Modifier.background(Paper, CircleShape).padding(16.dp, 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Reference", color = Dim)
                        Title(b.reference, 15)
                    }
                }
                Text(
                    if (b.ticketConfirmed) "Your e-ticket is on its way to ${b.contact["email"]}."
                    else
                        "The bank confirmed payment. Check your email or contact Maldivian for your ticket before booking again.",
                    textAlign = TextAlign.Center,
                    color = Dim,
                )
            }
        }
        else -> Unit
    }
}

@Composable
private fun Review(b: Booking) {
    Title("Review your trip")
    Panel {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Flight,
                null,
                Modifier.size(34.dp).background(Wash, CircleShape).padding(8.dp).rotate(90f),
                Accent,
            )
            Title("Maldivian", 16)
        }
        Line {
            Column(Modifier.weight(1f)) {
                Title(b.from, 24)
                Text(b.airports[b.from].orEmpty(), color = Dim, fontSize = 13.sp, maxLines = 1)
            }
            Icon(Icons.Default.Flight, null, Modifier.rotate(90f), Dim)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Title(b.to, 24)
                Text(b.airports[b.to].orEmpty(), color = Dim, fontSize = 13.sp, maxLines = 1)
            }
        }
        HorizontalDivider()
        Line {
            Text("Total", color = Dim)
            Text(
                b.selected.price,
                Modifier.background(Ink, CircleShape).padding(14.dp, 8.dp),
                color = Paper,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (b.reference.isNotBlank())
            Line {
                Text("Reference", color = Dim, fontSize = 13.sp)
                Text(
                    b.reference,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
    }
    Panel {
        Title("Passengers", 18)
        b.people.forEach {
            Line {
                Text("${it["TITLE"]} ${it.name}")
                Text(it.label, color = Dim)
            }
        }
    }
    Panel {
        Line {
            Text("Remember my details", Modifier.weight(1f))
            Switch(b.rememberMe, { b.rememberMe = it })
        }
        Line {
            Text("I accept the Terms & Conditions", Modifier.weight(1f))
            Switch(b.accepted, { b.accepted = it })
        }
    }
    Text(
        "Next you pay by card, here in Niyami. Continuing holds the seats, which can't be undone.",
        Modifier.background(Wash, Round).padding(14.dp),
        Accent,
    )
}

@Composable
fun BookingFooter(b: Booking) {
    var confirm by remember { mutableStateOf(false) }
    if (
        b.screen !in
            setOf(Screen.Edit, Screen.Details, Screen.Review, Screen.Payment, Screen.Confirmed)
    )
        return
    Box(Modifier.fillMaxWidth().background(Paper.copy(alpha = .95f)).padding(20.dp, 12.dp)) {
        when (b.screen) {
            Screen.Edit ->
                HomeButton("Save", enabled = b.draft.canSave) {
                    b.runStep("Saving…") {
                        b.store.update(b.draft)
                        b.screen = Screen.Saved
                    }
                }
            Screen.Details ->
                Action(
                    "Continue to review",
                    b.people.all { it.valid } && b.contact.contactValid(),
                ) {
                    b.submit()
                }
            Screen.Payment ->
                NiyamiTheme {
                    val paying = b.busy.isNotEmpty()
                    if (b.paymentSent && !paying) BeaconButton("Check payment", b::checkPayment)
                    else
                        BeaconButton(
                            "Pay ${b.bank?.total.orEmpty()}",
                            b::pay,
                            enabled = b.card.isValid,
                            busy = paying,
                            icon = Icons.Default.CreditCard,
                        )
                }
            Screen.Confirmed -> Action("Done") { b.back() }
            Screen.Review ->
                Action("Continue to payment", b.accepted && !b.committed) { confirm = true }
            else -> Unit
        }
    }
    if (confirm)
        HomeDialog(
            "Continue to payment?", "Your seats are held, and you pay by card on the next page.",
            listOf(DialogAction("Continue to payment") {
                confirm = false
                b.checkout()
            }),
            onCancel = { confirm = false },
        )
}
