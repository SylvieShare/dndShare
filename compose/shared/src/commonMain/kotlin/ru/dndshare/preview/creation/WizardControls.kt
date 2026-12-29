package ru.dndshare.preview.creation

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import ru.dndshare.preview.Loaded
import ru.dndshare.preview.Request
import kotlinx.coroutines.*
import ru.dndshare.data.*
import ru.dndshare.preview.Action
import ru.sylvieshare.ui.*

@Composable
internal fun <T> rememberWizardWrite(checkpoint:WizardCheckpoint<T>,action:Action):(T)->Unit {
    val scope=rememberCoroutineScope()
    return remember(checkpoint,action) {
        { next:T ->
            scope.launch(start=CoroutineStart.UNDISPATCHED) {
                try { checkpoint.save(next) }
                catch (error:Exception) { action.error=error.explanation() }
            }
        }
    }
}

@Composable
internal fun WizardConfirmation(title:String,message:String,label:String,close:()->Unit,
    destructive:Boolean=true,confirm:()->Unit) {
    ShareConfirmation(title,message,label,"Отмена",close,destructive=destructive) { close();confirm() }
}

/** A reopened draft owns fresh local controls, scroll state and pending dialogs. */
@Composable
internal fun <T:Any> WizardLoaded(request:Request<T>,content:@Composable (T)->Unit) {
    Loaded(request) { value -> key(value) { content(value) } }
}

@Composable
internal fun RowScope.WizardRecovery(busy:Boolean,reopen:()->Unit) {
    var confirm by remember { mutableStateOf(true) }
    Text("Изменения не сохранены",Modifier.weight(1f),color=Share.colors.warning)
    ShareButton({ confirm=true },enabled=!busy) { Text("Загрузить черновик") }
    if (confirm) ShareConfirmation(
        title="Черновик изменился",
        message="В другом окне изменили или удалили черновик. Загрузить сохранённую версию? Правки в этом окне будут потеряны.",
        confirmLabel="Загрузить",cancelLabel="Остаться",close={ confirm=false },busy=busy,
    ) { confirm=false;reopen() }
}
