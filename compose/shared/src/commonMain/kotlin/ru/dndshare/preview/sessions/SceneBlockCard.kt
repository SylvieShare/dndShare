package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class BlockReferences(
    val items:Map<Long,CatalogueItem> = emptyMap(),
    val materials:Map<Long,JsonObject> = emptyMap(),
    val world:JsonObject = JsonObject(emptyMap()),
) {
    fun reference(row:JsonObject):JsonObject? {
        val key=when (row.text("type")) {
            "material","image" -> return materials[row["materialId"].referenceId()]
            "npc" -> "npcs"
            "location" -> "locations"
            "quest" -> "quests"
            else -> return null
        }
        val id=row["data"].objectValue()["referenceId"].referenceId() ?: return null
        return world[key].arrayValue().filterIsInstance<JsonObject>().firstOrNull { it["id"].referenceId()==id }
    }
}

internal fun JsonObject.blockEntries():List<JsonObject> {
    val field=when (text("type")) {
        "combat" -> "creatures"
        "reward" -> "items"
        "list" -> "rows"
        else -> return emptyList()
    }
    return get("data").objectValue()[field].arrayValue().filterIsInstance<JsonObject>()
}

@Composable
internal fun blockReferences(story:Story,rows:List<JsonObject>):BlockReferences {
    val catalogue=LocalSpace.current.catalogue
    val types=rows.mapTo(mutableSetOf()) { it.text("type") }
    val ids=rows.flatMap { it.blockEntries() }.mapNotNull { it["itemId"].referenceId() }.toSet()
    val items=rememberRequest(story,ids) { catalogue.itemsByIds(ids).filterValues { !it.hidden } }
    val media=rememberRequest(story,rows) {
        if (types.none { it=="image" || it=="material" }) emptyMap() else
            story.materials()["materials"].arrayValue().filterIsInstance<JsonObject>().associateBy { it.recordId() }
    }
    val world=rememberRequest(story,rows) {
        if (types.none { it in setOf("npc","location","quest") }) JsonObject(emptyMap()) else story.world()
    }
    if (items.failure!=null || media.failure!=null || world.failure!=null) {
        ShareTextButton({ items.retry();media.retry();world.retry() }) { Text("Загрузить связанные записи ещё раз") }
    }
    return BlockReferences(items.value.orEmpty(),media.value.orEmpty(),world.value ?: JsonObject(emptyMap()))
}

internal fun blockHalfSize(row:JsonObject):Offset {
    val type=row.text("type")
    val width=(row.text("width").toFloatOrNull() ?: sceneBlockWidths[type]?.toFloat() ?: 300f).coerceIn(220f,640f)
    val entries=row.blockEntries().size.coerceIn(1,6)
    val body=when (type) {
        "image" -> 164
        "combat","reward" -> 42*entries
        "list" -> 39*entries
        "text" -> 22*(plain(row["data"].objectValue().text("text")).length/(width/8f).toInt()+1).coerceIn(1,7)
        else -> 108
    }
    return Offset(width/2f,(87+body)/2f)
}

@Composable
internal fun BlockCard(row:JsonObject,refs:BlockReferences,active:Boolean,modifier:Modifier) {
    val type=row.text("type")
    val tint=when(type) {
        "combat" -> Share.colors.danger
        "reward" -> speakerTint("#f5b94a")
        "image" -> Share.colors.success
        "text","location" -> speakerTint("#5cb0e8")
        else -> Share.colors.highlight
    }
    val ref=refs.reference(row)
    val icon=when(type) {
        "list" -> Res.drawable.lucide_list
        "combat" -> Res.drawable.lucide_swords
        "reward" -> Res.drawable.lucide_box
        "image" -> Res.drawable.lucide_image
        "npc" -> Res.drawable.lucide_user_round
        "location" -> Res.drawable.lucide_map
        "quest" -> Res.drawable.lucide_bookmark_check
        "material" -> if (ref?.text("kind") in setOf("image","map")) Res.drawable.lucide_image else Res.drawable.lucide_book_open
        else -> Res.drawable.lucide_scroll_text
    }
    ShareTile(modifier.border(1.dp,tint.copy(alpha=if(active) .94f else .43f),MaterialTheme.shapes.medium),
        selected=active,padding=PaddingValues(12.dp),gap=7.dp) {
        Row(horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(painterResource(icon),null,Modifier.size(20.dp),tint=tint)
            Column(Modifier.weight(1f)) {
                Text(blockLabels[type].orEmpty().uppercase(),color=tint,fontSize=10.sp,lineHeight=12.sp,fontWeight=FontWeight.Bold)
                val title=if (type=="image") row.recordTitle() else ref?.recordTitle() ?: row.recordTitle()
                Text(title,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.displayLarge.copy(
                    fontSize=22.sp,lineHeight=24.sp))
            }
        }
        HorizontalDivider(color=Share.colors.border)
        BlockContent(row,refs,false)
    }
}

