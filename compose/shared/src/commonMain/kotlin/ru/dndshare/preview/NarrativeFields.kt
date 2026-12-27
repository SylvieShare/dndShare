package ru.dndshare.preview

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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

internal fun speakerTint(value:String):Color {
    val rgb=value.removePrefix("#").takeIf { it.length==6 }?.toLongOrNull(16) ?: 0x7c5cff
    return Color((0xff000000L or rgb).toInt())
}

internal fun List<JsonObject>.updated(index:Int,entry:JsonObject?) = mapIndexedNotNull { i,current ->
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

internal suspend fun Catalogue.sessionOptions(context:GameContext,type:Long,term:String,limit:Int):List<CatalogueItem> {
    val local=offline(context.sourceId)?.takeUnless { needsRefresh(context.sourceId) }
    if (local!=null) return local.filter(context.sourceVersionId,type,term).take(limit)
    return buildList {
        while (size<limit) {
            val batch=page(context,type,term,null,size,30)
            addAll(batch)
            if (batch.size<30) break
        }
    }.filter { it.typeId==type && !it.hidden }.distinctBy { it.id }
}

@Composable
internal fun NarrativeCatalogue(context:GameContext?,combat:Boolean,close:()->Unit,maxCount:Int=if(combat)20 else 999,add:(CatalogueItem,Int)->Unit) {
    val repo=LocalSpace.current.catalogue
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
                if (selected!=null) Counter("Количество",amount,1..maxCount) { amount=it }
                val result=rememberRequest(context,term,type,limit) {
                    if (term.isNotBlank()) delay(250)
                    repo.sessionOptions(context,type,term,limit)
                }
                Loaded(result) { choices ->
                    if (choices.isEmpty()) ShareHint("Нет подходящих записей.")
                    for (item in choices) ShareTile(Modifier.fillMaxWidth(),selected=selected?.id==item.id,
                        onClick={ selected=item },padding=PaddingValues(8.dp)) {
                        Row(horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
                            val url=item.iconImageUrl ?: item.coverImageUrl
                            if (url!=null) Artwork(url,item.name,Modifier.size(36.dp))
                            Text(item.name,Modifier.weight(1f))
                        }
                    }
                    if (choices.size==limit) ShareTextButton({ limit+=30 }) { Text("Показать ещё") }
                }
            }
        }
    },confirmButton={ ShareButton({ selected?.let { add(it,amount) } },enabled=selected!=null) { Text("Добавить") } },
        dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}

@Composable
internal fun DialogueLine(line: JsonObject, full: Boolean = true) {
    val color=speakerTint(line.text("color"))
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        Text(line.text("left"),Modifier.weight(.33f),color=color,fontWeight=FontWeight.Bold,textAlign=TextAlign.End,
            fontSize=13.sp,lineHeight=18.sp,maxLines=if(full)Int.MAX_VALUE else 2,overflow=TextOverflow.Ellipsis)
        Box(Modifier.fillMaxHeight().width(2.dp).background(color))
        Text(line.text("right"),Modifier.weight(.67f),fontSize=14.sp,lineHeight=18.sp,
            maxLines=if(full)Int.MAX_VALUE else 2,overflow=TextOverflow.Ellipsis)
    }
}
