package ru.dndshare.preview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import ru.sylvieshare.ui.*

// Some menus (e.g. rolls) have independent triggers across a whole workspace.
internal class MenuOrigin {
    var last: IntOffset? = null
    var surface: LayoutCoordinates? = null
}

internal val LocalMenuOrigin = staticCompositionLocalOf { MenuOrigin() }

internal fun Modifier.menuEvents(origin: MenuOrigin) = onGloballyPositioned { origin.surface = it }
    .pointerInput(origin) {
        awaitEachGesture {
            val hit = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            origin.last = origin.surface?.takeIf { it.isAttached }?.localToWindow(hit.position)?.round()
        }
    }

internal class ActionPosition(private val point: IntOffset?, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
    ): IntOffset {
        val width = popupContentSize.width
        val height = popupContentSize.height
        val anchor = point?.let { IntRect(it, IntSize.Zero) } ?: anchorBounds
        val x = when {
            anchor.left + width + gap <= windowSize.width -> anchor.left
            anchor.right >= width + gap -> anchor.right - width
            else -> anchor.center.x - width / 2
        }
        val below = anchor.bottom + gap
        val above = anchor.top - gap - height
        val y = when {
            below + height <= windowSize.height - gap -> below
            above >= gap -> above
            anchor.center.y < windowSize.height / 2 -> below
            else -> above
        }
        fun fit(pos: Int, limit: Int) = pos.coerceIn(gap, maxOf(limit - gap, gap))
        return IntOffset(fit(x,windowSize.width-width),fit(y,windowSize.height-height))
    }
}

@Composable
internal fun ActionMenu(
    onDismissRequest: () -> Unit,
    confirmButton: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    anchored: Boolean = false,
    asMenu: Boolean = true,
    text: @Composable () -> Unit,
) {
    if (!asMenu) {
        ShareDialog(onDismissRequest, confirmButton ?: {}, modifier, dismissButton, title, text)
        return
    }
    val origin = LocalMenuOrigin.current
    val point = remember(origin,anchored) { if (anchored) null else origin.last }
    val density = LocalDensity.current
    val gap = with(density) { 8.dp.roundToPx() }
    val bounds = LocalWindowInfo.current.containerSize
    val width = with(density) { (bounds.width.toDp()-16.dp).coerceIn(1.dp,336.dp) }
    val height = with(density) { (bounds.height.toDp()-32.dp).coerceIn(1.dp,502.dp) }
    Popup(popupPositionProvider=remember(point,gap) { ActionPosition(point,gap) },
        onDismissRequest=onDismissRequest,properties=PopupProperties(focusable=true)) {
        Surface(modifier.width(width).heightIn(max=height), shape=MaterialTheme.shapes.medium,
            color=Share.colors.popup, border=BorderStroke(1.dp,Share.colors.outline),shadowElevation=8.dp) {
            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                title?.invoke()
                Box(Modifier.weight(1f, fill=false).fillMaxWidth()) { text() }
                if (dismissButton!=null || confirmButton!=null) {
                    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                        dismissButton?.invoke()
                        confirmButton?.invoke()
                    }
                }
            }
        }
    }
}
