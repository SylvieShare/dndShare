package ru.dndshare.preview.sessions

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import ru.sylvieshare.ui.*

/** Keep a pending field mounted when combat is temporarily opened.
 * Only explicit discard lets the editor navigate away from an unfinished field. */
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
            text={ Text("Изменения поля ещё не сохранены. Можно вернуться к редактированию или уйти без сохранения.") },
            confirmButton={ ShareButton({ target=null;proceed() },destructive=true) { Text("Уйти без сохранения") } },
            dismissButton={ ShareTextButton({ target=null }) { Text("Вернуться") } })
    }
}
