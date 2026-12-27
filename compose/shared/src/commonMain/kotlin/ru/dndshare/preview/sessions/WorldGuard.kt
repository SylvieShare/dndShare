package ru.dndshare.preview.sessions

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import ru.sylvieshare.ui.*

/** Keep a pending field mounted when combat is temporarily opened.
 * Navigation keeps the draft on this device until explicit cancellation or save. */
internal class WorldGuard {
    var editing by mutableStateOf(false)
    var saving by mutableStateOf(false)
    private var target by mutableStateOf<(() -> Unit)?>(null)

    fun defer(next:()->Unit):Boolean {
        if (saving) return true
        if (!editing) return false
        target=next
        return true
    }

    fun leave(next:()->Unit) {
        if (!defer(next)) next()
    }

    @Composable
    fun Dialog() {
        val proceed=target ?: return
        ShareDialog(onDismissRequest={ target=null },title={ ShareHeading("Оставить правку?") },
            text={ Text("Изменения поля ещё не сохранены. Открыть черновик можно на этом устройстве при следующем редактировании поля.") },
            confirmButton={ ShareButton({ target=null;proceed() }) { Text("Выйти из редактора") } },
            dismissButton={ ShareTextButton({ target=null }) { Text("Вернуться") } })
    }
}
