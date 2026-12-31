package me.yazak.niyami.rtl

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.LocalTaxi
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.yazak.niyami.support.ServiceSwitch
import me.yazak.niyami.support.Theme

/** What the app books. Buses and ferries are both RTL's. */
enum class ServiceTab { FLIGHTS, RTL, TAXI }

/** Every service, at the same place at the top of each page. */
@Composable
fun ServiceBar(selected: ServiceTab, modifier: Modifier = Modifier, onSelect: (ServiceTab) -> Unit) = ServiceSwitch(
    listOf(
        rememberVectorPainter(Icons.Default.Flight) to stringResource(R.string.flights),
        painterResource(R.drawable.ic_bus) to stringResource(R.string.rtl_short),
        rememberVectorPainter(Icons.Default.LocalTaxi) to stringResource(R.string.taxi),
    ),
    selected.ordinal,
    modifier.padding(start = Theme.gutter, end = Theme.gutter, top = 8.dp, bottom = 4.dp),
) { onSelect(ServiceTab.entries[it]) }
