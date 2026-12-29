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
internal fun RedAugments(actor: RedPlay,editor: SheetEditor) {
    val implants = remember(actor) { RedImplants(actor) }
    var selected by remember { mutableStateOf<CatalogueItem?>(null) }
    var removing by remember { mutableStateOf<JsonObject?>(null) }
    var amount by remember { mutableStateOf("") }
    val catalogue = actor.catalogue
    val known = catalogue.values.filter { it.redKind=="cyberware" && !it.hidden }.sortedBy { it.name }
    fun name(row: JsonObject) = catalogue[row.text("key")]?.name ?: row.text("key")
    ShareTile(Modifier.fillMaxWidth()) {
        ShareValueRow("Человечность",implants.current.toString()+" / "+implants.cap,filled=true)
        val last = actor.values["humanity"].objectValue()["adjustments"].arrayValue().lastOrNull()?.objectValue()
        if (last!=null && last.text("kind")=="installation") ShareHint("Последняя установка · " + last.text("value"))
        if (editor.owner && implants.current<implants.cap) {
            ShareLabeledField(amount,{ amount=it.filter(Char::isDigit).take(4) },"Восстановить человечность")
            ShareSecondaryButton({ editor.checked({ amount="" }) { implants.recover(amount.toInt()) } },
                enabled=editor.enabled && amount.toIntOrNull() in 1..1000) { Text("Применить терапию") }
        }
        if (editor.enabled && known.isNotEmpty()) ChooseRow("Установить имплант",known.map {
            it.redKey to (it.name+" · "+it.facts.text("price")+" €$")
        },emptyList()) { selected=catalogue[it] }
    }
    SectionHeading("Киберимпланты",implants.installed.size)
    for (row in implants.installed) {
        val uid = row.text("uid")
        val key = row.text("key")
        val record = catalogue[key]
        val disabled = row["disabled"]==JsonPrimitive(true)
        val parent = implants.installed.firstOrNull { it.text("uid")==row.text("parentUid") }
        ShareTile(Modifier.fillMaxWidth(),selected = !disabled && row["active"]==JsonPrimitive(true)) {
            Text(name(row),fontWeight=FontWeight.Bold)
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
            if (disabled) ShareHint("Отключён") else RedBonusSwitches(actor,editor,row,true)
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
        val blocked = implants.installed.any { it.text("parentUid")==row.text("uid") }
        ShareDialog(onDismissRequest={ removing=null },title={ ShareHeading("Снять имплант?") },
            text={ Text(if (blocked) "Сначала снимите вложенные импланты."
                else name(row) + ". Потраченные деньги и человечность не возвращаются.") },
            confirmButton={ ShareButton({ editor.checked({ removing=null }) { implants.remove(row.text("uid")) } },
                enabled=editor.enabled && !blocked,destructive=true) { Text("Снять") } },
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
