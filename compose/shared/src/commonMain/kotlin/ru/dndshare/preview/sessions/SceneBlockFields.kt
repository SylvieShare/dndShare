package ru.dndshare.preview.sessions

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
    if (catalogue) NarrativeCatalogue(sessionContext(session),combat,{ catalogue=false }) { item,amount ->
        update(appendSceneEntry(rows,item,combat,amount))
        catalogue=false
    }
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
