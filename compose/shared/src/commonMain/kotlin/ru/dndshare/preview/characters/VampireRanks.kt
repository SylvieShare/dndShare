package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal enum class VampireRankKind(val field:String,val title:String,val single:String) {
    Disciplines("disciplines","Дисциплины","Дисциплина"),
    Backgrounds("backgrounds","Предыстории","Предыстория"),
}

internal data class RankTarget(val kind:VampireRankKind,val index:Int,val original:String)
internal typealias RankSelection = (RankTarget)->Unit

// Compact and desktop pages have different lifetimes. The sheet owns the open field.
@Composable
internal fun rememberVampireRanks(editor:SheetEditor):RankSelection {
    val saver=remember { listSaver<RankTarget?,String>(
        save={ if(it==null) emptyList() else listOf(it.kind.name,it.index.toString(),it.original) },
        restore={RankTarget(VampireRankKind.valueOf(it[0]),it[1].toInt(),it[2])},
    ) }
    var selected by rememberSaveable(editor.id,editor.owner,stateSaver=saver) { mutableStateOf<RankTarget?>(null) }
    selected?.takeIf { editor.canEdit }?.let { target ->
        val key=target.kind.field
        val current=editor.sheet.values.vampireRankEntry(key,target.index)
        val conflict=current==null || current.text("name")!=target.original
        var name by rememberSaveable(editor.id,target.kind.name,target.index,target.original) { mutableStateOf(target.original) }
        val close={ selected=null }
        FormDialog(onDismissRequest=close,title={ ShareHeading(target.kind.single+" · "+(target.index+1)) },
            text={
                Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    ShareLabeledField(name,{name=it.take(160)},"Название")
                    if(conflict) ShareHint("Название изменилось в другом окне. Откройте строку заново.")
                }
            },
            confirmButton={ ShareButton({
                editor.checked(close) {
                    val updated=editVampireRow(editor.sheet.values,key,target.index,name=name.trim())
                    listOf(SheetPatch(path=sheetPath("values",key),value=updated))
                }
            },enabled=editor.enabled && !conflict && name.trim()!=target.original) { Text("Сохранить") } },
            dismissButton={ ShareTextButton(close) { Text("Отмена") } })
    }
    return { selected=it }
}

@Composable
internal fun VampireGroupGrid(editor:SheetEditor,groups:IntRange) {
    ShareAdaptiveGrid(groups.toList(),252.dp,3,{it},gap=14.dp) { VampireGroups(editor,it..it) }
}

@Composable
internal fun Advantages(editor:SheetEditor,select:RankSelection) {
    ShareAdaptiveGrid(VampireRankKind.entries,310.dp,2,{it.field},gap=14.dp) {
        NamedRanks(editor,it,select)
    }
    ShareAdaptiveGrid(listOf(6,7),310.dp,2,{it},gap=14.dp) { VampireGroups(editor,it..it) }
}

@Composable
internal fun NamedRanks(editor:SheetEditor,kind:VampireRankKind,select:RankSelection) {
    val values=editor.sheet.values
    val rows=(0..4).map { values.vampireRankEntry(kind.field,it) }
    VampirePanel {
        VampireHeading(kind.title)
        // Preserve the five Vue positions, including gaps and ranks with no label.
        // Show a single free row until it receives a name or points.
        val used=(0..4).filter { index ->
            val row=rows[index] ?: return@filter false
            row.text("name").isNotBlank() || row["value"].number()!=0
        }
        val free=if (editor.canEdit) rows.indices.firstOrNull { rows[it]!=null && it !in used } else null
        if (rows.any { it==null }) ShareHint("Строки в другом формате сохранены без изменений.")
        else if (used.isEmpty() && free==null) ShareHint("Нет записей")
        for (index in used+listOfNotNull(free)) key(index) {
            val row=requireNotNull(rows[index])
            val name=row.text("name")
            ScoreLine(name,row["value"].number(),5,editor.enabled,
                description="${kind.single} ${index+1}",
                rename=if (editor.canEdit) ({select(RankTarget(kind,index,name))}) else null) {
                editor.set(listOf(kind.field),editVampireRow(values,kind.field,index,points=it))
            }
        }
    }
}

@Composable
internal fun VampireGroups(editor:SheetEditor,range:IntRange) {
    val values=editor.sheet.values
    for(index in range) {
        val (group,fields)=vtmPointGroups[index]
        VampirePanel {
            VampireHeading(group)
            for ((key,label) in fields) {
                val limit=if (index==7) 10 else 5
                val points=values[key].vampirePoints(limit)
                if (points==null) ShareValueRow(label,"Другой формат")
                else ScoreLine(label,points,limit,editor.enabled) {
                    editor.set(listOf(key),JsonPrimitive(it))
                }
            }
        }
    }
}

@Composable
private fun ScoreLine(
    label:String,score:Int,limit:Int,enabled:Boolean,description:String=label,
    rename:(()->Unit)?=null,change:(Int)->Unit,
) {
    val wide=LocalWindow.current==ShareWindow.Desktop
    val filled=Color(0xfffcbe24)
    val adding=rename!=null && label.isBlank() && score==0
    val title=label.ifBlank { if(adding) "Добавить" else "Без названия" }
    val caption: @Composable (Modifier)->Unit = { modifier ->
        Row(modifier.then(if(rename!=null) Modifier.clickable(enabled=enabled,onClickLabel="Изменить · $description") { rename() }
            else Modifier).heightIn(min=if(wide)28.dp else 36.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            if(adding) Icon(painterResource(Res.drawable.lucide_plus),null,Modifier.size(14.dp),tint=Share.colors.highlight)
            Text(title,Modifier.weight(1f,fill=false),fontSize=if(wide)12.sp else 14.sp,lineHeight=16.sp,
                color=if(label.isBlank())Share.colors.secondary else Share.colors.text,
                maxLines=2,overflow=TextOverflow.Ellipsis)
            if(rename!=null && !adding) Icon(painterResource(Res.drawable.lucide_pencil),null,Modifier.size(13.dp),tint=Share.colors.muted)
        }
    }
    val buttons: @Composable (Modifier)->Unit = { modifier ->
        Row(modifier) {
            for(i in 1..limit) {
                Box(Modifier.weight(1f).height(if(wide)28.dp else 36.dp)
                    .clip(CircleShape).clickable(enabled=enabled,role=Role.Button) { change(if(i==score) score-1 else i) }
                    .semantics { contentDescription=label.ifBlank { description }+" · $i из $limit";selected=i<=score },
                    contentAlignment=Alignment.Center) {
                    Box(Modifier.size(if(wide)14.dp else 18.dp)
                        .border(2.dp,if(i<=score)filled else Share.colors.outline,CircleShape)
                        .background(if(i<=score)filled else Color.Transparent,CircleShape))
                }
            }
        }
    }
    if(limit>5 && !wide) {
        caption(Modifier.fillMaxWidth())
        buttons(Modifier.widthIn(max=300.dp).fillMaxWidth())
    } else Row(Modifier.widthIn(max=if(limit>5) 432.dp else 540.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        caption(Modifier.weight(1f))
        val width=if(wide) (18*limit).dp else (29*limit).dp
        buttons(Modifier.fillMaxWidth(.48f).wrapContentWidth(Alignment.End).widthIn(max=width).fillMaxWidth())
    }
}
