package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun RedAugments(actor: RedPlay,editor: SheetEditor,stats:RedModifiers) {
    val implants = remember(actor) { RedImplants(actor) }
    var selected by remember { mutableStateOf<CatalogueItem?>(null) }
    var removing by remember { mutableStateOf<JsonObject?>(null) }
    var therapy by remember { mutableStateOf(false) }
    val catalogue = actor.catalogue
    val known = catalogue.values.filter { it.redKind=="cyberware" && !it.hidden }.sortedBy { it.name }
    fun name(row: JsonObject) = catalogue[row.text("key")]?.name ?: row.text("key")
    RedPanel {
        RedTitle("Человечность") {
            Text("EMP "+stats.score("EMP"),fontWeight=FontWeight.Bold,color=redCyan)
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(if (implants.known) "${implants.current} / ${implants.cap}" else implants.current.toString(),
                style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            if (implants.known) Box(Modifier.weight(1f)) {
                ShareSegmentMeter(redCyan,implants.current,implants.cap)
            }
        }
        if (!implants.known) ShareHint("Не все импланты найдены. Проверьте справочник для расчёта предела.")
        else if (implants.base!=implants.cap) ShareHint("Базовый предел ${implants.base} · импланты −${implants.base-implants.cap}")
        val last=actor.values["humanity"].objectValue()["adjustments"].arrayValue().lastOrNull()?.objectValue()
        if (last!=null && last.text("kind")=="installation") {
            val label=catalogue[last.text("itemKey")]?.name ?: "Последняя установка"
            ShareHint(label+" · "+last.text("value"))
        }
        if (editor.owner && implants.known && implants.current<implants.cap)
            ShareSecondaryButton({therapy=true},Modifier.fillMaxWidth(),enabled=editor.enabled) { Text("Терапия") }
        if (editor.owner && known.isNotEmpty()) ChooseRow("Установить имплант",known.map {
            it.redKey to (it.name+" · "+it.facts.text("price")+" €$")
        },emptyList()) { if (editor.enabled) selected=catalogue[it] }
    }
    if (therapy) RedTherapyDialog(editor,implants) { therapy=false }
    SectionHeading("Киберимпланты",implants.installed.size)
    for (row in implants.installed) {
        val uid = row.text("uid")
        val key = row.text("key")
        val record = catalogue[key]
        val disabled = row["disabled"]==JsonPrimitive(true)
        val parent = implants.installed.firstOrNull { it.text("uid")==row.text("parentUid") }
        ShareTile(Modifier.fillMaxWidth(),selected = !disabled && row["active"]==JsonPrimitive(true)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(name(row),Modifier.weight(1f),fontWeight=FontWeight.Bold)
                if (record!=null && implants.limitCost(record)>0)
                    Text("−"+implants.limitCost(record)+" к пределу",color=Share.colors.secondary)
            }
            if (row.text("location").isNotBlank()) ShareHint(row.text("location"))
            if (parent!=null) ShareHint("Основание · " + name(parent))
            val capacity = implants.capacity(row)
            if (capacity>0) ShareValueRow("Слоты",implants.slots(uid).toString()+" / "+capacity)
            val armor=actor.armorTracks(row,implant=true)
            if (armor.isNotEmpty()) {
                ShareHint(armor.joinToString("   ") { it.summary })
                if (editor.owner && armor.any { it.value>0 }) ShareSecondaryButton({
                    editor.edit { implants.repair(uid) }
                },enabled=editor.enabled) { Text("Восстановить 1 SP · день отдыха") }
            }
            if (disabled) ShareHint("Отключён · ЭМИ") else {
                if (record?.facts?.get("weapon")==JsonPrimitive(true) && !implants.operational(uid))
                    ShareHint("Кибероружие недоступно · проверьте основание")
                RedBonusSwitches(actor,editor,row,true)
            }
            record?.data?.text("description")?.takeIf { it.isNotBlank() }?.let { RichDescription(it) }
            if (editor.owner) FlowRow {
                ShareTextButton({ editor.edit { implants.toggle(uid,"disabled") } },enabled=editor.enabled) {
                    Text(if (disabled) "Включить" else "Отключить")
                }
                if (key=="cyberware-sandevistan") ShareTextButton({ editor.edit { implants.toggle(uid,"active") } },
                    enabled=editor.enabled && !disabled) {
                    Text(if (row["active"]==JsonPrimitive(true)) "Завершить" else "Активировать")
                }
                ShareTextButton({ removing=row },enabled=editor.enabled) { Text("Снять",color=Share.colors.danger) }
            }
        }
    }
    removing?.let { row ->
        val uid=row.text("uid")
        val plan=remember(implants,row) { runCatching { implants.remove(uid) } }
        val returned=actor.entries.filter { it.text("linkedCyberUid")==uid }.sumOf { it["loaded"].number() }
        ShareDialog(onDismissRequest={ removing=null },title={ ShareHeading("Снять имплант?") },
            text={ Text(plan.exceptionOrNull()?.message ?: buildString {
                append(name(row)+". Деньги и потерянная человечность не возвращаются.")
                if (returned>0) append(" В запас вернётся патронов: $returned.")
            }) },
            confirmButton={ ShareButton({ plan.getOrNull()?.let { editor.apply(it) { removing=null } } },
                enabled=editor.enabled && plan.isSuccess,destructive=true) { Text("Снять") } },
            dismissButton={ ShareTextButton({ removing=null }) { Text("Назад") } })
    }
    selected?.let { item ->
        val dependency = redFoundation(item)
        val bases = implants.parents(item)
        val flesh = dependency?.startsWith("flesh-")==true
        val cost = item.facts.text("price").toIntOrNull()
        var parent by remember(item) { mutableStateOf(bases.singleOrNull()?.text("uid")) }
        var location by remember(item) { mutableStateOf("") }
        var error by remember(item) { mutableStateOf<String?>(null) }
        FormDialog(onDismissRequest={ selected=null },title={ ShareHeading(item.name) },
            text={ Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                ShareValueRow("Стоимость",cost?.let { "$it €$" } ?: "Не указана")
                ShareValueRow("На счету",actor.cash.toString()+" €$")
                ShareValueRow("Потеря человечности",item.facts.text("humanityRoll").ifBlank { "0" })
                val loss=implants.limitCost(item)
                if (loss>0 && implants.known) ShareHint("Предел после установки · "+(implants.cap-loss).coerceAtLeast(0))
                if (dependency!=null) {
                    val options = bases.map { base -> base.text("uid") to (name(base)+" · "+base.text("location")+
                        " · "+implants.slots(base.text("uid"))+"/"+implants.capacity(base)) }
                    if (bases.isEmpty() && !flesh)
                        ShareHint("Требуется основание · " + (catalogue[dependency]?.name ?: dependency))
                    else ChooseRow("Основание",options+if(flesh) listOf("" to "Без основания") else emptyList(),
                        listOfNotNull(parent)) { parent=it.ifBlank { null } }
                }
                if (flesh && parent==null) ChooseRow("Расположение",
                    listOf("$dependency-left" to "Слева","$dependency-right" to "Справа"),listOf(location)) { location=it }
                else ShareLabeledField(location,{ location=it.take(100) },"Расположение")
                error?.let { Text(it,color=Share.colors.danger) }
            } },
            confirmButton={ ShareButton({
                val changes = runCatching { implants.add(item,parent,location) }
                changes.onFailure { error=it.message }
                changes.onSuccess { editor.apply(it) { selected=null } }
            },enabled=editor.enabled && cost in 0..actor.cash && (dependency==null || parent!=null || flesh && location.isNotEmpty())) {
                Text("Установить")
            } },
            dismissButton={ ShareTextButton({ selected=null }) { Text("Отмена") } })
    }
}

