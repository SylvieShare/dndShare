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
internal fun RedGear(actor:RedPlay,editor:SheetEditor,hp:RedHealth,ready:Boolean,combat:Boolean=false,roll:(JsonObject)->Unit) {
    var buying by remember { mutableStateOf<Boolean?>(null) }
    var selected by remember { mutableStateOf<String?>(null) }
    val rows = if (combat) actor.entries.filter { row ->
        val item = actor.catalogue[row.text("key")]
        row["equipped"]==JsonPrimitive(true) || item?.redKind in setOf("armor","weapon")
    } else actor.entries
    if (!combat) RedMoney(actor,editor)
    if (editor.owner) FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        ShareButton({ buying=true },enabled=editor.enabled) { Text("Купить") }
        ShareSecondaryButton({ buying=false },enabled=editor.enabled) { Text("Получить") }
    }
    SectionHeading(if (combat) "Снаряжение" else "Предметы",rows.size)
    val spaces = actor.spaces.associate { it.text("uid") to it.text("name") }
    if (rows.isEmpty()) ShareHint("Нет предметов.")
    for (row in rows) {
        val record = actor.catalogue[row.text("key")]
        val uid = row.text("uid")
        val equipped = row["equipped"]==JsonPrimitive(true)
        ShareTile(Modifier.fillMaxWidth(),selected=equipped,onClick={ selected=uid }) {
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                if (record?.iconImageUrl!=null) HandbookArtwork(record.iconImageUrl,record.name)
                Column(Modifier.weight(1f)) {
                    Text(record?.name ?: row.text("key"),fontWeight=FontWeight.Bold)
                    val hint = listOfNotNull(spaces[row.text("spaceUid")],"Экипировано".takeIf { equipped })
                    if (hint.isNotEmpty()) ShareHint(hint.joinToString(" · "))
                }
                ShareHint("× " + row["count"].number(1))
            }
            val armor=remember(actor,row) { actor.armorTracks(row) }
            if (armor.isNotEmpty()) ShareHint(armor.joinToString("   ") { it.summary })
            val weapon=remember(actor,row) { actor.weapon(row) }
            if (weapon!=null) key(uid) { RedWeaponControls(weapon,editor,hp,ready,roll) }
            if (equipped) RedBonusSwitches(actor,editor,row,false)
        }
        if (selected==uid) key(uid) {
            val original=remember { row }
            val stale=original!=row
            val armor=actor.armorTracks(row)
            val armorChanges=remember { mutableStateMapOf<String,Int>() }
            var count by remember { mutableStateOf(row.text("count")) }
            var wearing by remember { mutableStateOf(equipped) }
            var home by remember { mutableStateOf(row.text("spaceUid")) }
            var confirm by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            val linked = row.text("linkedCyberUid").isNotBlank()
            fun save(amount: Int) {
                val changes = runCatching { actor.adjust(uid,amount,wearing,home.takeIf { it in spaces },armorChanges) }
                changes.onFailure { error=it.message }
                changes.onSuccess { editor.apply(it) { selected=null } }
            }
            ShareDialog(onDismissRequest={ selected=null },
                title={ ShareHeading(record?.name ?: row.text("key")) },text={
                    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        record?.data?.text("description")?.takeIf { it.isNotBlank() }?.let { RichDescription(it) }
                        if (editor.owner) {
                            if (record?.redKind in setOf("drug","pharmaceutical")) {
                                var assisted by remember { mutableStateOf(false) }
                                if (record?.redKind=="pharmaceutical" && actor.roles.none { it.text("key")=="medtech" })
                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                        ShareCheckbox(assisted,{ assisted=it })
                                        Text("Помогает медтехник")
                                    }
                                ShareButton({
                                    val plan=runCatching { hp.consume(uid,assisted) }
                                    plan.onFailure { error=it.message }
                                    plan.onSuccess { editor.apply(it) { selected=null } }
                                },enabled=editor.enabled && row["count"].number()>0) { Text("Применить предмет") }
                            }
                            if (stale) ShareHint("Предмет изменился. Откройте его заново.")
                            for (track in armor) {
                                val value=armorChanges[track.key] ?: track.value
                                val label=if(track.shield) "HP щита" else track.label+" · износ"
                                ShareHint(track.copy(value=value).summary)
                                Counter(label,value,0..maxOf(track.maximum,track.value)) {
                                    armorChanges[track.key]=it.coerceAtMost(track.maximum)
                                }
                            }
                            ShareLabeledField(count,{ count=it.filter(Char::isDigit).take(6) },"Количество",enabled=!linked)
                            if (spaces.isNotEmpty()) ChooseRow("Где хранится",spaces.toList(),listOf(home)) { home=it }
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text("Экипировано",Modifier.weight(1f))
                                ShareSwitch(wearing,{ wearing=it })
                            }
                            if (confirm && row["loaded"].number()>0) ShareHint("Оставшиеся патроны вернутся в исходный запас.")
                            if (!linked) ShareTextButton({ if (confirm) save(0) else confirm=true },enabled=editor.enabled && !stale) {
                                Text(if(confirm) "Подтвердить удаление" else "Убрать из инвентаря",color=Share.colors.danger)
                            }
                        } else ShareValueRow("Количество",count)
                        error?.let { Text(it,color=Share.colors.danger) }
                    }
                },confirmButton={
                    if (editor.owner) ShareButton({ save(count.toInt()) },
                        enabled=editor.enabled && !stale && count.toIntOrNull() in 1..100000) { Text("Сохранить") }
                },dismissButton={ ShareTextButton({ selected=null }) { Text("Закрыть") } })
        }
    }
    buying?.let { buy ->
        var query by remember { mutableStateOf("") }
        val list = remember(query,actor.catalogue) {
            actor.catalogue.values.filter {
                it.redKind in redKinds && (!combat || it.redKind=="weapon" || it.redKind=="armor") &&
                    (it.name+" "+it.nameEn.orEmpty()).contains(query.trim(),ignoreCase=true)
            }.sortedBy { it.name.lowercase() }
        }
        var chosen by remember { mutableStateOf<CatalogueItem?>(null) }
        val item = chosen
        val price = item?.facts?.text("price")?.toDoubleOrNull()?.toInt()
        ShareDialog(onDismissRequest={ buying=null },title={ ShareHeading(if (buy) "Покупка" else "Получить от мастера") },
            text={
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    if (buy) ShareHint("Доступно · " + actor.cash + " €$")
                    if (item==null) {
                        SearchField(query,"Название предмета") { query=it }
                        if (list.isEmpty()) ShareHint("Нет подходящих предметов.")
                        androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max=390.dp)) {
                            items(list.size) { i ->
                                val next = list[i]
                                val amount = next.facts.text("price")
                                ShareValueRow(next.name,if (buy && amount.isNotBlank()) "$amount €$" else "›",
                                    filled=true,onClick={ chosen=next })
                            }
                        }
                    } else {
                        ShareTitle(item.name,style=MaterialTheme.typography.titleMedium)
                        if (buy) ShareValueRow("Цена",price?.let { "$it €$" } ?: "Не указана")
                        ShareValueRow("Количество",item.facts.text("quantity").ifBlank { "1" })
                        if (buy && price!=null && price>actor.cash) ShareHint("Не хватает евробаксов.")
                        ShareTextButton({ chosen=null }) { Text("Выбрать другой предмет") }
                    }
                }
            },
            confirmButton={
                if (item!=null) ShareButton({
                    editor.checked({ buying=null }) { actor.acquire(item,buy) }
                },enabled=editor.enabled && (!buy || price in 0..actor.cash)) { Text(if (buy) "Купить" else "Получить") }
            },dismissButton={ ShareTextButton({ buying=null }) { Text("Отмена") } })
    }
}

