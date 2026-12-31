package me.yazak.niyami

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.LocalTaxi
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.yazak.niyami.support.HomeStyle
import me.yazak.niyami.support.Theme

/**
 * What's new in the app, for the inbox. Add to the top when something ships that people would
 * notice, with the next number: that is what puts the badge on the tab.
 */
internal class Change(val id: Int, val date: String, val title: String, val icon: ImageVector, vararg val points: String)

internal val CHANGES = listOf(
    Change(
        5, "31 Dec 2026", "Taxis", Icons.Default.LocalTaxi,
        "Order a Malé Taxi in Malé, Hulhumalé and at the airport, and follow it on the map.",
        "Pay for it by card in the app, or from your taxi wallet.",
    ),
    Change(
        4, "31 Dec 2026", "A fresh look", Icons.Default.AutoAwesome,
        "A new home screen, and new menus and messages to match.",
        "A new bar at the bottom, with an Inbox for news like this.",
    ),
    Change(
        3, "31 Dec 2026", "Your tickets, in the app", Icons.Outlined.ConfirmationNumber,
        "Bus and ferry tickets stay here with their QR codes.",
        "Activity lists your trips and payments.",
        "Pay for Maldivian flights by card without leaving the app.",
    ),
    Change(
        2, "30 Dec 2026", "Buses and ferries", Icons.Default.DirectionsBus,
        "Find RTL buses and ferries between islands and stops, starting near you.",
        "Pull the page down for the map, and follow a bus as it moves.",
        "Buy your ticket by card.",
    ),
    Change(1, "29 Dec 2026", "Flights", Icons.Default.Flight, "Search Maldivian flights and book them here."),
)

/** Remembers the last news that was read. */
internal class News(context: Context) {
    private val kept = context.getSharedPreferences("inbox", Context.MODE_PRIVATE)
    var seen by mutableIntStateOf(kept.getInt(SEEN, 0))
        private set
    val unread get() = CHANGES.count { it.id > seen }

    fun read() {
        seen = CHANGES.first().id
        kept.edit().putInt(SEEN, seen).apply()
    }

    private companion object {
        const val SEEN = "changeLogSeen"
    }
}

/** News about the app, latest first. Opening it counts as reading it. */
@Composable
internal fun Inbox(news: News) {
    // What was new when it was opened keeps its dot until it is left.
    val before = remember { news.seen }
    LaunchedEffect(news) { news.read() }
    HomePage("Inbox") {
        Column { for (change in CHANGES) ChangeRow(change, change.id > before) }
    }
}

@Composable
private fun ChangeRow(change: Change, isNew: Boolean) = Column(Modifier.semantics(mergeDescendants = true) {}) {
    HorizontalDivider(color = HomeStyle.line)
    Row(Modifier.padding(vertical = 18.dp), Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(46.dp).background(HomeStyle.wash, RoundedCornerShape(14.dp)), Alignment.Center) {
            Icon(change.icon, null, Modifier.size(22.dp), tint = HomeStyle.sky)
        }
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(change.title, style = Theme.sans(16, FontWeight.SemiBold), color = HomeStyle.ink)
                    if (isNew) Box(Modifier.size(8.dp).background(HomeStyle.sky, CircleShape).semantics { contentDescription = "New" })
                }
                Text(change.date, style = Theme.sans(13, FontWeight.Normal), color = HomeStyle.dim)
            }
            for (point in change.points) Text(point, style = Theme.sans(14, FontWeight.Normal).copy(lineHeight = 20.sp), color = HomeStyle.ink.copy(alpha = .8f))
        }
    }
}
