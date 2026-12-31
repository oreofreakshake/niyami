package me.yazak.niyami.support

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** The parts of the app that every service shares. */
enum class NavTab(val title: String, internal val icon: ImageVector, internal val chosen: ImageVector) {
    HOME("Home", Icons.Outlined.Home, Icons.Filled.Home),
    ACTIVITY("Activity", Icons.AutoMirrored.Outlined.ListAlt, Icons.AutoMirrored.Filled.ListAlt),
    INBOX("Inbox", Icons.Outlined.Inbox, Icons.Filled.Inbox),
    ACCOUNT("Account", Icons.Outlined.Person, Icons.Filled.Person),
}

/** How much of the foot of a page the [BottomBar] lies over, above Android's own bar. */
val BOTTOM_BAR = 56.dp

/** The tabs across the foot of the screen. Only pictures show, and [news] is a count on the inbox. */
@Composable
fun BottomBar(selected: NavTab, modifier: Modifier = Modifier, news: Int = 0, onSelect: (NavTab) -> Unit) = Column(modifier.fillMaxWidth().background(HomeStyle.page)) {
    HorizontalDivider(color = HomeStyle.line)
    Row(Modifier.navigationBarsPadding().fillMaxWidth().height(BOTTOM_BAR).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
        for (tab in NavTab.entries) {
            val active = tab == selected
            val count = if (tab == NavTab.INBOX) news else 0
            Box(
                Modifier.weight(1f).fillMaxHeight().selectable(active, role = Role.Tab) { onSelect(tab) }
                    .semantics { contentDescription = if (count > 0) "${tab.title}, $count new" else tab.title },
                Alignment.Center,
            ) {
                BadgedBox({ if (count > 0) Badge(containerColor = HomeStyle.bad, contentColor = Color.White) { Text("$count") } }) {
                    Icon(if (active) tab.chosen else tab.icon, null, Modifier.size(26.dp), tint = if (active) HomeStyle.sky else HomeStyle.dim)
                }
            }
        }
    }
}
