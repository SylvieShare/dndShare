package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal fun prepareBlock(fields:JsonObject,previous:JsonObject?):JsonObject {
    val type=fields.text("type")
    val data=fields["data"].objectValue()
    val content = if (type=="list" && (previous==null || data!=previous["data"])) {
        val lines=data["rows"].arrayValue().filterIsInstance<JsonObject>()
            .filter { it.text("left").isNotBlank() || it.text("right").isNotBlank() }
            .map { JsonObject(it+mapOf("left" to JsonPrimitive(it.text("left").trim()),"right" to JsonPrimitive(it.text("right").trim()))) }
        JsonObject(data+("rows" to JsonArray(dialogueRows(lines))))
    } else data
    val fallback=when (type) {
        "combat" -> "Новый бой"
        "reward" -> "Новая награда"
        "list" -> "Новый диалог"
        "image" -> "Новое изображение"
        else -> blockLabels[type] ?: "Блок"
    }
    return JsonObject(fields+mapOf("title" to JsonPrimitive(fields.text("title").trim().ifBlank { fallback }),
        "data" to content))
}

internal fun speakerTint(value:String):Color {
    val rgb=value.removePrefix("#").takeIf { it.length==6 }?.toLongOrNull(16) ?: 0x7c5cff
    return Color((0xff000000L or rgb).toInt())
}

private fun List<JsonObject>.updated(index:Int,entry:JsonObject?) = mapIndexedNotNull { i,current ->
    if (i==index) entry else current
}

@Composable
internal fun DialogueFields(entries:List<JsonObject>,update:(List<JsonObject>)->Unit) {
    val rows=remember(entries) { dialogueRows(entries.ifEmpty { listOf(JsonObject(emptyMap())) }) }
    val speakers=rows.map { it.text("left").trim() }.filter(String::isNotBlank).distinctBy(::speakerKey)
    var palette by remember { mutableStateOf<Int?>(null) }
    for ((index,row) in rows.withIndex()) {
        val name=row.text("left")
        fun change(field:String,text:String) {
            val value=if (field=="left" && speakerKey(name)!=speakerKey(text)) JsonObject(row-"color") else row
            update(dialogueRows(rows.updated(index,JsonObject(value+(field to JsonPrimitive(text))))))
        }
        ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,gap=6.dp) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                ShareIconButton({ palette=if(palette==index)null else index },enabled=name.isNotBlank()) {
                    Box(Modifier.size(20.dp).background(speakerTint(row.text("color")),CircleShape))
                }
                ShareField(name,{ change("left",it.take(200)) },Modifier.weight(1f),singleLine=true,label={ Text("Говорит") })
                ShareTextButton({ palette=null;update(rows.updated(index,null)) },enabled=rows.size>1 || row.isNotEmpty()) { Text("Убрать") }
            }
            if (palette==index && name.isNotBlank()) FlowRow {
                for (value in speakerPalette) ShareIconButton({ update(dialogueRows(rows,name,value));palette=null }) {
                    Box(Modifier.size(24.dp).background(speakerTint(value),CircleShape))
                }
            }
            val hints=speakers.filter { it.startsWith(name.trim(),true) && speakerKey(it)!=speakerKey(name) }.take(5)
            if (hints.isNotEmpty()) FlowRow {
                for (hint in hints) ShareTextButton({ change("left",hint) }) { Text(hint) }
            }
            ShareField(row.text("right"),{ change("right",it.take(20000)) },Modifier.fillMaxWidth(),
                minLines=2,label={ Text("Реплика") })
            if (rows.size>1) Row {
                for ((step,label) in listOf(-1 to "Выше",1 to "Ниже")) ShareTextButton({
                    val next=rows.toMutableList()
                    next.add(index+step,next.removeAt(index))
                    palette=null
                    update(next)
                },enabled=index+step in rows.indices) { Text(label) }
            }
        }
    }
    ShareSecondaryButton({ update(rows+JsonObject(emptyMap())) }) { Text("Добавить реплику") }
}

@Composable
internal fun SceneEntries(session:Campaign,combat:Boolean,rows:List<JsonObject>,update:(List<JsonObject>)->Unit) {
    val repo=LocalSpace.current.catalogue
    val ids=rows.mapNotNull { it["itemId"].referenceId() }.toSet()
    val items=rememberRequest(ids,repo) { repo.itemsByIds(ids) }
    var manual by remember { mutableStateOf<Int?>(null) }
    var catalogue by remember { mutableStateOf(false) }
    val limit=if (combat) 20 else 999
    for ((index,row) in rows.withIndex()) {
        val item=items.value?.get(row["itemId"].referenceId())
        val simple=row.text("kind")=="simple"
        val name=item?.name ?: row.text("name")
        ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,gap=5.dp) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                val url=item?.iconImageUrl ?: item?.coverImageUrl
                if (url!=null) Artwork(url,name,Modifier.size(36.dp))
                Text(name,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                if (simple) ShareTextButton({ manual=index }) { Text("Изменить") }
                ShareTextButton({ update(rows.updated(index,null)) }) { Text("Убрать") }
            }
            if (simple) ShareHint("КД "+row.text("ac")+" · Хиты "+row.text("hp")+" / "+row.text("hpMax"))
            Counter("Количество",row["count"].number(1).coerceIn(1,limit),1..limit) {
                update(rows.updated(index,JsonObject(row+("count" to JsonPrimitive(it)))))
            }
        }
    }
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        ShareSecondaryButton({ catalogue=true }) { Text(if (combat) "Из бестиария" else "Добавить предмет") }
        if (combat) ShareSecondaryButton({ manual=rows.size }) { Text("Своё существо") }
    }
    manual?.let { index ->
        SimpleCreatureDialog(rows.getOrNull(index),{ manual=null }) {
            update(if (index==rows.size) rows+it else rows.updated(index,it))
            manual=null
        }
    }
    if (catalogue) BlockCatalogue(session,combat,{ catalogue=false }) { item,amount ->
        update(appendSceneEntry(rows,item,combat,amount))
        catalogue=false
    }
}

