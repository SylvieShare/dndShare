package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

/** The existing editors own their scroll state, including lazy search results. */
@Composable
internal fun FormDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    scrollable: Boolean = false,
    width: androidx.compose.ui.unit.Dp = 520.dp,
) {
    val phone = LocalWindow.current == ShareWindow.Phone
    var compact by remember { mutableStateOf(phone) }
    // A window resize can recompose this host inside a measure pass. Finish that pass
    // before replacing the sheet's scene layer with a dialog (and vice versa).
    LaunchedEffect(phone) {
        if (phone != compact) {
            withFrameNanos { }
            compact = phone
        }
    }
    ShareEditorPanel(
        compact = compact,
        close = onDismissRequest,
        width = width,
        scrollable = scrollable,
        title = {
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) { title?.invoke() }
            ShareIconButton(onDismissRequest) {
                Icon(painterResource(Res.drawable.lucide_x), "Закрыть", Modifier.size(18.dp))
            }
        },
        actions = {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                dismissButton?.invoke()
                confirmButton()
            }
        },
    ) {
        Box(modifier.fillMaxWidth()) { DescriptionOverlayHost { text?.invoke() } }
    }
}
