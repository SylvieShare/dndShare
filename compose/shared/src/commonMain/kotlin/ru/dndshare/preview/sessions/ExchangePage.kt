package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*
import ru.dndshare.preview.*

@Composable
internal fun ExchangePage(
    view:SessionView, participants:List<JsonObject>, live:LiveSession, initial:Int=0, initialPeer:String="",
    allowed:Boolean=true, processing:(Boolean)->Unit={}, refresh:()->Unit={},
    stockPanel:Boolean=false,chatOnly:Boolean=false,roundOnly:Boolean=false,drafts:ChatDrafts=remember(view.session.uuid,view.myCharUuid) { ChatDrafts() },
) {
    val space = LocalSpace.current
    val repo = space.exchange
    val action = rememberAction()
    var revision by remember { mutableIntStateOf(0) }
    var selected by rememberSaveable(view.session.uuid,view.myCharUuid,chatOnly) { mutableIntStateOf(initial) }
    var peer by rememberSaveable(view.session.uuid,view.myCharUuid,initialPeer) { mutableStateOf(initialPeer) }
    val session = view.session.uuid
    val peers = participants.filter { it.text("charUuid") != view.myCharUuid && it.text("charUuid").isNotEmpty() }
        .map { it.text("charUuid") to it.participantName() }
    val character = view.myCharUuid
    val pending = rememberRequest(repo, session, character, revision) { listOfNotNull(repo.pending(view)) }
    val active = pending.value.orEmpty().firstOrNull()
    var applied by remember(session,character) { mutableStateOf<JsonObject?>(null) }
    val canSend = allowed && !action.busy && !pending.loading && pending.failure == null && active == null
    val send: (suspend () -> Unit) -> Unit = { block ->
        if (allowed && !action.busy) {
            processing(true)
            action.run {
                try { block() }
                finally {
                    revision++
                    processing(false)
                    refresh()
                }
            }
        }
    }
    Feedback(action)
    if (pending.failure != null) ShareTextButton(pending::retry) { Text("Проверить отправки") }
    if (active != null) {
        ShareHint("Нет подтверждения · " + active.description)
        ShareButton({
            send {
                val receipt=repo.retry(view,active)
                if (receipt?.text("purpose")=="use") applied=receipt
                drafts.confirm(active)
            }
        },busy=action.busy,enabled=allowed) { Text("Проверить отправку") }
    }
    if (view.master) {
        val stock=rememberRequest(space,session,retainOnFailure=false) { space.sessions.inventory(session) }
        val update=revision to live.inventory
        var seen by remember(stock) { mutableStateOf(update) }
        LaunchedEffect(stock,update) {
            if (seen!=update) {
                seen=update
                stock.retry()
            }
        }
        Loaded(stock) { doc -> Stock(view,doc,participants,canSend && !stock.loading,send,stockPanel) }
        return
    }
    if (character == null) { ShareHint("Выберите персонажа сессии."); return }
    if (!chatOnly) ScrollTabs(listOf("Сообщения","Отправить","Предложения"), selected) {
        if (!action.busy) {
            if (it==0 && peer=="dm") peer=""
            selected=it
        }
    }
    applied?.let { receipt ->
        ShareDialog(onDismissRequest={ applied=null },title={ ShareHeading(receipt.text("itemName")) },
            text={ ApplicationDecision(receipt) },
            confirmButton={ ShareButton({ applied=null }) { Text("Готово") } })
    }
    if (selected == 2) {
        val offers = rememberRequest(session,revision,live.events) { repo.transfers(view) }
        Loaded(offers) { doc ->
            val rows = doc["transfers"].arrayValue().filterIsInstance<JsonObject>()
            if (rows.isEmpty()) ShareHint("Нет ожидающих предложений.")
            for (row in rows) {
                ShareTile(Modifier.fillMaxWidth()) {
                    TransferSummary(row,character,participants)
                    val use=row.text("purpose")=="use"
                    if (use) ApplicationDecision(row)
                    fun decide(accept:Boolean) = send {
                        val response=repo.resolve(view,row.recordId(),accept)
                        if (use) applied=response
                    }
                    if (row.text("recipientCharUuid") == character && row.text("status")=="pending") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ShareButton({ decide(true) }, enabled = canSend) { Text("Принять") }
                            ShareSecondaryButton({ decide(false) }, enabled = canSend) { Text("Отклонить") }
                        }
                    } else if (row.text("senderCharUuid")==character && row.text("status")=="pending") {
                        ShareSecondaryButton({ decide(false) },enabled=canSend) {
                            Text(if (use) "Отменить применение" else "Отозвать передачу")
                        }
                    }
                }
            }
        }
        return
    }
    val targets = if (selected == 1) peers + ("dm" to "Мастер") else peers
    if (targets.isEmpty()) { ShareHint("В сессии пока нет других персонажей."); return }
    val partner = targets.find { it.first == peer } ?: if (peer.isBlank()) targets.first() else {
        ShareHint("Получатель больше недоступен.")
        ChooseRow("Выбрать получателя",targets,emptyList()) { peer=it }
        return
    }
    LaunchedEffect(partner.first) { if (peer.isBlank()) peer=partner.first }
    if (!chatOnly || targets.size>1) ChooseRow("Получатель",targets,listOf(partner.first)) {
        if (!action.busy) peer = it
    } else participants.firstOrNull { it.text("charUuid")==partner.first }?.let {
        MemberIdentity(it,menu=false,compact=true)
    }
    key(partner.first) {
        if (roundOnly) RoundPanel(view,partner.first,revision,live,canSend,send)
        else if (selected == 0) {
            var game by remember { mutableStateOf(false) }
            Conversation(view,partner.first,revision,live.events,canSend,send,drafts,chatOnly,
                pending=active?.takeIf { allowed && pending.failure==null },
                onDelivery={ command,history ->
                    action.run {
                        if (repo.confirmMessage(view,command,history)) drafts.confirm(command)
                        pending.retry()
                    }
                }
            ) { game=true }
            if (game) FormDialog(onDismissRequest={ if (!action.busy) game=false },scrollable=true,width=600.dp,
                title={ ShareHeading("Камень, ножницы, бумага") },
                text={
                    Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        ShareHeading(partner.second)
                        Feedback(action)
                        if (active!=null) ShareHint("Закройте игру и проверьте отправку в чате.")
                        RoundPanel(view,partner.first,revision,live,canSend,send)
                    }
                },confirmButton={ ShareTextButton({ game=false },enabled=!action.busy) { Text("Закрыть") } })
        }
        else {
            val version = participants.firstOrNull { it.text("charUuid") == character }?.get("version").referenceId()
            key(version) { OfferItem(view,partner,character,revision,canSend,send) }
        }
    }
}

