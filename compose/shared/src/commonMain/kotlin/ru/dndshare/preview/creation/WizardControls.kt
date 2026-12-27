package ru.dndshare.preview.creation

import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
            Unit
        }
    }
}

@Composable
internal fun WizardConfirmation(title:String,message:String,label:String,close:()->Unit,
    destructive:Boolean=true,confirm:()->Unit) {
    ShareDialog(onDismissRequest=close,title={ ShareHeading(title) },text={ Text(message) },
        confirmButton={ ShareButton({ close();confirm() },destructive=destructive) { Text(label) } },
        dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}
