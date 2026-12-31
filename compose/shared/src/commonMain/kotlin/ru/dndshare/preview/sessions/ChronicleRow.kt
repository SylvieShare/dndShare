package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.rotate
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun ChronicleRow(view:SessionView,entry:ChronicleEntry,transfers:MutableMap<Long,JsonObject>,action:Action,
    sequence:@Composable ()->Unit={}) {
    val event=entry.event
    val space=LocalSpace.current
    val repo=space.exchange
    val id=event["id"].referenceId()
    val data=event["data"].objectValue()
    val transfer=event.text("type")=="item_transfer"
    val use=data.text("purpose")=="use"
    val addressed=data["addressedToDm"]==JsonPrimitive(true)
    val master=view.master && event["sessionOwnerUserId"].referenceId()==space.user?.id && space.user!=null
    val completed=transfers[entry.id]
    var choose by remember(view.session.uuid,id) { mutableStateOf(false) }
    val current=if (data.text("status")=="pending") completed ?: data else data
    val pending=current.text("status")=="pending"

    fun decide(accept:Boolean,target:JsonObject?=null) {
        if (!master || !pending || id==null || id<=0 || !transfer) return
        action.run {
            val result=if (!accept || use && addressed) repo.resolveApplication(view,id,target)
                else repo.approve(view,id)
            if (result.text("status") !in setOf("accepted","rejected"))
                throw Problem(409,"Обновите хронику, чтобы проверить результат.")
            transfers[entry.id]=result
            choose=false
        }
    }

    TimelineEntry(event.text("type")) {
        if (entry.action.isNotBlank() || entry.time!=null) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),
                verticalAlignment=Alignment.CenterVertically) {
                ShareHint(entry.action,Modifier.weight(1f))
                val media=LocalMedia.current
                entry.time?.let { ShareHint(media.localTimestamp(it.epochSeconds.toDouble())) }
            }
        }
        if (!transfer) data.label().takeIf { it.isNotBlank() && it!=entry.action }?.let { Text(it) }
        if (event.text("type")=="chat_message") {
            val name=data.text("recipientName")
            if (name.isNotBlank()) ShareHint("Кому · $name")
            Text(data.text("message"))
        }
        if (event.text("type")=="rps_challenge") {
            if (data.text("status")=="completed") RoundResult(event)
            else if (data.text("status")=="choosing") {
                for (role in listOf("sender","recipient")) {
                    val ready=data[role+"Ready"]==JsonPrimitive(true)
                    ShareValueRow(data.text(role+"Name"),if (ready) "Ход выбран" else "Выбирает")
                }
            } else ShareHint(when(data.text("status")) {
                "cancelled" -> "Вызов отозван"
                "declined" -> "Вызов отклонён"
                else -> "Ожидает принятия"
            })
        }
        when {
            transfer && use -> ApplicationDecision(current)
            transfer -> TransferSummary(JsonObject(data+current),null,view.participants,
                event.text("recipientImageUrl"),chronicle=true)
            data["applicationResult"] is JsonObject -> ApplicationSummary(data["applicationResult"].objectValue())
        }
        ChronicleChanges(event.text("type"),data)
        sequence()
        if (transfer && pending && master && id!=null && id>0) {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                ShareButton({ if (use && addressed) choose=true else decide(true) },enabled=!action.busy) {
                    Text(if (use && addressed) "Выбрать цель" else "Принять")
                }
                ShareSecondaryButton({ decide(false) },enabled=!action.busy) { Text("Отклонить") }
            }
        }
        if (!choose && (!transfer || pending)) Feedback(action)
    }

    if (choose && pending && master) {
        val targets=rememberRequest(view.session.uuid,id) { repo.applicationTargets(view) }
        ShareDialog(onDismissRequest={ if (!action.busy) choose=false },title={ ShareHeading("К кому применить") },text={
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ShareHint("Выберите персонажа или существо. Применится одна доза или эффект.")
                Feedback(action)
                Loaded(targets) { rows ->
                    if (rows.isEmpty()) ShareHint("Нет доступных целей.")
                    for (target in rows) ImpactTarget(target, null, "", onClick=if (action.busy) null else ({ decide(true,target) }))
                }
            }
        },confirmButton={ ShareTextButton({ choose=false },enabled=!action.busy) { Text("Закрыть") } })
    }
}

