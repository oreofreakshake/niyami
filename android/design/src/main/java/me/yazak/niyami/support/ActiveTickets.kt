package me.yazak.niyami.support

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/** What an active ticket shows: what it is for, how long it can be used, and where it goes. */
class ActiveTicket(
    val id: String,
    val title: String,
    val validity: String,
    val codes: Pair<String, String>,
    val names: Pair<String, String>,
    val icon: Painter,
    /** The price, or its number when that isn't known. */
    val foot: String,
    val turn: Float = 0f,
    val hasCode: Boolean = false,
    val onOpen: () -> Unit,
)

/** The tickets of every service, from whoever knows them all. Without it a page shows its own. */
val LocalActiveTickets = staticCompositionLocalOf<(@Composable (Modifier) -> Unit)?> { null }

/** How much of each ticket behind sticks out. */
private val EDGE = 9.dp

/** The tickets that can still be used, as a stack with the soonest on top. Swiping takes the top one off. */
@Composable
fun ActiveTickets(tickets: List<ActiveTicket>, modifier: Modifier = Modifier, onSeeAll: (() -> Unit)? = null) =
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Active tickets", Modifier.weight(1f).semantics { heading() }, style = Theme.sans(17, FontWeight.SemiBold), color = HomeStyle.ink)
            if (onSeeAll != null) Text(
                "See all",
                Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onSeeAll).padding(horizontal = 8.dp, vertical = 7.dp),
                HomeStyle.dim, style = Theme.sans(14, FontWeight.Normal),
            )
        }
        if (tickets.isEmpty()) {
            Box(Modifier.fillMaxWidth().homeBox().padding(vertical = 22.dp), Alignment.Center) {
                Text("Tickets you buy show up here.", style = Theme.sans(14, FontWeight.Normal), color = HomeStyle.dim)
            }
            return@Column
        }
        val behind = EDGE * minOf(tickets.size - 1, 2)
        val pages = rememberPagerState { tickets.size }
        HorizontalPager(
            pages, Modifier.fillMaxWidth(), PaddingValues(end = behind),
            beyondViewportPageCount = 2, userScrollEnabled = tickets.size > 1, key = { tickets[it].id },
        ) { at ->
            Box(
                Modifier.zIndex(-at.toFloat()).graphicsLayer {
                    // Those still to come wait behind the top one.
                    val depth = (at - pages.currentPage - pages.currentPageOffsetFraction).coerceAtLeast(0f)
                    val small = 1 - .07f * minOf(depth, 3f)
                    scaleX = small
                    scaleY = small
                    transformOrigin = TransformOrigin(1f, .5f)
                    translationX = EDGE.toPx() * minOf(depth, 2f) - size.width * depth
                    alpha = if (depth > 2.5f) 0f else 1f
                },
            ) { ActiveTicketCard(tickets[at]) }
        }
    }

@Composable
private fun ActiveTicketCard(ticket: ActiveTicket) = Column(
    Modifier.fillMaxWidth().shadow(3.dp, RoundedCornerShape(20.dp), ambientColor = HomeStyle.dim, spotColor = HomeStyle.dim)
        .background(HomeStyle.page, RoundedCornerShape(20.dp)).border(1.dp, HomeStyle.line, RoundedCornerShape(20.dp))
        .clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = ticket.onOpen)
        .clearAndSetSemantics {
            contentDescription = "${ticket.title}, ${ticket.names.first.ifEmpty { ticket.codes.first }} to ${ticket.names.second.ifEmpty { ticket.codes.second }}, ${ticket.validity}"
            onClick { ticket.onOpen(); true }
        }
        .padding(16.dp),
    Arrangement.spacedBy(12.dp),
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(ticket.title, Modifier.weight(1f), style = Theme.sans(15, FontWeight.Medium), color = HomeStyle.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(ticket.validity, Modifier.background(HomeStyle.wash, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp), HomeStyle.ink, style = Theme.sans(12, FontWeight.Medium), maxLines = 1)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
        End(ticket.codes.first, ticket.names.first, Alignment.Start)
        Box(Modifier.weight(1f).padding(bottom = 16.dp), Alignment.BottomCenter) {
            Canvas(Modifier.fillMaxWidth().height(16.dp)) {
                val hop = Path().apply {
                    moveTo(0f, size.height)
                    quadraticTo(size.width / 2, -size.height, size.width, size.height)
                }
                drawPath(hop, HomeStyle.dim.copy(alpha = .7f), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
            }
            Icon(ticket.icon, null, Modifier.offset(y = 10.dp).size(18.dp).rotate(ticket.turn), tint = HomeStyle.dim)
        }
        End(ticket.codes.second, ticket.names.second, Alignment.End)
    }
    HorizontalDivider(color = HomeStyle.line)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(ticket.foot, Modifier.weight(1f), style = Theme.sans(17, FontWeight.SemiBold), color = HomeStyle.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (ticket.hasCode) Row(
            Modifier.height(34.dp).border(1.dp, HomeStyle.sky, CircleShape).padding(horizontal = 12.dp),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.QrCode2, null, Modifier.size(16.dp), tint = HomeStyle.sky)
            Text("QR code", style = Theme.sans(13, FontWeight.Medium), color = HomeStyle.sky)
        }
        Box(Modifier.size(34.dp).background(HomeStyle.ink, CircleShape), Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(16.dp), tint = HomeStyle.page)
        }
    }
}

@Composable
private fun End(code: String, name: String, side: Alignment.Horizontal) = Column(verticalArrangement = Arrangement.spacedBy(2.dp), horizontalAlignment = side) {
    Text(code, style = Theme.sans(22, FontWeight.Medium), color = HomeStyle.ink, maxLines = 1)
    Text(name.ifEmpty { " " }, style = Theme.sans(12, FontWeight.Normal), color = HomeStyle.dim, maxLines = 1)
}
