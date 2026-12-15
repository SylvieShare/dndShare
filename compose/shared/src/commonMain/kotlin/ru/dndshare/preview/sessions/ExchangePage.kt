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
) {
    val space = LocalSpace.current
    val repo = space.exchange
    val action = rememberAction()
    var revision by remember { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableIntStateOf(initial) }
    var peer by rememberSaveable { mutableStateOf(initialPeer) }
    val session = view.session.uuid
    val peers = participants.filter { it.text("charUuid") != view.myCharUuid && it.text("charUuid").isNotEmpty() }
        .map { it.text("charUuid") to it.participantName() }
    val character = view.myCharUuid
    val pending = rememberRequest(session, revision) { listOfNotNull(repo.pending(view)) }
    val active = pending.value.orEmpty().firstOrNull()
    var delivered by remember(session) { mutableStateOf<PendingExchange?>(null) }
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
        ShareButton({ send { repo.retry(view, active);delivered=active } }, busy = action.busy,enabled=allowed) { Text("Повторить отправку") }
    }
    if (view.master) {
        val stock = rememberRequest(session, revision, live.inventory) { space.sessions.inventory(session) }
        Loaded(stock) { doc -> Stock(view, doc, peers, canSend, send) }
        return
    }
    if (character == null) { ShareHint("Выберите персонажа сессии."); return }
    ScrollTabs(listOf("Сообщения","Отправить","Предложения"), selected) {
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
                    ShareHeading(row.text("itemName"))
                    ShareHint(row.text("senderName") + " → " + row.text("recipientName"))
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
    ChooseRow("Получатель",targets,listOf(partner.first)) { peer = it }
    key(partner.first) {
        if (selected == 0) Conversation(view,partner.first,revision,live.events,canSend,send,delivered) { delivered=null }
        else OfferItem(view,partner,character,revision,canSend,send)
    }
}

