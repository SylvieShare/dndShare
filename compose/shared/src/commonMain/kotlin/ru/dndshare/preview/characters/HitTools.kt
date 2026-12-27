package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*


@Composable
internal fun HitTools(editor:SheetEditor,derived:DndDerivedValues,eventSession:String?) {
    val hp=editor.sheet.values["hp"].objectValue()
    val maximum=derived.hpMaximum()
    val sheet = editor.sheet
    val current = hp["current"].number()
    val temporary = hp["temp"].number().coerceAtLeast(0)
    val base = hp["max"].objectValue()["base"].number(hp["max"].number())
    val pools = sheet.hitPools()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SheetHealth(hp, maximum, false) {}
        Spacer(Modifier.weight(1f))
        MaximumHistory(derived,maximum,base)
    }
    if (!editor.owner) {
        for (pool in pools) ShareValueRow("Кость к"+pool.sides,pool.remaining.toString()+" / "+pool.total)
        return
    }
    if (current<=0) {
        HorizontalDivider(color=Share.colors.border)
        ShareHeading("Спасброски от смерти")
        for ((field,title) in listOf("ds_success" to "Успехи","ds_failure" to "Провалы")) {
            val marks = hp[field].number()
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(title,Modifier.weight(1f))
                for (n in 1..3) ShareChip(n<=marks,{
                    editor.edit {
                        val next = deathSaveChange(hp,field,n)
                        next.filter { (k,v) -> hp[k]!=v }.map { (k,v) ->
                            SheetPatch(path=sheetPath("values","hp",k),value=v)
                        }
                    }
                },enabled=editor.enabled) { Text(n.toString()) }
            }
        }
        ShareHint("Третий успех восстанавливает 1 хит и сбрасывает обе шкалы.")
    }
    SheetCalculator(editor.enabled, Int.MAX_VALUE.toLong()) { amount, clear ->
        val value = amount?.toInt() ?: 0
        val damage=sheet.healthChange(HealthOperation.Damage,value,maximum)
        val healing=sheet.healthChange(HealthOperation.Heal,value,maximum)
        val temp=sheet.healthChange(HealthOperation.Temporary,value,maximum)
        fun apply(change:HealthChange?) {
            if (change!=null) editor.checked(clear,metadata=change.metadata(eventSession)) { change.patches }
        }
        CalculatorAction("Урон",Share.colors.danger,damage?.let {
            "→ "+it.current+if (it.temporary>0) " +"+it.temporary else ""
        },damage!=null) { apply(damage) }
        CalculatorAction("Лечение",Share.colors.success,healing?.let { "→ "+it.current },healing!=null) { apply(healing) }
        CalculatorAction("Временные",Share.colors.info,temp?.let { "→ +"+it.temporary },temp!=null) { apply(temp) }
    }
    if (pools.isNotEmpty()) {
        HorizontalDivider(color = Share.colors.border)
        ShareHint("Доступные кости хитов")
        for (pool in pools) Row(verticalAlignment = Alignment.CenterVertically) {
            SystemDie(pool.sides, 30.dp, tint = Share.colors.success)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                ShareCounter("Из " + pool.total, pool.remaining, 0..pool.total, enabled = editor.enabled) { next ->
                    editor.set(listOf("hp", "hitDice"), sheet.withHitPoolRemaining(pool, next))
                }
            }
        }
    }
    var settings by remember { mutableStateOf(false) }
    ShareValueRow("Настройка хитов", if (settings) "Свернуть" else "Изменить",
        onClick = { settings = !settings })
    if (settings) {
        Counter("Текущие", current, 0..maximum) { editor.edit { sheet.hpPatches(it, temporary, base) } }
        Counter("Временные", temporary, 0..9999) { editor.edit { sheet.hpPatches(current, it, base) } }
        Counter("Базовый максимум", base, 0..9999) { editor.edit { sheet.hpPatches(current, temporary, it) } }
        val original = remember(hp["max"]) { ScoreDraft.read(hp["max"]) }
        if (original != null) {
            var draft by remember(original) { mutableStateOf(original) }
            StatBonusFields(draft, editor.enabled) { draft = it }
            if (draft !== original) ShareButton({
                editor.set(listOf("hp", "max"), draft.save())
            }, enabled = editor.enabled && draft.total?.let { it in 0L..9999L } == true) { Text("Сохранить бонусы") }
        }
    }
}

@Composable
private fun MaximumHistory(derived:DndDerivedValues,maximum:Int,base:Int) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.heightIn(min=38.dp).clickable(onClickLabel="История максимума хитов") { open=true },
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Column(horizontalAlignment=Alignment.End) {
                Text("Максимум $maximum",color=Share.colors.highlight,fontWeight=FontWeight.SemiBold,fontSize=13.sp,lineHeight=16.sp)
                if (maximum!=base) Text("База $base · "+signed(maximum-base),color=Share.colors.secondary,
                    fontSize=11.sp,lineHeight=14.sp)
            }
            Icon(painterResource(Res.drawable.lucide_clock_3),null,Modifier.size(17.dp),tint=Share.colors.highlight)
        }
        if (open) ShareActionMenu({open=false},anchor=ShareMenuAnchor.End,width=310.dp,
            header={ Box(Modifier.padding(10.dp)) { ShareHeading("Максимум хитов") } },
            footer={ ShareMenuDivider();ShareValueRow("Итого",maximum.toString(),Modifier.padding(horizontal=10.dp)) }) {
            val history=remember(derived) { derived.healthHistory() }
            for (row in history) Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=7.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                val item=row.item
                if (item?.iconImageUrl!=null) Artwork(item.iconImageUrl,item.name,Modifier.size(32.dp),handbook=true,fit=true)
                Column(Modifier.weight(1f)) {
                    Text(row.label,fontWeight=FontWeight.SemiBold)
                    if (row.source.isNotBlank()) ShareHint(row.source)
                }
                Text(signed(row.amount),color=if (row.amount<0) Share.colors.danger else Share.colors.success,
                    fontWeight=FontWeight.Bold)
            }
        }
    }
}
