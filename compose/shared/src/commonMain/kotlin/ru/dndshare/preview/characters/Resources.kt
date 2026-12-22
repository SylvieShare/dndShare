package ru.dndshare.preview.characters

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal fun poolColor(value:String,fallback:Color):Color {
    val code=value.removePrefix("#").takeIf { it.length==6 }?.toIntOrNull(16)
    return if (code==null) fallback else Color(code or 0xff000000.toInt())
}

/** A charge belongs to its source entry. The same row is used in the sheet,
 * feature, action and equipment views without copying values into a UI model. */
@Composable
internal fun ChargeRow(editor:SheetEditor,derived:DndDerivedValues,resource:ResourceControl) {
    val color=poolColor(resourceDisplayColor(resource,derived.items),Share.colors.highlight)
    val recovery=derived.metrics.rest.pools[resource.key]?.label().orEmpty()
    val dawn=resource.dawnRule()
    val amount=resource.value
    val maximum=resource.total
    fun adjust(next:Int) {
        if (editor.enabled && next!=amount) editor.edit {
            resourceChangePatches(editor.sheet,resource,next,derived.items)
        }
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(resource.title.ifBlank { "Ресурс" }.uppercase(),Modifier.weight(1f),color=color,fontSize=12.sp,
                style=MaterialTheme.typography.titleSmall)
            ShareHint("$amount / $maximum")
        }
        val conditions=listOfNotNull(recovery.takeIf { it.isNotBlank() },when(dawn.text("mode")) {
            "roll" -> "Рассвет +"+dawn.text("formula")
            "full" -> "Рассвет"
            else -> null
        })
        if (conditions.isNotEmpty()) Text(conditions.joinToString(" · "),fontSize=11.sp,lineHeight=12.sp,color=Share.colors.muted)
        if (maximum in 1..30) FlowRow {
            for (p in 1..maximum) key(p) {
                val filled=p<=amount
                val next=resourcePosition(resource,p)
                ChargeOrb(resource.title, color, filled, next, maximum, editor.enabled, select = ::adjust)
            }
        } else if (editor.owner && maximum>30) Counter("Осталось",amount,0..maximum,::adjust)
    }
}

@Composable
internal fun ResourceRows(editor:SheetEditor,derived:DndDerivedValues) {
    val sheet=editor.sheet
    val pools=remember(derived) { resourceList(sheet,derived.items,derived.metrics.rest.pools) }
    var manage by remember { mutableStateOf(false) }
    val wide=LocalWindow.current==ShareWindow.Desktop
    if (wide || pools.all.isNotEmpty()) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Kicker("Ресурсы") }
            if (editor.owner) ShareIconButton({ manage=true },Modifier.size(32.dp),enabled=editor.enabled) {
                Icon(painterResource(Res.drawable.lucide_pencil),"Изменить ресурсы",Modifier.size(18.dp))
            }
        }
    } else if (editor.owner) {
        ShareTextButton({ manage=true },enabled=editor.enabled) { Text("+ Добавить ресурс") }
    }
    if (pools.shown.isEmpty() && (wide || pools.all.isNotEmpty() || !editor.owner))
        ShareHint(if (pools.all.isEmpty()) "Нет активных ресурсов" else "Все ресурсы скрыты в этой панели")
    for ((row,_) in inventoryInstances(sheet)) {
        if (row["params"].objectValue()["magic"].objectValue()["last_charge_check"].objectValue().text("status")=="pending")
            LastCharge(editor,row.text("uid"))
    }
    for (resource in pools.shown) key(resource.key) { ChargeRow(editor,derived,resource) }
    if (manage) ResourceSettings(editor,pools) { manage=false }
}

