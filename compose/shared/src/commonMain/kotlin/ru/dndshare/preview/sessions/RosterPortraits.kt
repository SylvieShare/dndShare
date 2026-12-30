package ru.dndshare.preview.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class PortraitGroup(val portrait:JsonObject,val count:Int) {
    val label get()=portrait.text("name")+if (count>1) " × $count" else ""
}

/** Only the supplied roster and bestiary are used, including for participants on another tab. */
internal class RosterPortraits(players:List<JsonObject>,private val items:Map<Long,CatalogueItem>) {
    private val byId=players.associateBy { it["charId"].referenceId() }
    private val byUuid=players.associateBy { it.text("charUuid") }

    fun portrait(row:JsonObject,group:Boolean=false):JsonObject {
        val npc=row.text("type")=="npc"
        val member=if (npc) null else row["charId"].referenceId()?.let(byId::get)
            ?: row.text("charUuid").takeIf { it.isNotBlank() }?.let(byUuid::get)
        val item=if (npc) items[row["itemId"].referenceId()] else null
        val name=row["override"].objectValue().text("name").ifBlank { row.text("name") }
        return buildJsonObject {
            put("kind",if (npc) "npc" else "character")
            put("name",if (!npc) member?.participantName() ?: name.ifBlank { "Персонаж" }
                else if (group && item!=null) item.name else name.ifBlank { item?.name ?: "Существо" })
            (member?.participantImage() ?: item?.iconImageUrl?.takeIf(String::isNotBlank) ?: item?.coverImageUrl?.takeIf { item.svg.isNullOrBlank() })?.let { put("imageUrl",it) }
            item?.svg?.let { put("svg",it) }
            if (!group) {
                put("color",if (npc) row.text("iconColor") else member?.text("color").orEmpty())
                if (npc) put("letter",row.text("markerLetter"))
            }
        }
    }

    fun groups(rows:List<JsonObject>):List<PortraitGroup> {
        val seen=mutableSetOf<String>()
        val groups=linkedMapOf<String,PortraitGroup>()
        for (row in rows) {
            val uid=row.text("uid")
            if (uid.isBlank() || !seen.add(uid)) continue
            val key=when {
                row.text("type")=="player" -> "player:"+(row["charId"].referenceId()?.toString()
                    ?: row.text("charUuid").ifBlank { uid })
                row["itemId"].referenceId()!=null -> "item:"+row.text("itemId")
                else -> "custom:"+row["override"].objectValue().text("name").ifBlank { row.text("name") }.trim().lowercase()
            }
            val previous=groups[key]
            groups[key]=previous?.copy(count=previous.count+1) ?: PortraitGroup(portrait(row,true),1)
        }
        return groups.values.toList()
    }
}

@Composable
internal fun RosterLead(art:RosterPortraits,row:JsonObject,title:String,selected:Boolean,compact:Boolean,toggle:()->Unit) {
    val target=remember(art,row) { art.portrait(row) }
    val color=colorFromHex(target.text("color"),Color.Transparent)
    val size=if (compact || LocalWindow.current==ShareWindow.Phone) 48.dp else 64.dp
    val down=row.text("position")=="dead" || row.text("type")=="npc" && row["hpCurrent"].number(1)==0
    Box(Modifier.width(48.dp).height(if (compact) 72.dp else 60.dp)
        .semantics { contentDescription="Выбрать · $title" }
        .toggleable(selected,role=Role.Checkbox,onValueChange={ toggle() }),contentAlignment=Alignment.Center) {
        if (color!=Color.Transparent) Box(Modifier.align(Alignment.CenterStart).width(4.dp).fillMaxHeight()
            .background(color,MaterialTheme.shapes.small))
        ShareCheckbox(selected,null)
    }
    Box(Modifier.padding(end=8.dp).size(size),contentAlignment=Alignment.Center) {
        Box(Modifier.alpha(if (down) .34f else 1f)) { TargetPortrait(target,size) }
        if (down) Icon(painterResource(Res.drawable.lucide_skull),if (row.text("position")=="dead") "Выбыл" else "Нет хитов",Modifier.size(26.dp),tint=Share.colors.text)
    }
}

/** Bound composition cost even if a GM selects the entire reserve. */
@Composable
internal fun PortraitStrip(art:RosterPortraits,rows:List<JsonObject>,size:Dp,limit:Int) {
    val groups=remember(art,rows) { art.groups(rows) }
    val shown=if (groups.size>limit) (limit-1).coerceAtLeast(1) else groups.size
    val hidden=groups.drop(shown).sumOf { it.count }
    Row(Modifier.clearAndSetSemantics {
        contentDescription=groups.take(shown).joinToString(", ") { it.label }+
            if (hidden>0) " Ещё $hidden" else ""
    },verticalAlignment=Alignment.CenterVertically) {
        for (group in groups.take(shown)) Box(Modifier.size(size)) {
            TargetPortrait(group.portrait,size)
            val overflow=limit==1 && hidden>0
            if (group.count>1 || overflow) Text(if (overflow) "+$hidden" else group.count.toString(),Modifier.align(Alignment.BottomEnd)
                .background(Share.colors.highlight,MaterialTheme.shapes.small).padding(horizontal=3.dp),
                fontSize=10.sp,lineHeight=12.sp,maxLines=1,fontWeight=FontWeight.Bold,color=Share.colors.background)
        }
        if (hidden>0 && limit>1) Box(Modifier.width(size),contentAlignment=Alignment.Center) {
            Text("+$hidden",fontSize=11.sp,fontWeight=FontWeight.SemiBold,maxLines=1,color=Share.colors.highlight)
        }
    }
}
