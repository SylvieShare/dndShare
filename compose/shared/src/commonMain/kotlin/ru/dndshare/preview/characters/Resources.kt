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
import androidx.compose.ui.draw.drawWithCache
import kotlin.math.sin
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

/** A charge belongs to its source entry. The same row is used in the sheet,
 * feature, action and equipment views without copying values into a UI model. */
@Composable
internal fun ChargeRow(editor:SheetEditor,derived:DndDerivedValues,resource:ResourceControl) {
    val color=colorFromHex(resourceDisplayColor(resource,derived.items),Share.colors.highlight)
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
                val color=colorFromHex(row.text("color_point"),Share.colors.highlight)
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

private fun inkOrb(center: Offset, radius: Float) = Path().apply {
    fun point(x: Float, y: Float) = center + Offset(x * radius, y * radius)
    fun curve(a: Offset, b: Offset, end: Offset) = cubicTo(a.x, a.y, b.x, b.y, end.x, end.y)
    moveTo(center.x - .08f * radius, center.y - radius)
    curve(point(.52f, -1.05f), point(.96f, -.61f), point(.99f, -.08f))
    curve(point(1.04f, .52f), point(.5f, .91f), point(.09f, .98f))
    curve(point(-.56f, 1.05f), point(-.96f, .58f), point(-1f, .07f))
    curve(point(-1.03f, -.41f), point(-.62f, -.95f), point(-.08f, -1f))
    close()
}

@Composable
internal fun ChargeOrb(
    label: String, color: Color, filled: Boolean, next: Int, maximum: Int,
    enabled: Boolean, hitSize: androidx.compose.ui.unit.Dp = 37.dp, select: (Int) -> Unit,
) {
    val fraction by animateFloatAsState(if (filled) 1f else 0f, tween(340))
    val clock = LocalDieClock.current
    Spacer(Modifier.size(hitSize).semantics {
        contentDescription = "$label · оставить $next из $maximum"
        stateDescription = if (filled) "Доступно" else "Потрачено"
    }.clickable(enabled = enabled, role = Role.Button) { select(next) }.padding(3.dp).drawWithCache {
        val radius = size.minDimension * .46f
        val center = size.center
        val shell = inkOrb(center, radius)
        val glass = Color(0xff171822)
        val r = radius - 2.dp.toPx()
        val bowl = inkOrb(center, r)
        val liquid = Path()
        val pigment = Brush.verticalGradient(listOf(lerp(color, Color.White, .35f), color, lerp(color, glass, .25f)))
        val stroke = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round)
        onDrawBehind {
            drawPath(shell, glass)
            drawPath(shell, lerp(Color(0xff545561), color, fraction * .82f), style = stroke)
            if (fraction > 0f) {
                val time = (clock?.seconds ?: 0f) + next * 1.3f
                val line = center.y + r - r * 1.82f * fraction
                val wave = r * .18f * sin(time * 1.7f)
                liquid.reset()
                liquid.moveTo(0f, line)
                liquid.cubicTo(size.width * .3f, line + wave, size.width * .7f, line - wave, size.width, line)
                liquid.lineTo(size.width, size.height)
                liquid.lineTo(0f, size.height)
                liquid.close()
                clipPath(bowl) {
                    drawPath(liquid, pigment)
                    drawPath(liquid, Color.White.copy(alpha = .65f), style = Stroke(.9.dp.toPx()))
                    if (fraction > .7f) {
                        val phase = time * .32f % 1f
                        drawCircle(Color.White.copy(alpha = .55f * sin(phase * 3.14159f).coerceIn(0f, 1f)),
                            r * .09f, center + Offset(.29f * r, (.72f - phase * 1.26f) * r))
                    }
                }
            }
            drawLine(Color.White.copy(alpha = .58f), center - Offset(.52f * r, .31f * r),
                center - Offset(.31f * r, .54f * r), r * .22f, StrokeCap.Round)
        }
    })
}
