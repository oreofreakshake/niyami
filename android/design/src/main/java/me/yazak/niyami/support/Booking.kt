package me.yazak.niyami.support

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// What a trip is chosen with, the same for flights, buses and ferries.

/** The services on top of every page: an icon for each, and a blue pill that slides to the chosen one. */
@Composable
fun ServiceSwitch(items: List<Pair<Painter, String>>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) = BoxWithConstraints(
    modifier.morph("services").fillMaxWidth().height(50.dp).background(HomeStyle.wash, CircleShape).selectableGroup(),
) {
    val width = (maxWidth - 8.dp) / items.size
    val at by animateDpAsState(width * selected, spring(.9f, Spring.StiffnessMediumLow), label = "pill")
    Box(Modifier.offset(x = at + 4.dp).padding(vertical = 4.dp).morph("pill").width(width).fillMaxHeight().background(HomeStyle.sky, CircleShape))
    Row(Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
        items.forEachIndexed { index, (icon, name) ->
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(CircleShape).selectable(index == selected, role = Role.Tab) { onSelect(index) }.semantics { contentDescription = name },
                Alignment.Center,
            ) { Icon(icon, null, Modifier.size(22.dp), tint = if (index == selected) Color.White else HomeStyle.ink) }
        }
    }
}

/** Letters that shrink rather than being cut off. */
private fun fit(size: Int) = TextAutoSize.StepBased((size * .7f).sp, size.sp, .5.sp)

/** Where a trip starts or ends: a [code] of three characters, and a [name] for places that few know by a code. */
class TripEnd(
    val label: String,
    val code: String?,
    val name: String? = null,
    /** False only says the name to screen readers. */
    val showsName: Boolean = true,
    val onClick: () -> Unit,
) {
    internal val shownName get() = name?.takeIf { showsName }
}

/** From and to side by side, with a button to swap them where they meet. */
@Composable
fun RoutePicker(from: TripEnd, to: TripEnd, swap: String, canSwap: Boolean = true, onSwap: () -> Unit) = Box(Modifier.fillMaxWidth(), Alignment.Center) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(HomeStyle.gap)) {
        End(from, Alignment.Start, Modifier.weight(1f))
        End(to, Alignment.End, Modifier.weight(1f))
    }
    Box(
        Modifier.morph("swap").size(42.dp).clip(CircleShape).background(HomeStyle.page).border(1.dp, HomeStyle.line, CircleShape)
            .clickable(canSwap, role = Role.Button, onClick = onSwap).semantics { contentDescription = swap },
        Alignment.Center,
    ) { Icon(Icons.Default.SwapHoriz, null, Modifier.size(20.dp).rotate(-35f), tint = if (canSwap) HomeStyle.ink else HomeStyle.dim) }
}

@Composable
private fun End(end: TripEnd, side: Alignment.Horizontal, modifier: Modifier) = Column(
    modifier.morph("end $side").fillMaxHeight().homeBox(end.onClick)
        // Read as one word, with the name for the code.
        .semantics(mergeDescendants = true) { if (end.shownName == null && end.name != null) contentDescription = end.name },
    Arrangement.spacedBy(5.dp),
    side,
) {
    Text(end.label, style = Theme.sans(14, FontWeight.Normal), color = HomeStyle.dim)
    Text(end.code?.uppercase() ?: "–––", style = Theme.sans(24, FontWeight.SemiBold), color = if (end.code == null) Theme.inkFaint else HomeStyle.ink, maxLines = 1, autoSize = fit(24))
    end.shownName?.let { Text(it, style = Theme.sans(12, FontWeight.Normal), color = HomeStyle.dim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** Two or fewer [HomeField]s side by side, both as tall as the tallest. */
@Composable
fun FieldRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(HomeStyle.gap), content = content)

/** One way or return. Its arrows turn around. */
@Composable
fun RowScope.TripField(label: String, round: Boolean, oneWay: String, both: String, onClick: () -> Unit) {
    val turn by animateFloatAsState(if (round) 180f else 0f, spring(.72f, Spring.StiffnessMediumLow), label = "turn")
    HomeField(label, rememberVectorPainter(Icons.Default.SwapHoriz), if (round) both else oneWay, turn, onClick = onClick)
}

/** A ticket as a boarding pass, with holes where it tears. Without [onClick] it is only shown. */
@Composable
fun WalletCard(
    title: String,
    state: String,
    icon: Painter,
    names: Pair<String, String>,
    details: Pair<String, String>,
    first: Pair<String, String>,
    last: Pair<String, String>,
    modifier: Modifier = Modifier,
    /** What is behind it, which shows through the holes. */
    behind: Color = HomeStyle.page,
    turn: Float = 0f,
    onClick: (() -> Unit)? = null,
) = Column(
    modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(24.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF46BAF9), Color(0xFF1287D3))))
        .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)),
) {
    val quiet = Color.White.copy(alpha = .8f)
    Column(Modifier.padding(18.dp), Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp).rotate(turn), tint = Color.White)
            Text(title, Modifier.padding(horizontal = 6.dp).weight(1f), Color.White, style = Theme.sans(13, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                state,
                Modifier.background(Color.White.copy(alpha = .22f), CircleShape).padding(horizontal = 9.dp, vertical = 4.dp),
                Color.White, style = Theme.sans(9, FontWeight.Bold).copy(letterSpacing = .5.sp), maxLines = 1,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            WalletText(names.first, details.first, quiet, Alignment.Start)
            Box(Modifier.padding(horizontal = 10.dp).width(58.dp), Alignment.Center) {
                Dashes(Color.White.copy(alpha = .45f), Modifier.fillMaxWidth())
                Icon(icon, null, Modifier.size(18.dp).rotate(turn), tint = Color.White)
            }
            WalletText(names.second, details.second, quiet, Alignment.End)
        }
    }
    Box(Modifier.fillMaxWidth().height(18.dp), Alignment.Center) {
        Dashes(Color.White.copy(alpha = .5f), Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        Box(Modifier.align(Alignment.CenterStart).offset(x = (-9).dp).size(18.dp).background(behind, CircleShape))
        Box(Modifier.align(Alignment.CenterEnd).offset(x = 9.dp).size(18.dp).background(behind, CircleShape))
    }
    Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
        for ((field, side) in listOf(first to Alignment.Start, last to Alignment.End)) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp), side) {
                Text(field.first, style = Theme.sans(10, FontWeight.Medium), color = quiet)
                Text(field.second, style = Theme.sans(13, FontWeight.SemiBold), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun RowScope.WalletText(name: String, detail: String, quiet: Color, side: Alignment.Horizontal) =
    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp), side) {
        Text(name, style = Theme.heading(30), color = Color.White, maxLines = 1, autoSize = fit(30))
        if (detail.isNotEmpty()) Text(detail, style = Theme.sans(11, FontWeight.Medium), color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

@Composable
internal fun Dashes(color: Color, modifier: Modifier) = Canvas(modifier.height(1.5.dp)) {
    drawLine(
        color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), size.height,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
    )
}