@Composable
private fun Conversation(
    view: SessionView, peer: String, revision: Int, events: List<JsonObject>,
    enabled: Boolean, send: (suspend () -> Unit) -> Unit,
    delivered:PendingExchange?,clear:()->Unit,
) {
    val repo = LocalSpace.current.exchange
    val request = rememberRequest(revision,events) { repo.chat(view,peer) }
    var older by remember(view.session.uuid,peer) { mutableStateOf(emptyList<JsonObject>()) }
    var more by remember(view.session.uuid,peer) { mutableStateOf<Boolean?>(null) }
    val fetch=rememberAction()
    var text by remember { mutableStateOf("") }
    LaunchedEffect(delivered) {
        if (delivered!=null) {
            if (delivered.matchesMessage(peer,text)) text=""
            clear()
        }
    }
    val choices = mapOf("rock" to "Камень", "scissors" to "Ножницы", "paper" to "Бумага")
    ShareField(text,{ text = it.take(2000) }, Modifier.fillMaxWidth(), minLines = 2,
        enabled = enabled, label = { Text("Сообщение") })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShareButton({ send { repo.message(view,peer,text); text = "" } },
            enabled = enabled && text.isNotBlank()) { Text("Отправить") }
        ShareSecondaryButton({ send { repo.message(view,peer,"",challenge = true) } }, enabled = enabled) { Text("Вызвать на игру") }
        ShareTextButton(request::retry) { Text("Обновить") }
    }
    Loaded(request) { doc ->
        val messages = (doc["events"].arrayValue().filterIsInstance<JsonObject>()+older).distinctBy { it.recordId() }
        val before=messages.minOfOrNull { it.recordId() }
        if (messages.isEmpty()) ShareHint("Сообщений пока нет.")
        val incoming = messages.filter { it.text("type") == "chat_message" &&
            it["data"].objectValue().text("recipientCharUuid") == view.myCharUuid }
        val through = incoming.maxOfOrNull { it.recordId() }
        if (through != null) ShareTextButton({ send { repo.read(view,peer,through) } }, enabled = enabled) {
            Text("Отметить прочитанными")
        }
        for (row in messages) {
            val payload = row["data"].objectValue()
            ShareTile(Modifier.fillMaxWidth()) {
                Text(row.text("actorName").ifBlank { row.text("authorName") }, fontWeight = FontWeight.Bold)
                if (row.text("type") == "chat_message") Text(payload.text("message"))
                else if (row.text("type") == "rps_challenge") {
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
                        "completed" -> {
                            val winner = payload.text("winnerCharUuid")
                            val result = if (winner.isBlank()) "Ничья" else if (winner == view.myCharUuid) "Победа" else "Победа соперника"
                            listOfNotNull(choices[payload.text("senderChoice")],choices[payload.text("recipientChoice")],result).joinToString(" · ")
                        }
                        else -> "Ожидаем ответа"
                    })
                }
            }
        }
        if (before!=null && (more ?: (doc["hasMore"]==JsonPrimitive(true)))) {
            ShareTextButton({ fetch.run {
                val previous=repo.chat(view,peer,before)
                val page=previous["events"].arrayValue().filterIsInstance<JsonObject>().filter { it.recordId()<before }
                older=(older+page).distinctBy { it.recordId() }
                more=page.isNotEmpty() && previous["hasMore"]==JsonPrimitive(true)
            } },enabled=!fetch.busy) { Text("Загрузить предыдущие сообщения") }
            Feedback(fetch)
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
    var confirmation by remember { mutableStateOf<Pair<String,suspend () -> Unit>?>(null) }
    Loaded(data) { (sheet, sources) ->
        val model = sheet.values["items"].objectValue()
        val stock = model["equipped"].arrayValue() + model["sections"].arrayValue().flatMap { it.objectValue()["items"].arrayValue() }
        val wallet = sheet.values["money"].objectValue()["amounts"].objectValue()
        if (peer.first != "dm" && wallet.isNotEmpty()) {
            ShareHeading("Монеты")
            val currencies = listOf("Медные","Серебряные","Золотые","Электрум","Платиновые")
            var currency by remember { mutableIntStateOf(3) }
            var count by remember { mutableStateOf("") }
            val balance = wallet[currency.toString()].number()
            ChooseRow("Валюта",currencies.mapIndexed { i,name -> (i+1).toString() to name },listOf(currency.toString())) {
                currency = it.toInt()
            }
            ShareLabeledField(count,{ count = it.filter(Char::isDigit).take(9) },"Сумма", hint = "Доступно · $balance")
            ShareButton({
                val amount = count.toInt()
                val code = currency
                confirmation = ("Передать " + amount + " · " + currencies[code-1] + " → " + peer.second) to suspend {
                    repo.coins(view,peer.first,sheet.version,code.toLong(),amount)
                    count = ""
                }
            }, enabled = enabled && (count.toIntOrNull() ?: 0) in 1..balance) { Text("Передать монеты") }
        }
        ShareHeading("Предметы")
        for ((key,rows) in listOf("items" to stock,"weapon" to sheet.values["weapon"].arrayValue())) {
            for (entry in rows.filterIsInstance<JsonObject>()) {
                val uid = entry.text("uid").takeIf { it.isNotBlank() } ?: continue
                if (!entry.activeUnit()) continue
                val item = sources[entry.inventoryReference()]
                val name = entry["override"].objectValue().text("name").ifBlank { item?.name ?: entry.label().ifBlank { "Предмет" } }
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

@Composable
internal fun Stock(
    view: SessionView, doc: JsonObject, targets: List<Pair<String,String>>,
    enabled: Boolean, send: (suspend () -> Unit) -> Unit,
) {
    val repo = LocalSpace.current.exchange
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var quantity by remember { mutableIntStateOf(1) }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    var target by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf(false) }
    ShareHeading("Инвентарь мастера")
    ShareButton({ creating = !creating }, enabled = enabled) { Text(if (creating) "Закрыть" else "Добавить предмет") }
    if (creating) {
        ShareLabeledField(name, { name = it.take(160) }, "Название")
        Counter("Количество",quantity,1..999) { quantity = it }
        ShareSecondaryButton({ send {
            repo.addStock(view,name,quantity)
            name = ""; quantity = 1; creating = false
        } }, enabled = enabled && name.isNotBlank()) { Text("Сохранить") }
    }
    val entries = doc["entries"].arrayValue().filterIsInstance<JsonObject>()
    if (entries.isEmpty()) ShareHint("Инвентарь пуст.")
    for (row in entries.sortedBy { it["slot"].number() }) {
        ShareValueRow(row.text("name"),"× " + row["entry"].objectValue()["count"].number(1),filled = true,
            onClick = if (!enabled) null else ({ selected = row; target = ""; remove = false }))
    }
    selected?.let { item ->
        ShareDialog(onDismissRequest = { selected = null },
            title = { ShareHeading(if (remove) "Удалить предмет?" else item.text("name")) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (remove) Text("Стопка «" + item.text("name") + "» будет удалена.") else {
                    if (targets.isEmpty()) ShareHint("В сессии нет получателей.")
                    else ChooseRow("Передать игроку",targets,listOf(target)) { target = it }
                    ShareTextButton({ remove = true }) { Text("Удалить",color = Share.colors.danger) }
                }
            } },
            confirmButton = { ShareButton({
                selected = null
                send {
                    if (remove) repo.deleteStock(view,item.text("id"))
                    else repo.offer(view,item.text("id"),target,item.text("name"))
                }
            }, enabled = enabled && (remove || targets.any { it.first == target }), destructive = remove) {
                Text(if (remove) "Удалить" else "Передать")
            } },
            dismissButton = { ShareTextButton({ selected = null }) { Text("Отмена") } },
        )
    }
    val transfers = doc["transfers"].arrayValue().filterIsInstance<JsonObject>()
    if (transfers.isNotEmpty()) ShareHeading("Предложения")
    for (row in transfers) {
        ShareTile(Modifier.fillMaxWidth()) {
            Text(row.text("itemName"))
            ShareHint(row.text("senderName") + " → " + row.text("recipientName"))
            if (row.text("status") == "pending" && row["addressedToDm"] == JsonPrimitive(true)) {
                ShareButton({ send { repo.approve(view,row.text("eventId").toLong()) } },enabled = enabled) { Text("Принять") }
            }
        }
    }
}
