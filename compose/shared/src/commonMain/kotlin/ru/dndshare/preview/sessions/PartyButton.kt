package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

/** The button is only mounted for the authenticated owner. Requests follow the roll session. */
@Composable
internal fun PartyButton(access:PartyAccess) {
    val space=LocalSpace.current
    val menu=access.sessions
    val roster=menu.value.orEmpty()
    val current=roster.firstOrNull { it.uuid==access.selected } ?: roster.firstOrNull()
    val id=access.character
    var open by remember(id,space) { mutableStateOf(false) }
    if (current==null && !open) return
    val session=current?.uuid
    val offline=LocalOffline.current
    val stream=remember(space,session,offline) {
        if (session==null || offline) kotlinx.coroutines.flow.flowOf(LiveSession())
        else space.sessions.live(session)
    }
    val live by key(session,offline) { stream.collectAsState(LiveSession()) }
    val member = live.participants?.singleOrNull { it.text("charUuid")==id }
    var seen by remember(session,id) { mutableStateOf(false) }
    if (member!=null) SideEffect { seen=true }
    val detached = live.revoked || (seen && live.connected && live.participants!=null && member==null)
    LaunchedEffect(session,detached) {
        if (session!=null && detached) {
            open=false
            access.detached(session)
        }
    }
    if (detached) return
    val remoteVersion = member?.text("version")?.toLongOrNull()
    // A requested version is not an acknowledgement. Retry a failed read while the
    // stream is ahead, without interrupting an edit, a pending write or another read.
    val currentAccess by rememberUpdatedState(access)
    val behind = remoteVersion != null && remoteVersion > access.version
    LaunchedEffect(session, id, remoteVersion, live.connected, live.reload, behind) {
        if (!live.connected || !behind) return@LaunchedEffect
        var pause = 1500L
        while (true) {
            snapshotFlow { currentAccess.ready }.first { it }
            currentAccess.refresh()
            delay(pause)
            pause = minOf(pause * 2, 30000L)
        }
    }
    val relevant=remember(live.events) {
        live.events.filter { it.text("type") in setOf("item_transfer","chat_message","rps_challenge") }
    }
    var revision by remember(id,session) { mutableIntStateOf(0) }
    val inbox=rememberRequest(id,session,space,revision,live.reload,relevant,offline) {
        if (session==null || offline) PartyInbox()
        else space.exchange.inbox(id,session)
    }
    val waiting=inbox.value?.count ?: 0
    var startTab by remember(id,session) { mutableIntStateOf(0) }
    SessionNotices(session, live, open) {
        startTab = 1
        open = true
        revision++
    }
    ShareIconButton({ startTab=if (waiting>0) 1 else 0;open=true;revision++ }) {
        BadgedBox(badge={ if (waiting>0) Badge { Text(if (waiting>99) "99+" else "$waiting") } }) {
            Icon(painterResource(Res.drawable.lucide_users),"Игроки и события · $waiting")
        }
    }
    if (!open) return
    var busy by remember { mutableStateOf(false) }
    val nav=LocalNav.current
    fun finish() {
        if (busy) return
        open=false
        revision++
        access.refresh()
    }
    ActionMenu(onDismissRequest=::finish,title={ ShareHeading("Игроки и события") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(9.dp)) {
            if (current==null) {
                ShareHint("Персонаж больше не участвует в сессии.")
            } else key(current.uuid) {
                if (roster.size>1 && !busy) {
                    ChooseRow("Сессия",roster.map { it.uuid to it.name },listOf(current.uuid),access.select)
                } else ShareHint(current.name)
                val details=rememberRequest(space,current.uuid,live.reload) { space.sessions.get(current.uuid) }
                Loaded(details) { view ->
                    if (view.master || view.myCharUuid!=id || view.session.uuid!=current.uuid) {
                        ShareHint("Для этого персонажа отправка в сессии недоступна.")
                        ShareSecondaryButton({ finish();nav.go("/sessions/"+current.uuid) },enabled=!busy) { Text("К сессии") }
                    } else {
                        val people=live.participants ?: view.participants
                        var tab by remember { mutableIntStateOf(startTab) }
                        var peer by remember { mutableStateOf("") }
                        var page by remember { mutableIntStateOf(0) }
                        fun openExchange(recipient:String,section:Int) {
                            peer=recipient
                            page=section
                            tab=2
                        }
                        val others=people.filter { it.text("charUuid").isNotBlank() && it.text("charUuid")!=id }
                        if (!busy) ScrollTabs(listOf("Игроки · "+others.size,"События · $waiting","Обмен"),tab) {
                            if (it==2 && tab!=it) { page=0;peer="" }
                            tab=it
                        }
                        if (!access.ready) ShareHint("Для отправки дождитесь сохранения листа.")
                        when (tab) {
                            0 -> {
                                if (others.isEmpty()) ShareHint("В сессии пока нет других игроков.")
                                for (person in others) {
                                    val uuid=person.text("charUuid")
                                    ShareTile(Modifier.fillMaxWidth(),gap=4.dp,padding=PaddingValues(10.dp)) {
                                        MemberIdentity(person,menu=false,compact=true)
                                        FlowRow {
                                            ShareTextButton({ openExchange(uuid,0) }) { Text("Написать") }
                                            ShareTextButton({ openExchange(uuid,1) }) { Text("Передать") }
                                            if (person["canOpenSheet"]==JsonPrimitive(true))
                                                ShareTextButton({ finish();nav.go("/char/"+uuid) }) { Text("Лист") }
                                        }
                                    }
                                }
                                ShareSecondaryButton({ openExchange("dm",1) }) { Text("Передать мастеру") }
                            }
                            1 -> Loaded(inbox) { received ->
                                if (received.partial) ShareTextButton(inbox::retry) { Text("Повторить загрузку части событий") }
                                if (received.count==0) ShareHint("Нет новых предложений или сообщений.")
                                if (received.offers.isNotEmpty()) ShareValueRow("Предложения предметов",
                                    received.offers.size.toString(),filled=true,onClick={ openExchange("",2) })
                                for (event in received.events) {
                                    val data=event["data"].objectValue()
                                    val sender=data.text("senderCharUuid")
                                    val other=if (sender==id) data.text("recipientCharUuid") else sender
                                    val title=others.firstOrNull { it.text("charUuid")==other }?.participantName()
                                        ?: event.text("actorName").ifBlank { "Игрок" }
                                    ShareTile(Modifier.fillMaxWidth(),onClick={ openExchange(other,0) }) {
                                        Text(title)
                                        ShareHint(if (event.text("type")=="chat_message") data.text("message")
                                            else "Камень, ножницы, бумага")
                                    }
                                }
                            }
                            else -> key(peer,page) {
                                ExchangePage(view,people,live,initial=page,initialPeer=peer,
                                    allowed=access.ready,processing={ busy=it },refresh={ revision++;access.refresh() })
                            }
                        }
                    }
                }
            }
        }
    },confirmButton={ ShareTextButton(::finish,enabled=!busy) { Text("Закрыть") } },
        dismissButton={ ShareTextButton({ menu.retry();revision++ },enabled=!busy) { Text("Обновить") } })
}
