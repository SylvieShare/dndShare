package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.sylvieshare.ui.*

@Composable
internal fun ActionMenu(
    onDismissRequest: () -> Unit,
    confirmButton: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    anchored: Boolean = false,
    asMenu: Boolean = true,
    editor: Boolean = false,
    text: @Composable () -> Unit,
) {
    if (!asMenu) {
        if (editor) FormDialog(onDismissRequest, confirmButton ?: {}, modifier, dismissButton, title, text)
        else ShareDialog(onDismissRequest, confirmButton ?: {}, modifier, dismissButton, title, text)
        return
    }
    ShareActionMenu(
        onDismissRequest, modifier,
        anchor = if (anchored) ShareMenuAnchor.Start else ShareMenuAnchor.Pointer,
        width = 336.dp, scrollable = false,
        header = title?.let { heading -> { Box(Modifier.padding(7.dp)) { heading() } } },
        footer = if (dismissButton == null && confirmButton == null) null else ({
            FlowRow(Modifier.fillMaxWidth().padding(7.dp), horizontalArrangement = Arrangement.End) {
                dismissButton?.invoke()
                confirmButton?.invoke()
            }
        }),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 7.dp)) { text() }
    }
}
