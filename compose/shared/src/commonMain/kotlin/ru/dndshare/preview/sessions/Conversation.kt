package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlin.time.Instant
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

// Only absorb the unused downward motion from the history. The panel handle remains draggable.
private object HistoryBoundary : NestedScrollConnection {
    override fun onPostScroll(consumed:Offset,available:Offset,source:NestedScrollSource) =
        Offset(0f,available.y.coerceAtLeast(0f))

    override suspend fun onPostFling(consumed:Velocity,available:Velocity) =
        Velocity(0f,available.y.coerceAtLeast(0f))
}

/** Owned by one session and character. Never serialize private conversation drafts. */
internal class ChatDrafts {
    private val values=mutableStateMapOf<String,String>()
    operator fun get(peer:String)=values[peer].orEmpty()
    operator fun set(peer:String,value:String) {
        if (value.isEmpty()) values.remove(peer) else values[peer]=value.take(2000)
    }
    fun confirm(delivered:PendingExchange) {
        values.keys.firstOrNull { delivered.matchesMessage(it,get(it)) }?.let { values.remove(it) }
    }
}

internal fun inboxThreads(events:List<JsonObject>,character:String):List<List<JsonObject>> =
    events.sortedByDescending { it.recordId() }.groupBy {
        if (it.text("type")=="chat_message") "chat:"+interactionPeer(it["data"].objectValue(),character)
        else "game:"+it.recordId()
    }.values.toList()

internal fun chatHistory(rows:List<JsonObject>,character:String,peer:String) = rows.filter {
    it.text("type") in setOf("chat_message","rps_challenge") &&
        interactionPeer(it["data"].objectValue(),character)==peer
}.distinctBy { it.recordId() }.sortedByDescending { it.recordId() }

@Composable
internal fun Conversation(
    view:SessionView,peer:String,revision:Int,events:List<JsonObject>,enabled:Boolean,
    send:(suspend ()->Unit)->Unit,drafts:ChatDrafts,inPanel:Boolean,
) {
    val character=view.myCharUuid ?: return
    val repo=LocalSpace.current.exchange
    val changes=remember(events,character,peer) { chatHistory(events,character,peer) }
    val request=remember(repo,view.session.uuid,character,peer) { Request<ChatWindow>() }
    val updates by rememberUpdatedState(revision to changes)
    val offline=LocalOffline.current
    var previousClicks by remember(request) { mutableIntStateOf(0) }
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    val atEnd by remember(list) { derivedStateOf { !list.canScrollBackward } }
    // Serialize paging with live refreshes. A newer signal is collected after the current read.
    LaunchedEffect(request,offline) {
        if (offline) {
            request.failure="Нет связи с сервером."
            request.loading=false
            return@LaunchedEffect
        }
        var previous:Pair<Int,List<JsonObject>>?=null
        var retries=-1
        var loadedClicks=previousClicks
        snapshotFlow { Triple(updates,request.revision,previousClicks) }.collect { (signal,retry,clicks) ->
            request.loading=true
            val prior=request.value ?: ChatWindow(character,peer)
            val loadOlder=clicks!=loadedClicks
            val changed=signal.second.filter { it !in previous?.second.orEmpty() }.map { it.recordId() }.toSet()
            val refresh=previous!=signal || retries!=retry
            try {
                val result=withContext(Dispatchers.Default) {
                    val load:suspend (Long?)->JsonObject={ before -> repo.chat(view,peer,before) }
                    val current=if (refresh) prior.refresh(changed,load) else prior
                    if (loadOlder) current.earlier(load) else current
                }
                ensureActive()
                // LazyColumn's key index covers only a neighbourhood around the visible rows.
                // A reconnect can insert several pages outside that range in one frame.
                val moved=prior.rows.firstOrNull()?.recordId()!=result.rows.firstOrNull()?.recordId()
                val anchor=if (moved && !atEnd) prior.rows.getOrNull(list.firstVisibleItemIndex)?.recordId() else null
                val offset=list.firstVisibleItemScrollOffset
                request.value=result
                request.failure=null
                request.failureStatus=null
                loadedClicks=clicks
                previous=signal
                retries=retry
                if (moved && result.rows.isNotEmpty()) {
                    val position=if (anchor==null) -1 else result.rows.indexOfFirst { it.recordId()==anchor }
                    if (position<0) list.requestScrollToItem(0)
                    else list.requestScrollToItem(position,offset)
                }
            } catch (cancel:CancellationException) {
                throw cancel
            } catch (failure:Exception) {
                request.failure=failure.explanation()
                request.failureStatus=(failure as? Problem)?.status
                if (request.failureStatus in setOf(401,403,404)) {
                    request.value=null
                    previous=null
                    loadedClicks=clicks
                }
            } finally { request.loading=false }
        }
    }
    ShareHint("Переписку видите вы, собеседник и мастер.")
    Loaded(request) { doc ->
        val messages=doc.rows
        if (messages.isEmpty()) ShareHint("Сообщений пока нет.")
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max=300.dp)
            .then(if (inPanel) Modifier.nestedScroll(HistoryBoundary) else Modifier),
            state=list,reverseLayout=true,overscrollEffect=null,
            verticalArrangement=Arrangement.spacedBy(8.dp,Alignment.Bottom)) {
            items(messages,key={it.recordId()}) { row ->
                ChatEntry(row,view,enabled,send)
            }
            if (doc.hasMore) item(key="older") {
                ShareTextButton({ previousClicks++ },enabled=!request.loading) { Text("Загрузить предыдущие сообщения") }
            }
        }
        val through by remember(messages,list) { derivedStateOf {
            list.layoutInfo.visibleItemsInfo.mapNotNull { item ->
                messages.getOrNull(item.index)?.takeIf { it.recordId()==item.key && it.text("type")=="chat_message" &&
                    it["data"].objectValue().text("recipientCharUuid")==character }?.recordId()
            }.maxOrNull()
        } }
        val shown=through
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            if (shown!=null) ShareTextButton({ send { repo.read(view,peer,shown) } },enabled=enabled) {
                Text("Отметить прочитанными")
            }
            if (!atEnd) ShareTextButton({ scope.launch { list.scrollToItem(0) } }) { Text("К последним") }
        }
    }
    val canSend=enabled && !request.loading && request.value!=null
    fun submit() {
        val value=drafts[peer]
        if (canSend && value.isNotBlank()) send {
            repo.message(view,peer,value)
            if (drafts[peer]==value) drafts[peer]=""
        }
    }
    ShareField(drafts[peer],{ drafts[peer]=it },Modifier.fillMaxWidth().onPreviewKeyEvent {
        if (it.type==KeyEventType.KeyDown && (it.key==Key.Enter || it.key==Key.NumPadEnter) &&
            (it.isCtrlPressed || it.isMetaPressed)) { submit();true } else false
    },minLines=2,maxLines=4,enabled=enabled,label={ Text("Сообщение") })
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        ShareButton(::submit,enabled=canSend && drafts[peer].isNotBlank()) { Text("Отправить") }
        ShareSecondaryButton({ send { repo.message(view,peer,"",challenge=true) } },enabled=canSend) { Text("Вызвать на игру") }
        ShareTextButton(request::retry) { Text("Обновить") }
    }
}