@Composable
private fun RedMoney(actor: RedPlay,editor: SheetEditor) {
    var expanded by remember { mutableStateOf(false) }
    ShareTile(Modifier.fillMaxWidth()) {
        ShareValueRow("На счету",actor.cash.toString()+" €$",filled=true)
        ShareTextButton({ expanded=!expanded }) { Text(if (expanded) "Свернуть" else "Расходы и доходы") }
        if (expanded) {
            for ((type,label) in listOf("housing" to "Жильё","lifestyle" to "Образ жизни")) {
                val current = type+"-"+actor.economy.text(type+"Key")
                val rows = actor.catalogue.values.filter { it.redKind==type }.map {
                    val price = it.facts.text(if (type=="housing") "rent" else "monthlyCost")
                    it.redKey to (it.name+" · "+price+" €$")
                }
                if (editor.enabled && rows.isNotEmpty()) ChooseRow(label,rows,listOf(current)) { key ->
                    editor.edit { actor.living(actor.catalogue.getValue(key)) }
                } else ShareValueRow(label,actor.catalogue[current]?.name ?: "—")
            }
            val monthly = actor.monthly()
            if (editor.owner && monthly!=null && monthly>0) {
                var confirm by remember { mutableStateOf(false) }
                ShareSecondaryButton({
                    if (confirm) editor.checked({ confirm=false }) { actor.transaction(-monthly,"Жильё и образ жизни") }
                    else confirm=true
                },enabled=editor.enabled && actor.cash>=monthly) {
                    Text((if (confirm) "Подтвердить" else "Оплатить месяц") + " · $monthly €$")
                }
                if (confirm) ShareTextButton({ confirm=false }) { Text("Отмена") }
            }
            if (editor.owner) {
                var name by remember { mutableStateOf("") }
                var amount by remember { mutableStateOf("") }
                val delta = amount.toIntOrNull() ?: 0
                ShareLabeledField(name,{ name=it.take(160) },"Назначение")
                ShareLabeledField(amount,{ amount=it.take(10) },"Сумма в евробаксах",hint="Доход +, расход −")
                ShareButton({ editor.checked({ name="";amount="" }) { actor.transaction(delta,name) } },
                    enabled=editor.enabled && name.isNotBlank() && delta!=0 && delta in -100000000..100000000 &&
                        actor.cash.toLong()+delta in 0..1000000000L) { Text("Записать операцию") }
            }
            for (record in actor.economy["ledger"].arrayValue().takeLast(15).asReversed()) {
                ShareValueRow(record.objectValue().text("name"),signed(record.objectValue()["amount"].number())+" €$")
            }
        }
    }
}

@Composable
internal fun RedBonusSwitches(actor: RedPlay,editor: SheetEditor,row: JsonObject,implant: Boolean) {
    val record = actor.catalogue[row.text("key")] ?: return
    for (bonus in record.facts["bonuses"].arrayValue().filterIsInstance<JsonObject>()) {
        if (bonus["conditional"]!=JsonPrimitive(true)) continue
        val target = bonus.text("target")
        val enabled = JsonPrimitive(target) in row["enabledBonuses"].arrayValue()
        val name = actor.core.byKey[target.substringAfter("skill:")]?.text("name") ?: target.substringAfter(":")
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(name+" "+signed(bonus["value"].number()),Modifier.weight(1f))
            ShareSwitch(enabled,{ editor.edit { actor.bonus(row.text("uid"),target,implant) } },enabled=editor.enabled)
        }
    }
}
