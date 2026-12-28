package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal class StoryPlacement(
    val storage:StoryBoard, private val repo:Story, private val layout:StoryLayout,
    private val request:Request<JsonObject>, private val action:Action,
) {
    var ready by mutableStateOf(false)
    var pending by mutableStateOf<BoardMove?>(null)
    val error get()=action.error
    val blocked get() = !ready || pending!=null || action.busy

    suspend fun restore() {
        val state=storage.state()
        layout.positions.clear()
        if (layout.camera==null) {
            layout.camera=state.camera
            layout.inherited=state.inherited
        }
        pending=state.pending
        val command=state.pending
        val graph=request.value
        if (command!=null && graph!=null && storage.match(command,graph)==BoardMatch.Applied) {
            storage.discard(command)
            pending=null
        }
        ready=true
    }

    fun link(before:StoryLink?,next:StoryLink?,complete:()->Unit) {
        if (blocked) return
        action.run {
            try {
                request.value=storage.link(repo,before,next)
                complete()
            } catch (error:Problem) {
                request.retry()
                throw error
            }
        }
    }

    fun save(command:BoardMove) {
        if (blocked) return
        action.run {
            try {
                withContext(NonCancellable) { storage.stage(command) }
                pending=command
                deliver(command)
            } catch (e:Problem) {
                if (pending==null) restore()
                throw e
            }
        }
    }

    private suspend fun deliver(command:BoardMove) {
        try {
            val result=storage.deliver(repo,command)
            request.value=result
            layout.positions.clear()
            pending=null
        } catch (e:Problem) {
            layout.positions.clear()
            pending=storage.state().pending
            request.retry()
            throw e
        }
    }

    @Composable
    fun Controls() {
        if (pending==null) Feedback(action)
        val command=pending
        if (!ready && action.error!=null) ShareTextButton({ action.run { restore() } }) { Text("Загрузить позиции") }
        if (command!=null && !action.busy) {
            val state=request.value?.let { storage.match(command,it) }
            val conflict=state==BoardMatch.Changed || state==BoardMatch.Missing
            ShareTile(Modifier.fillMaxWidth(),color=Share.colors.header,padding=PaddingValues(10.dp)) {
                Text(when(state) {
                    BoardMatch.Changed -> "В другом окне изменились позиции. На холсте показана версия сервера."
                    BoardMatch.Missing -> "Часть карточек больше не на этом холсте."
                    BoardMatch.Applied -> "Перемещение уже сохранено. Осталось проверить результат."
                    else -> "Нет подтверждения перемещения · "+command.changes.size
                })
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if (!conflict) ShareButton({ action.run { deliver(command) } },enabled=!request.loading) { Text("Проверить") }
                    ShareTextButton({ action.run {
                        storage.discard(command)
                        pending=null
                        layout.positions.clear()
                        request.retry()
                    } },enabled=!request.loading) { Text(if (conflict) "Оставить серверные" else "Забыть запрос") }
                }
            }
        }
    }

    @Composable
    fun RestoreOnce() {
        LaunchedEffect(this) { action.run { restore() } }
        DisposableEffect(this) { onDispose { layout.positions.clear();layout.selected.clear();layout.multiple=false } }
    }
}

@Composable
internal fun rememberPlacement(view:SessionView,repo:Story,kind:StoryKind,parent:Long,
                               layout:StoryLayout,request:Request<JsonObject>):StoryPlacement = key(layout,request) {
    val space=LocalSpace.current
    val action=rememberAction()
    remember(layout,request) {
        StoryPlacement(space.storyBoards.board(view,kind,parent),repo,layout,request,action)
    }.also { it.RestoreOnce() }
}

internal fun Offset.point()=BoardPoint(x,y)
internal fun BoardPoint.offset()=Offset(x,y)