@Composable
private fun RedTherapyDialog(editor:SheetEditor,implants:RedImplants,close:()->Unit) {
    val opened=remember { implants }
    val stale=opened.current!=implants.current || opened.cap!=implants.cap || !implants.known
    var amount by remember { mutableStateOf("") }
    val points=amount.toIntOrNull()
    val next=points?.let(implants::therapy).takeUnless { stale }
    ShareDialog(onDismissRequest=close,title={RedTitle("Терапия")},text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            ShareValueRow("Человечность","${implants.current} / ${implants.cap}")
            ShareLabeledField(amount,{ if (it.all(Char::isDigit)) amount=it },"Результат терапии",hint="От 1 до 24",
                keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number))
            when {
                stale -> ShareHint("Лист изменился. Откройте терапию заново.")
                next!=null -> {
                    ShareValueRow("После терапии","$next / ${implants.cap}",filled=true)
                    val gained=next-implants.current
                    ShareHint(if (gained==points) "Восстановится +$gained" else "До предела восстановится +$gained из $points")
                }
                amount.isNotEmpty() -> ShareHint("Укажите результат от 1 до 24.")
                else -> ShareHint("Укажите результат успешной терапии. Предел зависит от установленных имплантов.")
            }
        }
    },confirmButton={ ShareButton({
        if (points!=null && next!=null) editor.checked(close) { implants.recover(points) }
    },enabled=editor.enabled && next!=null) { Text("Применить") } },
        dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}