@Composable
internal fun BlockContent(row:JsonObject,refs:BlockReferences,full:Boolean) {
    val type=row.text("type")
    val data=row["data"].objectValue()
    val ref=refs.reference(row)
    val all=row.blockEntries()
    val rows=if (full) all else all.take(6)
    when (type) {
        "list" -> for (line in dialogueRows(rows)) {
            val color=speakerTint(line.text("color"))
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                Text(line.text("left"),Modifier.weight(.33f),color=color,fontWeight=FontWeight.Bold,textAlign=TextAlign.End,
                    fontSize=13.sp,lineHeight=18.sp,maxLines=if(full)Int.MAX_VALUE else 2,overflow=TextOverflow.Ellipsis)
                Box(Modifier.fillMaxHeight().width(2.dp).background(color))
                Text(line.text("right"),Modifier.weight(.67f),fontSize=14.sp,lineHeight=18.sp,
                    maxLines=if(full)Int.MAX_VALUE else 2,overflow=TextOverflow.Ellipsis)
            }
        }
        "combat","reward" -> for (entry in rows) {
            val item=refs.items[entry["itemId"].referenceId()]
            val name=item?.name ?: entry.text("name")
            val url=item?.iconImageUrl ?: item?.coverImageUrl
            Row(Modifier.fillMaxWidth().heightIn(min=32.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),
                verticalAlignment=Alignment.CenterVertically) {
                if (url!=null) Artwork(url,name,Modifier.size(30.dp))
                else Icon(painterResource(if (type=="combat") Res.drawable.lucide_user_round else Res.drawable.lucide_box),
                    null,Modifier.size(22.dp),tint=Share.colors.muted)
                Text(name,Modifier.weight(1f),fontSize=14.sp,maxLines=if(full)5 else 1,overflow=TextOverflow.Ellipsis)
                if (entry["count"].number(1)>1) Text("× "+entry["count"].number(1),fontWeight=FontWeight.Bold,color=Share.colors.highlight)
            }
            if (full && entry.text("kind")=="simple") {
                ShareHint("КД "+entry.text("ac")+" · Хиты "+entry.text("hp")+" / "+entry.text("hpMax"))
                if (entry.text("description").isNotBlank()) Text(entry.text("description"))
            }
        }
        else -> {
            val url=ref?.let {
                if (it.text("kind") in setOf("image","map")) it.text("assetUrl") else it.text("imageUrl")
            }
            if (!url.isNullOrBlank()) Artwork(url,row.recordTitle(),Modifier.fillMaxWidth().height(
                if(full)220.dp else if(type=="image")154.dp else 62.dp))
            val text=listOf(data.text("text"),ref?.text("description").orEmpty(),ref?.text("content").orEmpty(),
                ref?.text("goal").orEmpty(),data.text("note")).filter(String::isNotBlank).joinToString("\n")
            if (text.isNotBlank()) {
                if (full) RichDescription(text) else Text(plain(text),fontSize=14.sp,lineHeight=19.sp,
                    maxLines=if (type=="text") 7 else 3,overflow=TextOverflow.Ellipsis)
            }
        }
    }
    if (type in setOf("list","combat","reward") && rows.isEmpty()) ShareHint("Нет записей")
    if (!full && all.size>rows.size) ShareHint("Ещё "+(all.size-rows.size))
}

@Composable
internal fun StoryTrail(state:StoryCanvasState,create:()->Unit,menu:()->Unit) {
    val chapter=state.chapter ?: return
    val scene=state.scene
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val roomy=maxWidth>=600.dp && maxHeight>=490.dp
        Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=5.dp)) {
            if (roomy) Row(horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                StoryNode(chapter,StoryKind.Chapter,false,Modifier.size(236.dp,156.dp)
                    .clickable(onClickLabel="К главам") { state.scene=null;state.chapter=null },1f)
                if (scene!=null) StoryNode(scene,StoryKind.Scene,true,Modifier.size(236.dp,156.dp)
                    .clickable(onClickLabel="К сценам") { state.scene=null },1f)
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                ShareTextButton({ if (scene!=null) state.scene=null else state.chapter=null }) {
                    Icon(painterResource(Res.drawable.lucide_arrow_left),null,Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (scene==null) "К главам" else "К сценам")
                }
                if (!roomy) Text((scene ?: chapter).recordTitle(),Modifier.weight(1f),fontSize=12.sp,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                else Spacer(Modifier.weight(1f))
                ShareIconButton(menu) { Icon(painterResource(Res.drawable.lucide_ellipsis),"Действия") }
                ShareIconButton(create) { Icon(painterResource(Res.drawable.lucide_plus),
                    if (scene==null) "Новая сцена" else "Новый блок",tint=Share.colors.highlight) }
            }
        }
    }
}
