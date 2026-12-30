package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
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
internal fun ChargeRow(editor: SheetEditor, derived: DndDerivedValues, resource: ResourceControl, actionTitle: String? = null,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    val color=colorFromHex(resourceDisplayColor(resource,derived.items),Share.colors.highlight)
    val amount=resource.value
    val maximum=resource.total
    fun adjust(next:Int) {
        editor.changeResource(resource,next,derived.items)
    }
    Column(modifier,verticalArrangement=Arrangement.spacedBy(3.dp)) {
        if (actionTitle == null || !resource.title.equals(actionTitle, ignoreCase = true)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(resource.title.ifBlank { "Ресурс" }.uppercase(), Modifier.weight(1f), color = color,
                    fontSize = 12.sp, style = MaterialTheme.typography.titleSmall)
                if (actionTitle == null) RecoveryIcons(derived, listOf(resource))
                Spacer(Modifier.width(8.dp))
                ShareHint("$amount / $maximum")
            }
        }
        if (maximum in 1..30) FlowRow {
            for (p in 1..maximum) key(p) {
                val filled=p<=amount
                val next=resourcePosition(resource,p)
                ChargeOrb(resource.title, color, filled, next, maximum, editor.enabled, select = ::adjust)
            }
        } else if (editor.canEdit && maximum>30) Counter("Осталось",amount,0..maximum,::adjust)
    }
}

@Composable
internal fun ResourceRows(editor: SheetEditor, derived: DndDerivedValues, pools: ResourceList, edit: () -> Unit) {
    val sheet = editor.sheet
    for ((row,_) in inventoryInstances(sheet)) {
        if (row["params"].objectValue()["magic"].objectValue()["last_charge_check"].objectValue().text("status")=="pending")
            LastCharge(editor,row.text("uid"))
    }
    if (pools.shown.isEmpty()) return
    ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(10.dp), gap = 5.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Kicker("Ресурсы") }
            if (editor.canEdit) ShareIconButton(edit, Modifier.size(32.dp), enabled = editor.enabled) {
                Icon(painterResource(Res.drawable.lucide_pencil), "Изменить ресурсы", Modifier.size(18.dp))
            }
        }
        for (resource in pools.shown) key(resource.key) { ChargeRow(editor, derived, resource) }
    }
}

@Composable
internal fun ResourceSettings(editor:SheetEditor,pools:ResourceList,close:()->Unit) {
    var draft by remember { mutableStateOf(ResourceDraft.read(editor.sheet)) }
    var removing by remember { mutableStateOf<Int?>(null) }
    var focus by remember { mutableIntStateOf(-1) }
    val checks=remember(draft,editor.sheet) { runCatching { draft.changes(editor.sheet) } }
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Ресурсы") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            SectionHeading("Свои ресурсы",draft.rows.size)
            if (!draft.canEditRows) ShareHint("Формат списка ресурсов не поддерживается. Список останется без изменений.")
            PreservedRowsHint(draft.preserved)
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
            if (draft.canEditRows) ShareSecondaryButton({ draft=draft.add();focus=draft.rows.lastIndex }) { Text("+ Ресурс") }
            val other=pools.all.filterNot { it.key.startsWith("manual:") }
            if (other.isNotEmpty()) SectionHeading("Из листа",other.size)
            if (other.any { !draft.supportsVisibility(it) })
                ShareHint("Недоступные переключатели используют другой формат и останутся без изменений.")
            for (pool in other) {
                val visible=(draft.visibility[pool.key] as? JsonPrimitive)?.booleanOrNull ?: (pool in pools.shown)
                ShareValueRow(pool.title,"",trailing={ ShareSwitch(visible,{ draft=draft.show(pool,it) },enabled=draft.supportsVisibility(pool)) })
            }
            checks.exceptionOrNull()?.let { ShareHint(it.message.orEmpty()) }
        }
    },confirmButton={ ShareButton({
        checks.getOrNull()?.let { editor.apply(it,close) }
    },enabled=editor.enabled && !checks.getOrNull().isNullOrEmpty()) { Text("Сохранить") } },
        dismissButton={ ShareTextButton(close) { Text("Отмена") } })
    removing?.let { i ->
        ShareConfirmation("Удалить ресурс?",draft.rows[i].text("title").ifBlank { "Без названия" },
            "Удалить","Отмена",{ removing=null },destructive=true) {
            draft=draft.remove(i);focus=-1;removing=null
        }
    }
}

@Composable
internal fun ChargeOrb(
    label: String, color: Color, filled: Boolean, next: Int, maximum: Int,
    enabled: Boolean, hitSize: androidx.compose.ui.unit.Dp = 37.dp, select: (Int) -> Unit,
) {
    ResourceOrb(color,Modifier.size(hitSize).semantics {
        contentDescription = "$label · оставить $next из $maximum"
        stateDescription = if (filled) "Доступно" else "Потрачено"
    }.clickable(enabled = enabled, role = Role.Button) { select(next) }.padding(3.dp),filled,next,ambient=true)
}