@Composable
private fun BlockCatalogue(session:Campaign,combat:Boolean,close:()->Unit,add:(CatalogueItem,Int)->Unit) {
    val repo=LocalSpace.current.catalogue
    val fallback=LocalEdition.current?.takeIf { it.sourceId==session.systemId &&
        (session.rulesVersion.isNullOrBlank() || it.version==session.rulesVersion) }
    val context=if (session.systemId!=null && session.sourceVersionId!=null)
        GameContext(requireNotNull(session.systemId),session.systemName.orEmpty(),requireNotNull(session.sourceVersionId),session.rulesVersion.orEmpty())
        else fallback
    var term by remember { mutableStateOf("") }
    var amount by remember { mutableIntStateOf(1) }
    var type by remember { mutableLongStateOf(if (combat) 6L else 2L) }
    var selected by remember(term,type) { mutableStateOf<CatalogueItem?>(null) }
    var limit by remember(term,type) { mutableIntStateOf(30) }
    ShareDialog(onDismissRequest=close,title={ ShareHeading(if (combat) "Бестиарий" else "Награда") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            if (context==null) ShareHint("Выберите игровую систему и редакцию сессии.") else {
                if (!combat) ChooseRow("Раздел",listOf("2" to "Предметы","1" to "Оружие","10" to "Снаряжение"),
                    listOf(type.toString())) { type=it.toLong() }
                SearchField(term,"Название") { term=it }
                if (selected!=null) Counter("Количество",amount,1..(if(combat)20 else 999)) { amount=it }
                val result=rememberRequest(context,term,type,limit) {
                    if (term.isNotBlank()) delay(250)
                    val local=repo.offline(context.sourceId)?.takeUnless { repo.needsRefresh(context.sourceId) }
                    if (local!=null) local.filter(context.sourceVersionId,type,term).take(limit) else buildList {
                        while (size<limit) {
                            val batch=repo.page(context,type,term,null,size,30)
                            addAll(batch)
                            if (batch.size<30) break
                        }
                    }
                }
                Loaded(result) { found ->
                    val choices=found.filter { it.typeId==type && !it.hidden }.distinctBy { it.id }
                    if (choices.isEmpty()) ShareHint("Нет подходящих записей.")
                    for (item in choices) ShareTile(Modifier.fillMaxWidth(),selected=selected?.id==item.id,
                        onClick={ selected=item },padding=PaddingValues(8.dp)) {
                        Row(horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
                            val url=item.iconImageUrl ?: item.coverImageUrl
                            if (url!=null) Artwork(url,item.name,Modifier.size(36.dp))
                            Text(item.name,Modifier.weight(1f))
                        }
                    }
                    if (found.size==limit) ShareTextButton({ limit+=30 }) { Text("Показать ещё") }
                }
            }
        }
    },confirmButton={ ShareButton({ selected?.let { add(it,amount) } },enabled=selected!=null) { Text("Добавить") } },
        dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}

@Composable
private fun SimpleCreatureDialog(previous:JsonObject?,close:()->Unit,save:(JsonObject)->Unit) {
    val source=previous ?: JsonObject(emptyMap())
    var name by remember { mutableStateOf(source.text("name")) }
    var ac by remember { mutableStateOf(source.text("ac")) }
    var hp by remember { mutableStateOf(source.text("hp")) }
    var maximum by remember { mutableStateOf(source.text("hpMax")) }
    var count by remember { mutableIntStateOf(source["count"].number(1).coerceIn(1,20)) }
    var note by remember { mutableStateOf(source.text("description")) }
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Существо") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ShareField(name,{ name=it.take(200) },Modifier.fillMaxWidth(),singleLine=true,label={ Text("Имя") })
            ShareField(ac,{ ac=it.filter(Char::isDigit).take(2) },Modifier.fillMaxWidth(),singleLine=true,label={ Text("Класс доспеха") })
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                ShareField(hp,{
                    hp=it.filter(Char::isDigit).take(4)
                    if ((hp.toIntOrNull() ?: 0)>(maximum.toIntOrNull() ?: 0)) maximum=hp
                },Modifier.weight(1f),singleLine=true,label={ Text("Хиты") })
                ShareField(maximum,{ maximum=it.filter(Char::isDigit).take(4) },Modifier.weight(1f),singleLine=true,label={ Text("Максимум") })
            }
            Counter("Количество",count,1..20) { count=it }
            ShareField(note,{ note=it.take(2000) },Modifier.fillMaxWidth(),minLines=2,label={ Text("Описание") })
        }
    },confirmButton={ ShareButton({
        save(simpleCreature(name,ac.toIntOrNull() ?: 0,hp.toIntOrNull() ?: 0,
            maximum.toIntOrNull() ?: 0,count,note,previous))
    },enabled=name.isNotBlank()) { Text("Сохранить") } },dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}
