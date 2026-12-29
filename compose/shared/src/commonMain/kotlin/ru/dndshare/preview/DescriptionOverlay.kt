package ru.dndshare.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import kotlinx.coroutines.delay
import ru.dndshare.client.character.SheetRollRequest
import ru.dndshare.client.character.SheetRollResult

internal fun interface DescriptionRollHandler {
    fun roll(request:SheetRollRequest,overlay:DescriptionOverlay?)
}

internal class DescriptionOverlay {
    val notices=NoticeCenter()
    var details by mutableStateOf<(@Composable ()->Unit)?>(null)
        private set

    fun show(result:SheetRollResult,dialog:@Composable (close:()->Unit)->Unit) {
        notices.post(AppNotice(result.title,"",result.total.toString(),
            action="Открыть результат",open={ details={ dialog { details=null } } },parts=result.parts))
    }
}

internal val LocalDescriptionOverlay=compositionLocalOf<DescriptionOverlay?> { null }

private object NoticePosition:PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize,
    )=IntOffset((windowSize.width-popupContentSize.width).coerceAtLeast(0),
        (windowSize.height-popupContentSize.height).coerceAtLeast(0))
}

/** A form has its own window on Android. Mount its notices above that window,
 * without adding rows to a scrollable description or duplicating the roll. */
@Composable
internal fun DescriptionOverlayHost(content:@Composable ()->Unit) {
    val sheet=LocalSheetFormula.current
    val layer=remember(sheet) { DescriptionOverlay() }
    CompositionLocalProvider(LocalDescriptionOverlay provides layer,content=content)
    val active=layer.notices.entries.isNotEmpty()
    var mounted by remember(layer) { mutableStateOf(false) }
    LaunchedEffect(active,layer) {
        if (!active && mounted) delay(310)
        mounted=active
    }
    if (mounted || active) Popup(popupPositionProvider=NoticePosition) {
        CompositionLocalProvider(LocalNotices provides layer.notices) {
            Box { NoticeStack() }
        }
    }
    if (sheet!=null) layer.details?.invoke()
}