@Composable
private fun ResourceSettings(editor:SheetEditor,pools:ResourceList,close:()->Unit) {
    val initial=remember { runCatching { ResourceDraft.read(editor.sheet) }.getOrNull() }
    if (initial==null) {
        ShareDialog(onDismissRequest=close,title={ ShareHeading("Неизвестный формат ресурсов") },
            text={ Text("Откройте лист на сайте. Данные не изменены.") },
            confirmButton={ ShareTextButton(close) { Text("Закрыть") } })
        return
    }
    var draft by remember { mutableStateOf(initial) }
    var removing by remember { mutableStateOf<Int?>(null) }
    var focus by remember { mutableIntStateOf(-1) }
    val checks=remember(draft,editor.sheet) { runCatching { draft.changes(editor.sheet) } }
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Ресурсы") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            SectionHeading("Свои ресурсы",draft.rows.size)
            for ((i,row) in draft.rows.withIndex()) {
                fun set(field:String,value:JsonPrimitive) { draft=draft.update(i,field,value) }
                fun move(next:Int) {
                    draft=draft.move(i,next)
                    focus=next
                }
                val name=row.text("title").ifBlank { "Без названия" }
                val color=poolColor(row.text("color_point"),Share.colors.highlight)
                ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,padding=PaddingValues(10.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(name,Modifier.weight(1f),color=color)
                        ShareIconButton({ focus=if (focus==i) -1 else i }) {
                            Icon(painterResource(Res.drawable.lucide_pencil),"Изменить · "+name,Modifier.size(16.dp))
                        }
                        ShareIconButton({ removing=i }) {
                            Icon(painterResource(Res.drawable.lucide_trash),"Удалить · "+name,Modifier.size(16.dp))
                        }
                    }
                    if (i==focus) {
                        ShareLabeledField(row.text("title"),{ set("title",JsonPrimitive(it)) },"Название")
                        Tint(row.text("color_point")) { set("color_point",JsonPrimitive(it)) }
                        Counter("Максимум",row["total"].number().coerceAtLeast(0),0..Int.MAX_VALUE) { set("total",JsonPrimitive(it)) }
                        for ((field,label) in listOf("short_rest" to "Короткий отдых","long_rest" to "Длинный отдых")) {
                            ShareValueRow(label,"",trailing={ ShareSwitch(row[field]==JsonPrimitive(true),{ set(field,JsonPrimitive(it)) }) })
                        }
                        if (draft.rows.size>1) Row {
                            ShareTextButton({ move(i-1) },enabled=i>0) { Text("Выше") }
                            ShareTextButton({ move(i+1) },enabled=i<draft.rows.lastIndex) { Text("Ниже") }
                        }
                    } else ShareHint(row["value"].number().toString()+" / "+row["total"].number())
                }
            }
            ShareSecondaryButton({ draft=draft.add();focus=draft.rows.lastIndex }) { Text("+ Ресурс") }
            val other=pools.all.filterNot { it.key.startsWith("manual:") }
            if (other.isNotEmpty()) SectionHeading("Из листа",other.size)
            for (pool in other) {
                val visible=(draft.visibility[pool.key] as? JsonPrimitive)?.booleanOrNull ?: (pool in pools.shown)
                ShareValueRow(pool.title,"",trailing={ ShareSwitch(visible,{ draft=draft.show(pool,it) }) })
            }
            checks.exceptionOrNull()?.let { ShareHint(it.message.orEmpty()) }
        }
    },confirmButton={ ShareButton({
        checks.getOrNull()?.let { editor.apply(it,close) }
    },enabled=editor.enabled && !checks.getOrNull().isNullOrEmpty()) { Text("Сохранить") } },
        dismissButton={ ShareTextButton(close) { Text("Отмена") } })
    removing?.let { i ->
        ShareDialog(onDismissRequest={ removing=null },title={ ShareHeading("Удалить ресурс?") },
            text={ Text(draft.rows[i].text("title").ifBlank { "Без названия" }) },
            confirmButton={ ShareButton({ draft=draft.remove(i);focus=-1;removing=null },destructive=true) { Text("Удалить") } },
            dismissButton={ ShareTextButton({ removing=null }) { Text("Отмена") } })
    }
}

@Composable
internal fun ChargeOrb(
    label: String, color: Color, filled: Boolean, next: Int, maximum: Int,
    enabled: Boolean, hitSize: androidx.compose.ui.unit.Dp = 37.dp, select: (Int) -> Unit,
) {
    val fraction by animateFloatAsState(if (filled) 1f else 0f,tween(340))
    Canvas(Modifier.size(hitSize).semantics {
        contentDescription=label+" · оставить "+next+" из "+maximum
        stateDescription=if (filled) "Доступно" else "Потрачено"
    }.clickable(enabled=enabled,role=Role.Button) { select(next) }.padding(3.dp)) {
        val radius=size.minDimension*.47f
        val glass=Color(0xff171822)
        val rim=lerp(Color(0xff474958),color,fraction*.82f)
        drawCircle(glass,radius)
        drawCircle(rim,radius,style=Stroke(1.35.dp.toPx()))
        val r=radius-2.dp.toPx()
        if (fraction>0f) {
            val bowl=Path().apply { addOval(Rect(center,r)) }
            val line=center.y+r-2*r*fraction
            clipPath(bowl) {
                drawRect(Brush.verticalGradient(listOf(lerp(color,Color.White,.45f),color,lerp(color,glass,.35f)),
                    startY=line,endY=center.y+r+1f),Offset(0f,line),Size(size.width,size.height))
                drawLine(Color.White.copy(alpha=.6f),Offset(0f,line),Offset(size.width,line),1.dp.toPx())
                if (fraction>.7f) drawCircle(Color.White.copy(alpha=.44f),r*.09f,center+Offset(.29f*r,.26f*r))
            }
        }
        drawCircle(Color.White.copy(alpha=.5f),r*.2f,center-Offset(.35f*r,.38f*r))
    }
}
