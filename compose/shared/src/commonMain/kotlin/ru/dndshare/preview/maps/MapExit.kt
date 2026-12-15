package ru.dndshare.preview.maps

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** An acknowledged local draft can safely be left for later. If the device
 * actually rejected the write, explicitly warn about the in-memory changes. */
@Composable
internal fun ExitMap(
    studio:EditorCanvasState,dirty:Boolean,writing:Boolean,failure:String?,retry:()->Unit,
) {
    val nav=LocalNav.current
    val needsChoice by rememberUpdatedState(dirty || writing || failure!=null)
    DisposableEffect(nav,studio) {
        val dispose=nav.protectExit { leave ->
            if (needsChoice) studio.leave=leave
            needsChoice
        }
        onDispose { dispose() }
    }
    val leave=studio.leave ?: return
    ShareDialog(onDismissRequest={ studio.leave=null },
        title={ ShareHeading(if (failure==null) "Выйти из редактора?" else "Черновик не записан") },
        text={ Text(when {
            failure!=null -> "Последние правки не удалось записать на устройство. При выходе они будут потеряны. "+failure
            writing -> "Завершаем запись на устройство…"
            dirty -> "Черновик останется на этом устройстве. После возвращения потребуется сохранить карту вручную."
            else -> "Все изменения сохранены."
        }) },
        confirmButton={
            if (failure!=null) ShareButton({ studio.leave=null;retry() }) { Text("Повторить запись") }
            else ShareButton({ studio.leave=null;leave() },enabled=!writing) { Text(if (dirty) "Оставить черновик" else "Выйти") }
        },
        dismissButton={
            if (failure!=null) ShareButton({ studio.leave=null;leave() },destructive=true) { Text("Выйти без записи") }
            else ShareTextButton({ studio.leave=null }) { Text("Продолжить") }
        })
}
