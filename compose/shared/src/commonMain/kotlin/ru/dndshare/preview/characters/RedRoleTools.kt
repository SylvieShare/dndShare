package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun RoleTools(actor:RedPlay,editor:SheetEditor,role:JsonObject,meta:JsonObject?,
                       allowed:Boolean,roll:(JsonObject)->Unit) {
    val type=role.text("key")
    val rank=role["rank"].number()
    val benefits=meta?.get("benefits").arrayValue().getOrNull(rank-1).arrayValue()
    var expanded by remember { mutableStateOf(false) }
    if (benefits.isNotEmpty()) {
        ShareTextButton({expanded=!expanded}) { Text(if(expanded)"Скрыть подробности" else "Возможности ранга") }
        if(expanded) for (value in benefits) ShareHint(value.jsonPrimitive.content)
    }
    when (type) {
        "rockerboy","lawman","media" -> if(editor.owner) {
            val label=when(type) {
                "media" -> "Достоверность публикации"
                "lawman" -> "Вызвать подкрепление"
                else -> "Харизматичное влияние"
            }
            ShareSecondaryButton({ roll(buildJsonObject {
                put("kind","role")
                put("roleKey",type)
                if (type=="media") put("mode","publication")
                put("title",label)
            }) },enabled=allowed && rank>0) { Text(label) }
        }
        "tech" -> WorkshopControls(actor,editor,allowed,roll)
        "medtech" -> MedtechControls(actor,editor,role,allowed,roll)
        "nomad","exec" -> RoleRecords(actor,editor,role)
    }
    val notes=role.text("notes")
    var draft by remember(notes) { mutableStateOf(notes) }
    if (editor.owner) {
        ShareField(draft,{ draft=it },Modifier.fillMaxWidth(),label={ Text("Заметки роли") },minLines=2)
        if (draft!=notes) ShareSecondaryButton({
            editor.edit { actor.updateRole(role,"notes",JsonPrimitive(draft)) }
        },enabled=editor.enabled) {Text("Сохранить заметки")}
    } else if (notes.isNotBlank()) Text(notes)
}

@Composable
private fun WorkshopControls(actor:RedPlay,editor:SheetEditor,allowed:Boolean,roll:(JsonObject)->Unit) {
    if (!editor.owner) return
    var item by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("fabrication") }
    var skill by remember { mutableStateOf("basic-tech") }
    val options=remember(actor.catalogue) { actor.catalogue.filter { it.value.facts["price"].number()>0 }
        .map { (key,row) -> key to (row.name+" · "+row.facts["price"].number()+" eb") }.sortedBy { it.second } }
    Kicker("Мастерская")
    ChooseRow("Предмет",options,listOf(item)) { item=it }
    ChooseRow("Работа",roleCosts("tech").keys.map { it to redRoleLabels.getValue(it) },listOf(mode)) { mode=it }
    ChooseRow("Навык",workshopSkills.mapNotNull { key -> actor.core.byKey[key]?.let {key to it.text("name")} },
        listOf(skill)) { skill=it }
    actor.workshop(item,mode)?.let { plan ->
        val price=plan.materials.toString().removeSuffix(".0")
        ShareValueRow("Сложность "+plan.dv,plan.time)
        ShareHint("Материалы · $price €$. Списание и выдачу предмета отмечает ведущий.")
        ShareHint("При провале материалы сохраняются. На попытку уходит половина времени.")
        if (mode=="upgrade" && actor.catalogue[item]?.redKind=="vehicle")
            ShareHint("Для модернизации транспорта расчётная цена — 1 000 €$.")
        ShareButton({ roll(actor.workshopCheck(item,skill,mode)) },enabled=allowed) {Text("Проверка работы")}
    }
}

