package me.yazak.niyami.support

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** A scrolling column of [FormSection]s. */
@Composable
fun Form(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Theme.gutter, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        content = content,
    )
}

@Composable
fun FormSection(
    title: String? = null,
    footer: String? = null,
    action: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).padding(start = 16.dp), Theme.inkDim, style = Theme.caption)
                action()
            }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Theme.surface),
            content = content,
        )
        if (footer != null) {
            Text(footer, Modifier.padding(horizontal = 16.dp), Theme.inkDim, style = Theme.caption)
        }
    }
}

@Composable
fun RowDivider() = HorizontalDivider(Modifier.padding(start = 16.dp), color = Theme.line)

@Composable
private fun FormRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun ValueRow(label: String, value: String) = FormRow {
    Text(label, style = Theme.body, color = Theme.inkDim)
    Text(value, Modifier.weight(1f), style = Theme.body, textAlign = TextAlign.End)
}

/** Leads to another page. */
@Composable
fun LinkRow(label: String, onClick: () -> Unit) = FormRow(Modifier.clickable(role = Role.Button, onClick = onClick)) {
    Text(label, Modifier.weight(1f), style = Theme.body)
    Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = Theme.inkDim)
}

@Composable
fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    FormRow(Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange)) {
        Text(label, Modifier.weight(1f), style = Theme.body)
        Switch(checked, onCheckedChange = null)
    }

/** What a form row that opens something says. */
@Composable
private fun OpensRow(label: String, value: String?, enabled: Boolean, onClick: () -> Unit) = FormRow(Modifier.clickable(enabled, role = Role.DropdownList, onClick = onClick)) {
    Text(label, style = Theme.body, color = HomeStyle.ink)
    Text(value ?: "Select", Modifier.weight(1f), style = Theme.body, color = HomeStyle.dim, textAlign = TextAlign.End)
    Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp), tint = HomeStyle.dim)
}

/** One choice from [options], each a value and the name shown for it. */
@Composable
fun <T> PickerRow(
    label: String,
    selected: T,
    options: List<Pair<T & Any, String>>,
    enabled: Boolean = true,
    onSelect: (T & Any) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    OpensRow(label, options.firstOrNull { it.first == selected }?.second, enabled) { open = true }
    if (open) HomeSheet(label, { open = false }) {
        ChoiceList(options.map { (value, name) -> Choice(value, name) }, isSelected = { it == selected }) {
            open = false
            onSelect(it)
        }
    }
}

private val shownDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

/** A date between [earliest] and [latest], both included. */
@Composable
fun DateRow(
    label: String,
    date: LocalDate?,
    earliest: LocalDate = LocalDate.of(1900, 1, 1),
    latest: LocalDate = LocalDate.of(2100, 12, 31),
    enabled: Boolean = true,
    onChange: (LocalDate) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    OpensRow(label, date?.format(shownDate), enabled) { open = true }
    if (open) WheelDateSheet(label, "Done", date ?: LocalDate.now().coerceIn(earliest, latest), earliest, latest, { open = false }, onChange)
}

/**
 * A text row. [hint] explains what is wrong, and is only passed while something is; [help]
 * shows otherwise.
 */
@Composable
fun TextRow(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    autofill: ContentType? = null,
    enabled: Boolean = true,
    help: String? = null,
    format: VisualTransformation = VisualTransformation.None,
    prefix: String? = null,
    /** What the keyboard's own button does on the last row. */
    onDone: (() -> Unit)? = null,
) {
    TextField(
        value, onChange,
        modifier.fillMaxWidth().padding(bottom = if (hint ?: help == null) 0.dp else 10.dp)
            .semantics { if (autofill != null) contentType = autofill },
        enabled = enabled,
        label = { Text(label) },
        prefix = prefix?.let { { Text(it) } },
        singleLine = true,
        visualTransformation = format,
        keyboardActions = if (onDone == null) KeyboardActions.Default else KeyboardActions(onDone = { onDone() }),
        isError = hint != null,
        supportingText = (hint ?: help)?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(
            capitalization = capitalization,
            // Names, codes and numbers: a "correction" would only break them.
            autoCorrectEnabled = false,
            keyboardType = keyboard,
            imeAction = if (onDone == null) ImeAction.Unspecified else ImeAction.Done,
        ),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            errorContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent,
        ),
    )
}

/** A two-letter country code. */
@Composable
fun CountryRow(label: String, value: String, valid: Boolean, onChange: (String) -> Unit) = TextRow(
    label, value, { onChange(it.uppercase(java.util.Locale.ROOT)) },
    hint = "2-letter country code, e.g. MV.".takeIf { value.isNotEmpty() && !valid },
    capitalization = KeyboardCapitalization.Characters,
)
