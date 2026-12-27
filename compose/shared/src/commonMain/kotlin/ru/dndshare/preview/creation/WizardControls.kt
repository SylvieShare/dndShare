package ru.dndshare.preview.creation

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
        }
    }
}

@Composable
internal fun WizardConfirmation(title:String,message:String,label:String,close:()->Unit,
    destructive:Boolean=true,confirm:()->Unit) {
    ShareConfirmation(title,message,label,"Отмена",close,destructive=destructive) { close();confirm() }
}