@Composable
private fun MedtechControls(actor:RedPlay,editor:SheetEditor,role:JsonObject,allowed:Boolean,roll:(JsonObject)->Unit) {
    val choices=role["choices"].objectValue()
    val knowledge=choices["pharmaceuticals"].number()
    val known=choices["knownRecipes"].arrayValue().mapNotNull { it.jsonPrimitive.contentOrNull }.toSet()
    val medical=knowledge+choices["cryosystem"].number()
    Kicker("Медицина")
    for ((key,name,value) in listOf(Triple("surgery","Хирургия",2*choices["surgery"].number()),
        Triple("medical-tech","Медицинские технологии",medical))) {
        ShareValueRow(name,value.toString(),filled=true,onClick=if (allowed && value>0) ({
            roll(buildJsonObject { put("kind","medicine");put("mode",key);put("title",name) })
        }) else null)
    }
    ShareValueRow("Изученные рецепты",known.size.toString()+" / "+knowledge)
    val options=actor.catalogue.filter { it.value.redRecipe() }
    for (key in (options.keys+known).distinct()) {
        val record=options[key]
        val active=key in known
        val title=record?.name ?: key
        if (!editor.owner && !active) continue
        HorizontalDivider(color=Share.colors.border)
        val status=when {
            active && editor.owner -> "Убрать рецепт"
            active -> "Изучен"
            known.size>=knowledge -> "Нет мест"
            else -> "Изучить"
        }
        ShareValueRow(title,status,filled=active,
            onClick=if (editor.owner && editor.enabled && (active || known.size<knowledge))
                ({ editor.edit { actor.toggleRecipe(role,key) } }) else null)
        record?.data?.text("description")?.takeIf(String::isNotBlank)?.let { ShareHint(plain(it)) }
        if (active && record==null) ShareHint("Рецепт недоступен в текущем справочнике.")
        if (editor.owner && active && record!=null) {
            ShareSecondaryButton({ roll(buildJsonObject {
                put("kind","manufacture-medicine")
                put("entryUid",key)
                put("title","Изготовление · $title")
                put("dv",13)
            }) },enabled=allowed && actor.cash>=200 && knowledge>0) {Text("Изготовить · 200 €$")}
        }
    }
    if (editor.owner && knowledge>0) {
        ShareHint("За час при успехе (DV 13) получится доз · $medical. При провале материалы расходуются.")
        if (actor.cash<200) ShareHint("На материалы не хватает ${200-actor.cash} €$.")
    }
}

@Composable
private fun RoleRecords(actor:RedPlay,editor:SheetEditor,role:JsonObject) {
    val vehicle=role.text("key")=="nomad"
    val limit=role["rank"].number().let { if (vehicle) it else redTeamLimit(it) }
    val rows=role[if(vehicle)"vehicles" else "team"].arrayValue().filterIsInstance<JsonObject>()
    val options=actor.catalogue.filter { it.value.redKind=="vehicle" && !it.value.hidden }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    var adding by remember { mutableStateOf(false) }
    ShareValueRow(if(vehicle)"Семейный автопарк" else "Команда",rows.size.toString()+" / "+limit)
    fun label(row:JsonObject)=if(vehicle) options[row.text("key")]?.name ?: row.text("key") else row.text("name")
    for (row in rows) {
        val stat=if(vehicle) "SDP "+row["sdp"].number() else "Лояльность "+row["loyalty"].number()
        ShareValueRow(label(row),stat,filled=true,onClick=if(editor.enabled) ({ selected=row }) else null)
        row.text(if(vehicle)"upgrades" else "notes").takeIf(String::isNotBlank)?.let {Text(it)}
    }
    if(editor.owner && rows.size<limit) ShareSecondaryButton({ adding=true },enabled=editor.enabled) {
        Text(if(vehicle)"Добавить транспорт" else "Добавить сотрудника")
    }
    if (!vehicle) ShareHint("Начальная лояльность · 1d6 + 1. Между сессиями максимум 10. Поручения проверяет ведущий.")
    val old=selected
    if(!adding && old==null) return
    val original=remember { role }
    var name by remember { mutableStateOf(old?.text(if(vehicle)"key" else "name").orEmpty()) }
    var amount by remember { mutableStateOf(if(vehicle) old?.get("sdp").number().toString()
        else old?.get("loyalty").number(2).toString()) }
    var notes by remember { mutableStateOf(old?.text(if(vehicle)"upgrades" else "notes").orEmpty()) }
    var remove by remember { mutableStateOf(false) }
    val valid=amount.toIntOrNull() in (if(vehicle)0..1000 else -100..100) && name.isNotBlank()
    fun close() { selected=null;adding=false }
    ShareDialog(onDismissRequest=::close,title={ ShareHeading(if(vehicle)"Транспорт" else "Сотрудник") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (role!=original) ShareHint("Роль изменилась. Откройте запись заново.")
            else if(remove) Text("Убрать запись из списка?")
            else {
                if (vehicle && old==null) ChooseRow("Транспорт",options.map { it.key to it.value.name },listOf(name)) {
                    name=it;amount=options[it]?.facts?.get("sdp").number().toString()
                } else if (vehicle) Text(label(requireNotNull(old)))
                else ShareLabeledField(name,{name=it},"Имя и должность",Modifier.fillMaxWidth())
                ShareLabeledField(amount,{amount=it.take(5)},if(vehicle)"Текущий SDP" else "Лояльность",Modifier.fillMaxWidth())
                ShareField(notes,{notes=it},Modifier.fillMaxWidth(),minLines=3,label={Text(if(vehicle)"Модификации" else "Заметки")})
                if(old!=null) ShareTextButton({remove=true}) {Text("Убрать из списка",color=Share.colors.danger)}
            }
        }
    },confirmButton={ShareButton({
        editor.checked(::close) { actor.roleRecord(original,old,name,amount.toIntOrNull() ?: 0,notes,remove) }
    },enabled=editor.enabled && role==original && (valid || remove)) {Text(if(remove)"Убрать" else "Сохранить")}},
        dismissButton={ShareTextButton(::close) {Text("Отмена")}})
}