@Composable
private fun OfferItem(view: SessionView, peer: Pair<String,String>, id: String, revision: Int,
    enabled: Boolean, send: (suspend () -> Unit) -> Unit,
) {
    val space = LocalSpace.current
    val repo = space.exchange
    val data = rememberRequest(id,revision) {
        val saved = space.characters.open(id)
        if (saved.pending) throw Problem(409,"Сначала сохраните лист и разрешите конфликты.")
        saved.sheet to space.catalogue.references(saved.sheet.data)
    }
    var confirmation by remember(id, peer.first, view.session.uuid) { mutableStateOf<Pair<String,suspend () -> Unit>?>(null) }
    Loaded(data) { (sheet, sources) ->
        val model = sheet.values["items"].objectValue()
        val stock = model["equipped"].arrayValue() + model["sections"].arrayValue().flatMap { it.objectValue()["items"].arrayValue() }
        val wallet = sheet.values["money"].objectValue()["amounts"].objectValue()
        if (peer.first != "dm" && wallet.isNotEmpty()) {
            OfferCoins(sheet, enabled) { coin, amount, complete ->
                confirmation = ("Передать $amount · ${coin.title} → " + peer.second) to suspend {
                    repo.coins(view, peer.first, sheet.version, coin.id.toLong(), amount)
                    complete()
                }
            }
        }
        ShareHeading("Предметы")
        if (!view.allowsApplications("items")) {
            ShareHint("Мастер отключил передачу предметов.")
            return@Loaded
        }
        for ((key,rows) in listOf("items" to stock,"weapon" to sheet.values["weapon"].arrayValue())) {
            for (entry in rows.filterIsInstance<JsonObject>()) {
                val uid = entry.text("uid").takeIf { it.isNotBlank() } ?: continue
                if (!entry.activeUnit()) continue
                val name = inventoryName(entry, sources)
                val label = name + " × " + entry["count"].number(1)
                ShareValueRow(label, "Передать", filled = true, onClick = if (!enabled) null else ({
                    confirmation = ("Передать всю стопку «$label» → " + peer.second) to suspend {
                        repo.give(view, peer.first, sheet.version, key, uid, name)
                    }
                }))
            }
        }
    }
    confirmation?.let { (label,commit) ->
        ShareDialog(onDismissRequest = { confirmation = null }, title = { ShareHeading("Подтвердите передачу") },
            text = { Text(label) }, confirmButton = { ShareButton({ confirmation = null; send(commit) }, enabled = enabled) {
                Text("Передать")
            } }, dismissButton = { ShareTextButton({ confirmation = null }) { Text("Отмена") } })
    }
}
