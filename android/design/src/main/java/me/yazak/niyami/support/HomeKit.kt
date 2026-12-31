package me.yazak.niyami.support

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * The home pages' look, shared by flights, RTL and taxis: a white page, thin outlined boxes, sky
 * blue for what is chosen and black for the main action. It follows `HomeKit.swift` on iOS.
 */
object HomeStyle {
    val page = Color.White
    val ink = Color(0xFF111A2C)
    val dim = Color(0xFF7F8590)
    val line = Color(0xFFE3E6EA)
    val sky = Color(0xFF1DA5F2)
    val wash = Color(0xFFEDF7FE)
    val bad = Color(0xFFC0392B)
    val gap = 12.dp
}

private val BoxShape = RoundedCornerShape(14.dp)

/** Material's own parts, such as switches and radio buttons, in the home style. */
@Composable
fun HomeTheme(content: @Composable () -> Unit) = MaterialTheme(
    MaterialTheme.colorScheme.copy(
        primary = HomeStyle.sky, onPrimary = Color.White, primaryContainer = HomeStyle.wash, onPrimaryContainer = HomeStyle.ink,
        secondaryContainer = HomeStyle.wash, onSecondaryContainer = HomeStyle.ink,
        surface = HomeStyle.page, onSurface = HomeStyle.ink, onSurfaceVariant = HomeStyle.dim, outline = HomeStyle.line, outlineVariant = HomeStyle.line,
        error = HomeStyle.bad,
    ),
    typography = NiyamiTypography,
) { CompositionLocalProvider(LocalContentColor provides HomeStyle.ink, content = content) }

/** A thin rounded outline. */
fun Modifier.homeFrame() = clip(BoxShape).background(HomeStyle.page).border(1.dp, HomeStyle.line, BoxShape)

/** A thin rounded outline around one thing that can be chosen. */
fun Modifier.homeBox(onClick: (() -> Unit)? = null) = homeFrame()
    .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
    .padding(horizontal = 14.dp, vertical = 12.dp)

/** A labelled choice: what it is, and what is chosen. [showsArrow] is for one that fills the row by itself. */
@Composable
fun RowScope.HomeField(label: String, icon: Painter, value: String, turn: Float = 0f, showsArrow: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) = Row(
    Modifier.weight(1f).fillMaxHeight().homeBox(onClick.takeIf { enabled }),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
        Text(label, style = Theme.sans(13, FontWeight.Normal), color = HomeStyle.dim)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp).rotate(turn), tint = HomeStyle.ink)
            Text(value, color = HomeStyle.ink, style = Theme.sans(15, FontWeight.Medium), maxLines = 1, autoSize = TextAutoSize.StepBased(11.sp, 15.sp, .5.sp))
        }
    }
    if (showsArrow) {
        Box(Modifier.size(38.dp).border(1.dp, HomeStyle.line, CircleShape), Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(16.dp), tint = HomeStyle.ink)
        }
    }
}

/** The black button for the main action. */
@Composable
fun HomeButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) = Box(
    modifier.fillMaxWidth().heightIn(min = 52.dp).clip(CircleShape)
        .background(if (enabled) HomeStyle.ink else HomeStyle.line)
        .clickable(enabled && !busy, role = Role.Button, onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 10.dp),
    Alignment.Center,
) {
    if (busy) CircularProgressIndicator(Modifier.size(22.dp), Color.White, strokeWidth = 2.dp)
    else Text(text, style = Theme.sans(16, FontWeight.Medium), color = if (enabled) Color.White else HomeStyle.dim)
}

/** What can be done besides the main action. */
@Composable
fun HomeLink(text: String, modifier: Modifier = Modifier, color: Color = HomeStyle.dim, enabled: Boolean = true, onClick: () -> Unit) = Box(
    modifier.fillMaxWidth().heightIn(min = 44.dp).clip(BoxShape).clickable(enabled, role = Role.Button, onClick = onClick),
    Alignment.Center,
) { Text(text, style = Theme.sans(15, FontWeight.Medium), color = if (enabled) color else HomeStyle.dim.copy(alpha = .5f)) }

