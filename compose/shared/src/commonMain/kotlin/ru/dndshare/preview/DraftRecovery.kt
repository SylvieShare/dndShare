package ru.dndshare.preview

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

internal class DraftRecovery(private val slot:FormDraft?) {
    var ready by mutableStateOf(slot==null)
    var notice by mutableStateOf<String?>(null)
    var storageWarning by mutableStateOf<String?>(null)
    var conflict by mutableStateOf<EditConflict?>(null)

    suspend fun finish() {
        // A cleanup error must not turn a successful POST into a second submission.
        try { withContext(NonCancellable) { slot?.finish() } }
        catch (e:Exception) { e.explanation() }
    }

    @Composable fun Notice() {
        (storageWarning ?: notice)?.let { ShareHint(it) }
    }
}

@Composable
internal fun rememberRecovery(slot:FormDraft?,original:JsonObject,current:()->JsonObject,
    close:()->Unit,latestBase:(suspend ()->JsonObject)?=null,reviewConflict:Boolean=true,restore:(JsonObject)->Unit):DraftRecovery {
    val state=remember(slot) { DraftRecovery(slot) }
    val latest by key(slot) { rememberUpdatedState(current) }
    val scope=rememberCoroutineScope()
    val offline=LocalOffline.current
    LaunchedEffect(slot) {
        if (slot==null) return@LaunchedEffect
        try {
            slot.open(original)?.let { fields ->
                var checked=latestBase==null
                if (!offline && latestBase!=null) {
                    val remote=try { withTimeoutOrNull(4000) { latestBase() } } catch (error:Problem) {
                        if (error.status in setOf(401,403,404)) {
                            state.finish()
                            close()
                            return@LaunchedEffect
                        }
                        if (error.status!=0 && error.status<500 && error.status !in setOf(408,429)) throw error
                        null
                    }
                    if (remote!=null) slot.checkRemote(fields,remote)
                    checked=remote!=null
                }
                restore(fields)
                state.notice=if (checked) "Восстановлен черновик с устройства."
                    else "Черновик восстановлен. Сверка с сервером пока недоступна."
            }
            state.ready=true
            try {
                slot.autosave(snapshotFlow { latest() }) { fields, saved ->
                    state.storageWarning = if (saved) null else
                        "Не удалось записать черновик. Сохраните изменения перед выходом."
                    if (saved && fields==original) state.notice=null
                }
            } finally {
                // A form can leave composition before the next snapshot or during
                // the retry delay. A finished, revoked or superseded slot cannot write.
                if (!isActive) withContext(NonCancellable) {
                    try { slot.save(latest()) } catch (failure: Exception) { failure.explanation() }
                }
            }
        } catch (e:EditConflict) {
            state.conflict=e
        } catch (e:Exception) {
            e.explanation()
            state.storageWarning=if(e is Problem && e.status==409)
                "Черновик изменён в другом окне. Скопируйте свои правки и откройте форму заново."
            else "Не удалось обновить черновик на устройстве. Сохраните изменения перед выходом."
            state.ready=true
        }
    }
    if (reviewConflict) state.conflict?.let { conflict ->
        FormDialog(onDismissRequest=close,scrollable=true,title={ ShareHeading("Запись изменилась") },
            text={ ConflictFields(conflict,"Скопируйте нужные значения. При закрытии черновик останется на устройстве.") },
            dismissButton={ ShareTextButton(close) { Text("Закрыть") } },
            confirmButton={ ShareButton({ scope.launch { state.finish();close() } },destructive=true) { Text("Удалить черновик") } })
    }
    return state
}
