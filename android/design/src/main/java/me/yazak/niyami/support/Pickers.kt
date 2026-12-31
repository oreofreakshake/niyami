package me.yazak.niyami.support

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle as NameStyle
import java.time.temporal.WeekFields
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/** A number with a minus and a plus. */
@Composable
fun CountRow(
    label: String,
    value: Int,
    range: IntRange,
    modifier: Modifier = Modifier,
    help: String? = null,
    enabled: Boolean = true,
    onChange: (Int) -> Unit,
) = Row(
    modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { stateDescription = "$value" },
    Arrangement.spacedBy(4.dp),
    Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(label, style = Theme.body, color = HomeStyle.ink)
        if (help != null) Text(help, style = Theme.caption, color = HomeStyle.dim)
    }
    RoundButton(Icons.Default.Remove, "Remove $label", enabled && value > range.first) { onChange(value - 1) }
    Text("$value", Modifier.widthIn(min = 30.dp), style = Theme.sans(17, FontWeight.SemiBold), color = HomeStyle.ink, textAlign = TextAlign.Center)
    RoundButton(Icons.Default.Add, "Add $label", enabled && value < range.last) { onChange(value + 1) }
}

private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy")
private val FULL_DAY = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)

/** A calendar for one day between [earliest] and [latest], both included. Only [done] takes it. */
@Composable
fun DateSheet(
    title: String,
    done: String,
    date: LocalDate,
    earliest: LocalDate,
    latest: LocalDate = LocalDate.of(2100, 12, 31),
    onClose: () -> Unit,
    onChange: (LocalDate) -> Unit,
) = HomeSheet(title, onClose) {
    var picked by remember { mutableStateOf(date.coerceIn(earliest, latest)) }
    var month by remember { mutableStateOf(YearMonth.from(picked)) }
    val today = remember { LocalDate.now() }
    val locale = LocalConfiguration.current.locales[0]
    val first = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(month.format(MONTH), Modifier.weight(1f), style = Theme.sans(16, FontWeight.SemiBold), color = HomeStyle.ink)
            RoundButton(Icons.Default.ChevronLeft, "Previous month", month > YearMonth.from(earliest)) { month = month.minusMonths(1) }
            RoundButton(Icons.Default.ChevronRight, "Next month", month < YearMonth.from(latest)) { month = month.plusMonths(1) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.clearAndSetSemantics {}) {
                for (at in 0..6) Text(
                    first.plus(at.toLong()).getDisplayName(NameStyle.NARROW_STANDALONE, locale),
                    Modifier.weight(1f), HomeStyle.dim, style = Theme.sans(12, FontWeight.Medium), textAlign = TextAlign.Center,
                )
            }
            val blanks = (month.atDay(1).dayOfWeek.value - first.value + 7) % 7
            // Always six weeks, so that the sheet keeps its height from month to month.
            for (week in 0..5) Row {
                for (at in 0..6) {
                    val number = week * 7 + at - blanks + 1
                    val day = if (number in 1..month.lengthOfMonth()) month.atDay(number) else null
                    Box(Modifier.weight(1f).height(40.dp), Alignment.Center) {
                        if (day != null) Day(day, day == picked, day == today, day in earliest..latest) { picked = day }
                    }
                }
            }
        }
    }
    HomeButton(done) {
        onChange(picked)
        onClose()
    }
}

@Composable
private fun Day(day: LocalDate, isOn: Boolean, isToday: Boolean, can: Boolean, onPick: () -> Unit) = Box(
    Modifier.size(40.dp).clip(CircleShape).background(if (isOn) HomeStyle.sky else Color.Transparent)
        .selectable(isOn, enabled = can, role = Role.Button, onClick = onPick).semantics { contentDescription = day.format(FULL_DAY) },
    Alignment.Center,
) {
    Text(
        "${day.dayOfMonth}",
        Modifier.clearAndSetSemantics {},
        color = if (isOn) Color.White else if (!can) HomeStyle.dim.copy(alpha = .5f) else if (isToday) HomeStyle.sky else HomeStyle.ink,
        style = Theme.sans(15, if (isOn || isToday) FontWeight.Bold else FontWeight.Medium),
    )
}

/** A day that can be years away, like a birthday, on three wheels. */
@Composable
fun WheelDateSheet(title: String, done: String, date: LocalDate, earliest: LocalDate, latest: LocalDate, onClose: () -> Unit, onChange: (LocalDate) -> Unit) =
    HomeSheet(title, onClose) {
        val locale = LocalConfiguration.current.locales[0]
        var picked by remember { mutableStateOf(date.coerceIn(earliest, latest)) }
        fun set(year: Int = picked.year, month: Int = picked.monthValue, day: Int = picked.dayOfMonth) {
            val inMonth = YearMonth.of(year, month)
            picked = inMonth.atDay(day.coerceAtMost(inMonth.lengthOfMonth())).coerceIn(earliest, latest)
        }
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().height(ROW).background(HomeStyle.wash, RoundedCornerShape(12.dp)))
            Row(Modifier.fillMaxWidth()) {
                Wheel("Day", 1..YearMonth.from(picked).lengthOfMonth(), picked.dayOfMonth, 1f, { "$it" }) { set(day = it) }
                Wheel("Month", 1..12, picked.monthValue, 1.6f, { java.time.Month.of(it).getDisplayName(NameStyle.FULL, locale) }) { set(month = it) }
                Wheel("Year", earliest.year..latest.year, picked.year, 1.2f, { "$it" }) { set(year = it) }
            }
        }
        HomeButton(done) {
            onChange(picked)
            onClose()
        }
    }

