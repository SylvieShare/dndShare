package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import ru.dndshare.client.character.objectValue
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal val LocalSessionDisplay = compositionLocalOf<SessionDisplay?>(defaultFactory = { null })

internal class SessionDisplay(
    private val sessions: Sessions,private val view: SessionView,val state: Request<JsonObject>,
    val action: Action,private val offline: Boolean,
) {
    val ready get() = !offline && !action.busy && !state.loading && state.failure == null && state.value != null

    fun refresh() { action.error=null; state.retry() }

    fun apply(form: JsonObject,material: JsonObject?,accepted: () -> Unit) =
        send(form,accepted) { sessions.present(view,form,material) }

    fun show(before: JsonObject,item: JsonObject,accepted: () -> Unit) =
        send(before,accepted) { sessions.showMaterial(view,item,before) }

    fun command(before: JsonObject,command: PresentationCommand) =
        send(before,{}) { sessions.presentationCommand(view,before,command) }

    private fun send(before: JsonObject,accepted: () -> Unit,write: suspend () -> JsonObject) {
        if (!ready) return
        action.run {
            try {
                if (before["revision"] != state.value?.get("revision"))
                    throw Problem(409,"Экран изменился. Проверьте текущий показ.")
                state.value=write()
                accepted()
            } catch (e: Problem) {
                if (e.status in setOf(401,403,404,409)) state.retry()
                throw e
            }
        }
    }
}

@Composable
internal fun sessionDisplay(view: SessionView):SessionDisplay {
    val sessions=LocalSpace.current.sessions
    val offline=LocalOffline.current
    val state=rememberRequest(sessions,view.session.uuid) { sessions.presentation(view) }
    val action=rememberAction()
    // Subscribing to the public stream would count this editing tab as a player screen.
    ScreenUpdates(view.session.uuid,null,state,5000L,action)
    val foregroundStart=LocalForegroundStart.current
    LaunchedEffect(state,foregroundStart,offline) {
        if (foregroundStart>0 && !offline && state.value!=null) {
            snapshotFlow { !state.loading && !action.busy }.first { it }
            state.retry()
        }
    }
    return SessionDisplay(sessions,view,state,action,offline)
}

internal fun JsonObject.isShowing() = get("visible") == JsonPrimitive(true)

@Composable
internal fun DisplayCommands(
    display:SessionDisplay,before:JsonObject,enabled:Boolean=true,
) {
    val visible=before.isShowing()
    val material=before.text("mode")=="material"
    val selected=before["material"].objectValue()
    val canResume=!material || selected["id"]==before["materialId"] && selected.text("editVersion").isNotBlank()
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        ShareTextButton({
            val command=if (visible) PresentationCommand.Blackout else PresentationCommand.Resume
            display.command(before,command)
        },enabled=enabled && display.ready && (visible || canResume)) {
            Text(if (visible) "Затемнить экран" else "Возобновить показ")
        }
        if (material) ShareTextButton({
            display.command(before,PresentationCommand.RemoveMaterial)
        },enabled=enabled && display.ready) { Text("Убрать с экрана") }
    }
}

internal class PresentationDraft private constructor(private val fields:Map<String,Field>) {
    constructor():this(emptyMap())
    private data class Field(val base:JsonElement,val value:JsonElement)

    fun set(screen:JsonObject,key:String,value:JsonElement):PresentationDraft {
        val current=screen[key] ?: JsonNull
        return PresentationDraft(if (value==current) fields-key else fields+(key to Field(current,value)))
    }

    fun chooseOutput(screen:JsonObject,mode:String,materialId:JsonElement):PresentationDraft {
        val choices=mapOf("mode" to JsonPrimitive(mode),"materialId" to materialId)
        val output=choices.mapValues { (key,value) -> Field(screen[key] ?: JsonNull,value) }
        val appearance=fields-choices.keys
        return PresentationDraft(if (output.values.any { it.base!=it.value }) appearance+output else appearance)
    }

    fun form(screen:JsonObject) = JsonObject(screen+fields.mapValues { it.value.value })

    fun changed(screen:JsonObject) = fields.any { (key,field) -> field.value!=(screen[key] ?: JsonNull) }

    fun conflicts(screen:JsonObject) = fields.any { (key,field) ->
        val current=screen[key] ?: JsonNull
        current!=field.base && current!=field.value
    }

    fun rebase(screen:JsonObject):PresentationDraft {
        val outputKeys=setOf("mode","materialId")
        val outputChanged=fields.any { (key,field) -> key in outputKeys && field.value!=(screen[key] ?: JsonNull) }
        return PresentationDraft(fields.mapNotNull { (key,field) ->
            val current=screen[key] ?: JsonNull
            if (field.value!=current || (outputChanged && key in outputKeys)) key to field.copy(base=current) else null
        }.toMap())
    }
}
