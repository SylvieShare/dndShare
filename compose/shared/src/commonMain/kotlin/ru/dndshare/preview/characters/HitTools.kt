package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.animation.AnimatedVisibility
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

import kotlin.math.*

@Composable
internal fun HitTools(editor: SheetEditor,hp: JsonObject,maximum: Int) {
    val sheet = editor.sheet
    val current = hp["current"].number()
    val temporary = hp["temp"].number().coerceAtLeast(0)
    val base = hp["max"].objectValue()["base"].number(hp["max"].number())
    var expression by remember { mutableStateOf("") }
    val amount = remember(expression) { runCatching { arithmeticAmount(expression) }.getOrNull() }
    Counter("Текущие",current,0..maximum) { editor.edit { sheet.hpPatches(it,temporary,base) } }
    Counter("Временные",temporary,0..9999) { editor.edit { sheet.hpPatches(current,it,base) } }
    Counter("Базовый максимум",base,1..9999) { editor.edit { sheet.hpPatches(current,temporary,it) } }
    ShareLabeledField(expression,{ expression=it.take(200) },"Изменить хиты",hint="Например, 12 + 3")
    if (expression.isNotBlank()) ShareHint(if (amount==null) "Проверьте выражение." else "Итого · $amount")
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        for ((key,name) in listOf("damage" to "Урон","heal" to "Лечение","temp" to "Временные")) {
            val value = amount ?: 0
            ShareSecondaryButton({
                editor.checked({ expression="" }) {
                    when(key) {
                        "heal" -> sheet.hpPatches((current.toLong()+value).coerceAtMost(maximum.toLong()).toInt(),temporary,base)
                        "temp" -> sheet.hpPatches(current,max(temporary,value),base)
                        else -> sheet.hpPatches(max(0,current-max(0,value-temporary)),max(0,temporary-value),base)
                    }
                }
            },enabled=editor.enabled && value>0 && when(key) {
                "heal" -> current<maximum
                "temp" -> value>temporary && value<=9999
                else -> temporary>0 || current>0
            }) { Text(name) }
        }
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
    val history = hp["history"].arrayValue().filterIsInstance<JsonObject>()
    if (history.isNotEmpty()) {
        var open by remember { mutableStateOf(false) }
        ShareTextButton({ open=!open }) { Text("История максимума · " + history.size) }
        if (open) for (entry in history.asReversed()) ShareValueRow(when(entry.text("kind")) {
            "manual" -> "Вручную"
            "untracked" -> "Начальное значение"
            else -> entry.text("title").ifBlank { "Уровень " + entry.text("level") }
        },signed(entry["gain"].number()))
    }
}

@Composable
internal fun Wallet(editor: SheetEditor,metadata: HandbookMetadata) {
    val money = editor.sheet.values["money"].objectValue()
    val amounts = money["amounts"].objectValue()
    val names = metadata.suggests["17"].orEmpty().associate { it.id.toString() to it.value }
    val order = (walletCurrencyIds(money,metadata) + amounts.keys)
        .filter { it.toLongOrNull()?.let { id -> id>0 }==true }.distinct()
    var expanded by remember { mutableStateOf(false) }
    val summary = order.mapNotNull { id ->
        val value = runCatching { walletAmount(amounts, id) }.getOrNull()
        if (value == null || value == 0L) null
        else "$value " + (names[id] ?: "№$id")
    }.joinToString(" · ")
    ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
        onClick = if (order.isEmpty()) null else ({ expanded = !expanded })) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.Icon(painterResource(Res.drawable.lucide_coins), "Кошелёк",
                Modifier.size(20.dp), tint = Share.colors.muted)
            Text(summary.ifBlank { "Денег нет" }, Modifier.weight(1f))
            if (order.isNotEmpty()) Text(if (expanded) "−" else "+", color = Share.colors.muted)
        }
        AnimatedVisibility(expanded) { Column { CurrencyRows(editor, order, names) } }
    }
}

@Composable
internal fun CurrencyRows(editor:SheetEditor,order:List<String>,names:Map<String,String>) {
    val money=editor.sheet.values["money"].objectValue()
    val amounts=money["amounts"].objectValue()
    var selected by remember { mutableStateOf<String?>(null) }
    for (id in order) {
        val title = names[id] ?: listOf("Медные","Серебряные","Золотые","Электрум","Платиновые").getOrNull((id.toIntOrNull() ?: 0)-1) ?: "Монеты №$id"
        val value = runCatching { walletAmount(amounts,id) }.getOrNull()
        ShareValueRow(title,value?.toString() ?: "Проверьте значение",filled=true,
            onClick=if(editor.enabled && value!=null) ({ selected=id }) else null)
        if (selected==id && value!=null && editor.owner) key(id) {
            val original=remember { value }
            var expression by remember { mutableStateOf("") }
            var operation by remember { mutableIntStateOf(0) }
            val sum = remember(id,expression,operation,value) { runCatching {
                if (operation==2) arithmeticLongAmount(expression)
                else moneyCalculation(amounts,id,expression,if (operation==0) 1 else -1)
            } }
            ShareDialog(onDismissRequest={ selected=null },title={ ShareHeading(title) },
                text={
                    Column(Modifier.verticalScroll(rememberScrollState()).imePadding(),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                        ShareValueRow("Сейчас",value.toString())
                        if (original!=value) ShareHint("Баланс изменился. Откройте кошелёк заново.")
                        ScrollTabs(listOf("Добавить","Потратить","Задать"),operation) { operation=it }
                        ShareLabeledField(expression,{ expression=it.take(200) },"Количество",hint="Например, 3 × 15")
                        if (expression.isNotBlank()) sum.fold({ ShareValueRow("Станет",it.toString(),filled=true) },{
                            Text(it.message ?: "Проверьте выражение.",color=Share.colors.danger)
                        })
                    }
                },
                confirmButton={ ShareButton({
                    val next = JsonPrimitive(sum.getOrThrow())
                    if (money["amounts"] is JsonObject) editor.checked({ selected=null }) {
                        listOf(SheetPatch(path=sheetPath("values","money","amounts",id),value=next))
                    } else editor.checked({ selected=null }) {
                        listOf(SheetPatch(path=sheetPath("values","money"),value=JsonObject(money +
                            ("amounts" to JsonObject(mapOf(id to next))))))
                    }
                },enabled=editor.enabled && original==value && expression.isNotBlank() && sum.isSuccess && sum.getOrNull()!=value) { Text("Применить") } },
                dismissButton={ ShareTextButton({ selected=null }) { Text("Отмена") } })
        }
    }
}