@Composable
private fun ChatEntry(row:JsonObject,view:SessionView,enabled:Boolean,send:(suspend ()->Unit)->Unit) {
    val payload=row["data"].objectValue()
    val own=payload.text("senderCharUuid")==view.myCharUuid
    val actor=payload.text("senderName").ifBlank { row.text("actorName").ifBlank { row.text("authorName") } }
    val media=LocalMedia.current
    val time=remember(row.text("createdAt")) { runCatching {
        media.localTimestamp(Instant.parse(row.text("createdAt")).epochSeconds.toDouble())
    }.getOrNull() }
    val repo=LocalSpace.current.exchange
    val choices=roundChoices
    ShareTile(Modifier.fillMaxWidth(),color=if(own) Share.colors.selection else Share.colors.raised,
        padding=PaddingValues(10.dp),gap=6.dp) {
        Row(horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
            Artwork(row.text("actorImageUrl"),actor,Modifier.size(30.dp),fit=true,character=true)
            Column(Modifier.weight(1f)) {
                ShareTitle(if(own) "Вы" else actor.ifBlank { "Собеседник" })
                if (time!=null) ShareHint(time)
            }
        }
        if (row.text("type")=="chat_message") Text(payload.text("message"))
        else if (payload.text("status")=="completed") RoundResult(row)
        else {
            Text("Камень, ножницы, бумага")
            val mine = payload.text("senderCharUuid") == view.myCharUuid
            val ready = payload[if (mine) "senderReady" else "recipientReady"] == JsonPrimitive(true)
            val decisions = when (payload.text("status")) {
                "pending" -> if (mine) mapOf("cancel" to "Отозвать") else mapOf("accept" to "Принять","decline" to "Отказаться")
                "choosing" -> if (ready) emptyMap() else choices
                else -> emptyMap()
            }
            if (decisions.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                decisions.forEach { (key,title) ->
                    ShareTextButton({ send { repo.decide(view,row.recordId(),key) } }, enabled = enabled) { Text(title) }
                }
            } else ShareHint(when (payload.text("status")) {
                "declined" -> "Вызов отклонён"
                "cancelled" -> "Вызов отозван"
                else -> "Ожидаем ответа"
            })
        }
    }
}