private val ROW = 38.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.Wheel(label: String, range: IntRange, value: Int, share: Float, text: (Int) -> String, onChange: (Int) -> Unit) {
    val state = rememberLazyListState((value - range.first).coerceAtLeast(0))
    val latest by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(value)
    LaunchedEffect(state, range) {
        snapshotFlow { if (state.isScrollInProgress) null else state.firstVisibleItemIndex }.distinctUntilChanged().filter { it != null }.collect { at ->
            val chosen = range.first + (at ?: 0)
            if (chosen in range && chosen != current) latest(chosen)
        }
    }
    // A date that isn't possible is moved to the closest that is.
    LaunchedEffect(value, range) { if (!state.isScrollInProgress && state.firstVisibleItemIndex != value - range.first) state.animateScrollToItem((value - range.first).coerceAtLeast(0)) }
    LazyColumn(
        Modifier.weight(share).height(ROW * 5).semantics {
            contentDescription = label
            stateDescription = text(current)
            progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(), range.first.toFloat()..range.last.toFloat(), (range.last - range.first - 1).coerceAtLeast(0))
            setProgress { wanted -> wanted.roundToInt().takeIf { it in range && it != current }?.let { latest(it); true } ?: false }
        },
        state,
        PaddingValues(vertical = ROW * 2),
        flingBehavior = rememberSnapFlingBehavior(state),
    ) {
        items(range.count()) { at ->
            val item = range.first + at
            Box(Modifier.fillMaxWidth().height(ROW).clearAndSetSemantics {}, Alignment.Center) {
                Text(text(item), color = if (item == value) HomeStyle.ink else HomeStyle.dim.copy(alpha = .6f), style = Theme.sans(17, if (item == value) FontWeight.SemiBold else FontWeight.Normal), maxLines = 1)
            }
        }
    }
}

/** An airport, island or stop to choose. */
class PlaceOption(val id: String, val code: String, val name: String, val detail: String? = null)

/** Places by code and name, with a search box on top. For a sheet that is full. */
@Composable
fun ColumnScope.PlaceList(
    options: List<PlaceOption>,
    selected: String?,
    search: String = "Search",
    nothing: String = "Nothing matches.",
    find: (String, PlaceOption) -> Boolean = { typed, it -> it.name.contains(typed, true) || it.code.contains(typed, true) },
    onPick: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(query, options) { query.trim().let { typed -> if (typed.isEmpty()) options else options.filter { find(typed, it) } } }
    HomeSearch(query, { query = it }, search)
    val state = rememberLazyListState((options.indexOfFirst { it.id == selected } - 3).coerceAtLeast(0))
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state, PaddingValues(start = Theme.gutter, end = Theme.gutter, top = 6.dp, bottom = 24.dp)) {
        items(shown, key = { it.id }) { place ->
            val isOn = place.id == selected
            PlaceRow(place.name, place.detail, isOn, onClick = { onPick(place.id) }) {
                Text(place.code, color = it, style = Theme.heading(14), maxLines = 1, softWrap = false)
            }
        }
        if (shown.isEmpty()) item { Text(nothing, Modifier.fillMaxWidth().padding(top = 28.dp), HomeStyle.dim, style = Theme.sans(14, FontWeight.Normal), textAlign = TextAlign.Center) }
    }
}

/** The search box on top of a list of places. */
@Composable
fun HomeSearch(query: String, onChange: (String) -> Unit, label: String) = BasicTextField(
    query, onChange,
    Modifier.fillMaxWidth().padding(horizontal = Theme.gutter).semantics { contentDescription = label },
    singleLine = true,
    textStyle = Theme.sans(15, FontWeight.Normal).copy(color = HomeStyle.ink),
    cursorBrush = SolidColor(HomeStyle.sky),
    decorationBox = { field ->
        Row(Modifier.fillMaxWidth().homeBox(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(Icons.Default.Search, null, Modifier.size(20.dp), tint = HomeStyle.dim)
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(label, style = Theme.sans(15, FontWeight.Normal), color = HomeStyle.dim)
                field()
            }
            if (query.isNotEmpty()) IconButton({ onChange("") }, Modifier.size(20.dp)) { Icon(Icons.Default.Cancel, "Clear", tint = HomeStyle.dim) }
        }
    },
)

/** A place in a list, with a [sign] such as its code in front. The sign is given its colour. */
@Composable
fun PlaceRow(name: String, detail: String? = null, isOn: Boolean = false, enabled: Boolean = true, onClick: () -> Unit, sign: @Composable (Color) -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(isOn, enabled, role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp, 40.dp).background(if (isOn) HomeStyle.sky else HomeStyle.wash, RoundedCornerShape(12.dp)), Alignment.Center) {
            sign(if (isOn) Color.White else HomeStyle.ink)
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = Theme.sans(15, FontWeight.Medium), color = HomeStyle.ink)
            detail?.let { Text(it, style = Theme.sans(13, FontWeight.Normal), color = HomeStyle.dim) }
        }
        if (isOn) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = HomeStyle.sky)
    }
    HorizontalDivider(color = HomeStyle.line)
}