@Composable
private fun TransitionValues(first:String,last:String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(first,Modifier.weight(1f,fill=false))
        Icon(painterResource(Res.drawable.lucide_arrow_left),"Затем",Modifier.size(16.dp).rotate(180f),tint=Share.colors.secondary)
        Text(last,Modifier.weight(1f,fill=false))
    }
}

@Composable
private fun ChronicleChanges(type:String,data:JsonObject) {
    if (type == "money_transfer") {
        val parties = listOf(data.text("senderName"), data.text("recipientName")).filter { it.isNotBlank() }
        if (parties.size==2) TransitionValues(parties.first(),parties.last()) else parties.firstOrNull()?.let { Text(it) }
        val amount = data.text("amount")
        if (amount.isNotBlank()) ShareValueRow(data.text("currencyName").ifBlank { "Монеты" }, amount)
    }
    inventoryTransition(type, data)?.let { Text(it) }
    if (type == "item_removed") {
        for (row in data["removedEntries"].arrayValue().filterIsInstance<JsonObject>()) {
            val name = row["source"].objectValue().text("name").ifBlank { "Предмет" }
            val change = inventoryTransition(type, row)
            ShareValueRow(name, change.orEmpty())
        }
    }
    val source=data["source"].objectValue().text("name")
    if (source.isNotBlank() && (data["resourceChanges"] != null ||
            type == "feature_state" && ("checkId" in data || "weaponUseId" in data))) ShareHint(source)
    if (type=="hp_changed") {
        val before=data["before"].objectValue()
        val after=data["after"].objectValue()
        if ("current" in before && "current" in after) {
            fun summary(row:JsonObject):String {
                val temp=row["temp"].number()
                return row.text("current")+" / "+row.text("max")+if (temp>0) "  +$temp" else ""
            }
            TransitionValues(summary(before),summary(after))
            if (data["absorbed"].number()>0) ShareHint("Поглощено временными хитами · "+data.text("absorbed"))
        }
    }
    if (type=="rest_completed") {
        if (data["hpRecovered"].number()>0) ShareHint("Восстановлено хитов · "+data.text("hpRecovered"))
        if (data["hitDiceRecovered"].number()>0) ShareHint("Восстановлено костей хитов · "+data.text("hitDiceRecovered"))
        val dice=data["hitDiceSpent"].arrayValue().filterIsInstance<JsonObject>()
        if (dice.isNotEmpty()) ShareHint("Потрачены кости · "+dice.joinToString { it.text("count")+it.text("die") })
        val recovered=data["resourcesRecovered"].arrayValue().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        if (data.text("kind")=="dawn" && data["recovery"] is JsonArray) DawnDetails(data)
        else if (recovered.isNotEmpty()) ShareHint("Восстановлено · "+recovered.joinToString())
    }
    for (change in data["resourceChanges"].arrayValue().filterIsInstance<JsonObject>()) {
        val delta=change["delta"].number()
        if (delta==0) continue
        val level=change["level"].number()
        val name=if (level>0) "Ячейка · $level круг" else change.text("name").ifBlank { "Ресурс" }
        val recovery=when(change.text("pool")) {
            "short_rest" -> "Короткий отдых"
            "long_rest" -> "Долгий отдых"
            else -> ""
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            ResourceOrb(colorFromHex(change.text("color"),Share.colors.accent),Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(name)
                if (recovery.isNotEmpty()) ShareHint(recovery)
            }
            Text(signed(delta),color=if(delta<0) Share.colors.danger else Share.colors.success)
            if ("remaining" in change && "total" in change) ShareHint(change.text("remaining")+" / "+change.text("total"))
        }
    }
}
