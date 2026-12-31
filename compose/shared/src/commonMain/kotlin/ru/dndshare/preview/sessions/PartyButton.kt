package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    val current=roster.selectedSession(access.selected)
    val id=access.character
    var open by remember(id,space) { mutableStateOf(false) }
    if (roster.isEmpty() && !open) return
    val session=current?.uuid
    val offline=LocalOffline.current
    val stream=remember(space,id,session,offline) {
        if (session==null || offline) kotlinx.coroutines.flow.flowOf(LiveSession())
        else space.sessions.live(session)
    }
    val live by key(space,id,session,offline) { stream.collectAsState(LiveSession()) }
    val member = live.participants?.singleOrNull { it.text("charUuid")==id }
    // A membership can disappear before the very first roster snapshot.
    val detached = live.revoked || (current?.isGm==false && live.connected && live.participants!=null && member==null)
    LaunchedEffect(space,id,session,detached) {
        if (session!=null && detached) {
            open=false
            access.detached(session)
        }
    }
    if (detached) return
    val remoteVersion = member?.text("version")?.toLongOrNull()
    RefreshLiveSheet(session to id, live, remoteVersion, access.sheet.version, access.ready, access.refresh)
    val relevant=remember(live.events) {
        live.events.filter { it.text("type") in setOf("item_transfer","chat_message","rps_challenge") }
    }
    var revision by remember(id,session) { mutableIntStateOf(0) }
    val inbox=rememberRequest(id,session,space,revision,live.reload,relevant,offline) {
        if (session==null || offline) PartyInbox()
        else space.exchange.inbox(id,session)
    }
    val choices=remember(live.events,id,space.user?.id,live.connected) {
        if (!live.connected) emptyList() else live.events.mapNotNull { it.pendingSpellChoice(space.user?.id,id) }
    }
    val waiting=(inbox.value?.count ?: 0)+choices.size
    val nav=LocalNav.current
    val showChoice:(Long)->Unit = { event ->
        if (!offline && session!=null && choices.any { it.id==event }) {
            open=false
            nav.go("/sessions/"+session+"?view=events&event="+event)
        }
    }
    var startTab by remember(id,session) { mutableIntStateOf(0) }
    val drafts=remember(space,id,session) { ChatDrafts() }
    var startPeer by remember(id,session) { mutableStateOf("") }
    var startRound by remember(id,session) { mutableStateOf(false) }
    SessionNotices(session,live,open,inbox.value,id,onChoice=showChoice,onRound={ peer ->
        startPeer=peer
        startRound=true
        open=true
        revision++
    }) { peer ->
        startRound=false
        startPeer = peer.orEmpty()
        startTab = if (peer==null) 1 else 2
        open = true
        revision++
    }
    ShareIconButton({ startRound=false;startPeer="";startTab=if (waiting>0) 1 else 0;open=true;revision++ }) {
        BadgedBox(badge={ if (waiting>0) Badge { Text(if (waiting>99) "99+" else "$waiting") } }) {
            Icon(painterResource(Res.drawable.lucide_users),"Игроки и события · $waiting")
        }
    }
    if (!open) return
    var busy by remember { mutableStateOf(false) }
    fun finish() {
        if (busy) return
        open=false
        revision++
        access.refresh()
    }
    if (startPeer.isNotBlank() && current!=null) {
        val details=rememberRequest(space,current.uuid) { space.sessions.get(current.uuid) }
        FormDialog(onDismissRequest=::finish,title={ ShareHeading(if(startRound) "Камень, ножницы, бумага" else "Чат") },width=600.dp,scrollable=true,
            text={
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Loaded(details) { view ->
                        if (!view.master && view.myCharUuid==id && view.session.uuid==current.uuid) {
                            ExchangePage(view,live.participants ?: view.participants,live,initialPeer=startPeer,
                                chatOnly=true,roundOnly=startRound,drafts=drafts,allowed=access.ready,processing={busy=it},
                                refresh={ revision++;access.refresh() })
                        } else ShareHint("Переписка недоступна для этого персонажа.")
                    }
                }
            },confirmButton={ ShareTextButton(::finish,enabled=!busy) { Text("Закрыть") } })
        return
    }
    ActionMenu(onDismissRequest=::finish,title={ ShareHeading("Игроки и события") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(9.dp)) {
            if (current==null) {
                if (roster.isEmpty()) ShareHint("Персонаж больше не участвует в сессии.")
                else {
                    ShareHint("Предыдущая сессия недоступна. Выберите другую.")
                    ChooseRow("Сессия",roster.map { it.uuid to it.name },emptyList(),access.select)
                }
            } else key(current.uuid) {
                if (roster.size>1 && !busy) {
                    ChooseRow("Сессия",roster.map { it.uuid to it.name },listOf(current.uuid),access.select)
                } else ShareHint(current.name)
                val details=rememberRequest(space,current.uuid,live.reload) { space.sessions.get(current.uuid) }
                Loaded(details) { view ->
                    if (view.master || view.myCharUuid!=id || view.session.uuid!=current.uuid) {
                        ShareHint("Для этого персонажа отправка в сессии недоступна.")
                    } else {
                        val people=live.participants ?: view.participants
                        var tab by remember { mutableIntStateOf(startTab) }
                        var peer by remember { mutableStateOf(startPeer) }
                        var page by remember { mutableIntStateOf(0) }
                        fun openExchange(recipient:String,section:Int) {
                            if (section==0 && recipient.isNotBlank()) {
                                startPeer=recipient
                                return
                            }
                            peer=recipient
                            page=section
                            tab=2
                        }
                        val canGiveItems=view.allowsApplications("items") && remember(access.sheet) { access.sheet.partyStacks().any() }
                        val canGive=canGiveItems || access.sheet.hasPartyWallet()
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
                                            if (canGive) ShareTextButton({ openExchange(uuid,1) }) { Text("Передать") }
                                            ShareTextButton({ startRound=true;openExchange(uuid,0) }) { Text("Игра") }
                                            if (person["canOpenSheet"]==JsonPrimitive(true))
                                                ShareTextButton({ finish();nav.go("/char/"+uuid) }) { Text("Лист") }
                                        }
                                    }
                                }
                                if (canGiveItems) ShareSecondaryButton({ openExchange("dm",1) }) { Text("Передать мастеру") }
                            }
                            1 -> Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                for (cast in choices) ShareTile(Modifier.fillMaxWidth(),
                                    onClick=if (busy || offline) null else ({ showChoice(cast.id) })) {
                                    ShareTitle(cast.choiceTitle())
                                    ShareHint("Выбрать тип урона в хронике")
                                }
                                Loaded(inbox) { received ->
                                    if (received.partial) ShareTextButton(inbox::retry) { Text("Повторить загрузку части событий") }
                                    if (waiting==0) ShareHint("Нет новых предложений или сообщений.")
                                    if (received.offers.isNotEmpty()) ShareValueRow(offerHeading(received.offers),
                                        received.offers.size.toString(),filled=true,onClick={ openExchange("",2) })
                                    for (events in inboxThreads(received.events,id)) {
                                        val event=events.first()
                                        val data=event["data"].objectValue()
                                        val other=interactionPeer(data,id) ?: continue
                                        val title=others.firstOrNull { it.text("charUuid")==other }?.participantName()
                                            ?: event.text("actorName").ifBlank { "Игрок" }
                                        ShareTile(Modifier.fillMaxWidth(),onClick={ startRound=event.text("type")=="rps_challenge";openExchange(other,0) }) {
                                            Text(if (events.size>1) "$title · ${events.size}" else title)
                                            ShareHint(if (event.text("type")=="chat_message") data.text("message")
                                                else "Камень, ножницы, бумага")
                                        }
                                    }
                                }
                            }
                            else -> key(peer,page) {
                                ExchangePage(view,people,live,initial=page,initialPeer=peer,drafts=drafts,
                                    allowed=access.ready,processing={ busy=it },refresh={ revision++;access.refresh() })
                            }
                        }
                    }
                }
            }
        }
    },confirmButton={ ShareTextButton(::finish,enabled=!busy) { Text("Закрыть") } },
        dismissButton={
            ShareTextButton({ menu.retry();revision++ },enabled=!busy) { Text("Обновить") }
            if (current!=null) ShareTextButton({
                open=false
                nav.go("/sessions/"+current.uuid)
            },enabled=!busy && !offline) {
                Icon(painterResource(Res.drawable.lucide_scroll_text),null,Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("К сессии")
            }
        })
}
