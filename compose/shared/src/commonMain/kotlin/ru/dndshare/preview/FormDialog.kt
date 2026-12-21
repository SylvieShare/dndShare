package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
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
) {
    ShareEditorPanel(
        compact = LocalWindow.current == ShareWindow.Phone,
        close = onDismissRequest,
        width = 520.dp,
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
        Box(modifier.fillMaxWidth()) { text?.invoke() }
    }
}