/** Every sheet's look: white, a title, a round close button, and only as tall as what is in it unless it [isFull]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeSheet(title: String, onClose: () -> Unit, isFull: Boolean = false, close: String = "Close", content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onDismissRequest = onClose,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    containerColor = HomeStyle.page,
    contentColor = HomeStyle.ink,
    dragHandle = null,
) {
    HomeTheme {
        Column(Modifier.then(if (isFull) Modifier.fillMaxHeight(.94f) else Modifier).fillMaxWidth().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = Theme.gutter, end = Theme.gutter - 4.dp, top = 16.dp, bottom = if (isFull) 10.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = Theme.heading(21), color = HomeStyle.ink)
                RoundButton(Icons.Default.Close, close, onClick = onClose)
            }
            if (isFull) content()
            else Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = Theme.gutter).padding(bottom = 16.dp),
                Arrangement.spacedBy(18.dp),
                content = content,
            )
        }
    }
}

/** A small round button on light blue. */
@Composable
fun RoundButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).clip(CircleShape).clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
    Alignment.Center,
) {
    Box(Modifier.size(38.dp).background(HomeStyle.wash, CircleShape), Alignment.Center) {
        Icon(icon, null, Modifier.size(17.dp), tint = if (enabled) HomeStyle.ink else HomeStyle.dim.copy(alpha = .5f))
    }
}

/** One thing to choose from a few. [price] is at the end of its row. */
class Choice<T>(val value: T, val title: String, val icon: Painter? = null, val detail: String? = null, val price: String? = null)

@Composable
fun <T> ChoiceList(choices: List<Choice<T>>, selected: T? = null, isSelected: (T) -> Boolean = { it == selected && selected != null }, onPick: (T) -> Unit) =
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        for (choice in choices) {
            val isOn = isSelected(choice.value)
            val color = if (isOn) Color.White else HomeStyle.ink
            Row(
                Modifier.fillMaxWidth().clip(BoxShape).background(if (isOn) HomeStyle.sky else HomeStyle.wash)
                    .selectable(isOn, role = Role.Button) { onPick(choice.value) }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                choice.icon?.let { Icon(it, null, Modifier.size(20.dp), tint = color) }
                Column(Modifier.weight(1f)) {
                    Text(choice.title, style = Theme.sans(15, FontWeight.Medium), color = color)
                    choice.detail?.let { Text(it, style = Theme.sans(13, FontWeight.Normal), color = if (isOn) Color.White else HomeStyle.dim) }
                }
                choice.price?.let { Text(it, style = Theme.sans(15, FontWeight.SemiBold), color = color) }
                if (isOn) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = color)
            }
        }
    }

/** What a [HomeDialog] can lead to. */
class DialogAction(val title: String, val run: () -> Unit)

/**
 * A question or a message over the whole app. The first of [actions] is the main one. [onCancel] puts
 * a way out under them, and lets a tap outside do the same.
 */
@Composable
fun HomeDialog(
    title: String,
    message: String = "",
    actions: List<DialogAction> = emptyList(),
    cancel: String = "Cancel",
    onCancel: (() -> Unit)? = null,
    /** What a tap outside or going back does, when that is not the same as [onCancel]. */
    onDismiss: (() -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val leave = onDismiss ?: onCancel ?: {}
    Dialog(leave, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val shown = remember { MutableTransitionState(false).apply { targetState = true } }
        Box(
            Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClick = leave)
                .statusBarsPadding().imePadding().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            Alignment.BottomCenter,
        ) {
            AnimatedVisibility(shown, enter = slideInVertically { it / 2 } + fadeIn()) {
                HomeTheme {
                    Column(
                        Modifier.widthIn(max = 460.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(HomeStyle.page)
                            // Keeps taps on it from closing it.
                            .clickable(remember { MutableInteractionSource() }, indication = null) {}
                            .verticalScroll(rememberScrollState()).padding(22.dp),
                        Arrangement.spacedBy(18.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(title, Modifier.semantics { heading() }, style = Theme.heading(20), color = HomeStyle.ink)
                            if (message.isNotEmpty()) Text(message, style = Theme.sans(15, FontWeight.Normal).copy(lineHeight = 21.sp), color = HomeStyle.dim)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            content?.invoke(this)
                            for (action in actions) HomeButton(action.title, onClick = action.run)
                            if (onCancel != null) HomeLink(cancel, onClick = onCancel)
                        }
                    }
                }
            }
        }
    }
}

/** A message that only needs to be read. */
@Composable
fun HomeNotice(title: String, message: String, ok: String = "OK", onClose: () -> Unit) =
    HomeDialog(title, message, listOf(DialogAction(ok, onClose)), onDismiss = onClose)

/** One line of facts: what it is, and its value. */
@Composable
fun FactRow(label: String, value: String) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), style = Theme.sans(14, FontWeight.Normal), color = HomeStyle.dim)
    Text(value, style = Theme.sans(15, FontWeight.SemiBold), color = HomeStyle.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
