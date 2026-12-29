package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.Alignment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

internal val elementNames = linkedMapOf("link" to "Ссылка", "dice" to "Бросок","calculation" to "Расчёт",
    "item" to "Справочник","suggest" to "Словарь","stat" to "Показатель")

internal fun formulaAtom(kind: String, raw: String, title: String, original: RichAtom?): RichAtom {
    val formula = raw.trim()
    val payload = original?.payload.orEmpty().toMutableMap()
    payload["formula"] = JsonPrimitive(formula)
    val label = when (kind) {
        "dice" -> {
            require(formula.length in 1..80) { "Формула броска должна содержать от 1 до 80 символов." }
            require(parseDiceTerms(formula).any { it.sides!=null }) { "Добавьте кость в формулу." }
            rollDice(formula) { 1 }
            if (title.isBlank()) payload.remove("label") else payload["label"]=JsonPrimitive(title.trim())
            title.ifBlank { formula }
        }
        "calculation" -> {
            richFormula(formula)
            payload["label"] = JsonPrimitive(title.trim())
            CalculationContext().label(formula)
        }
        else -> error("Неизвестный тип формулы.")
    }
    return RichAtom(kind,JsonObject(payload),label).also { it.html() }
}

internal fun RichAtom.diceCaption():String {
    val formula=payload.text("formula")
    val display=payload.text("average").takeIf { it.isNotBlank() }?.let { "$formula или $it" } ?: formula
    return payload.text("label").ifBlank { label.takeUnless { it==formula || it==display }.orEmpty() }
}

internal fun editedDice(formula:String,title:String,average:String,original:RichAtom?):RichAtom {
    val atom=formulaAtom("dice",formula,title.trim(),original)
    val raw=average.trim().replace(',','.')
    val number=raw.toDoubleOrNull()?.takeIf { it.isFinite() }
    require(raw.isEmpty() || number!=null) { "Среднее значение должно быть числом." }
    val payload=atom.payload.toMutableMap()
    if (number==null) payload.remove("average")
    else payload["average"]=if (number.toInt().toDouble()==number) JsonPrimitive(number.toInt()) else JsonPrimitive(number)
    val expression=atom.payload.text("formula")+(payload["average"]?.let { " или $it" } ?: "")
    val label=if (title.isBlank()) expression else title.trim()+": "+expression
    return atom.copy(payload=JsonObject(payload),label=label).also { it.html() }
}

@Composable
internal fun RichElementDialog(
    kind: String, original: RichAtom?, selection: String, close: () -> Unit, apply: (RichAtom) -> Unit,
) {
    if (kind == "link") {
        var address by remember { mutableStateOf(original?.payload?.text("href").orEmpty()) }
        var label by remember { mutableStateOf(original?.label ?: selection) }
        FormDialog(onDismissRequest = close, title = { ShareHeading("Ссылка DnD Share") }, scrollable = true, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareLabeledField(label, { label = it }, "Текст ссылки")
                ShareLabeledField(address, { address = it }, "Адрес")
                if (address.isNotBlank() && appPath(address.trim()) == null) ShareHint("Укажите ссылку на страницу DnD Share")
            }
        }, confirmButton = {
            ShareButton({
                val href = address.trim()
                apply(RichAtom("link", buildJsonObject { put("href", href) }, label.ifBlank { href }))
            }, enabled = appPath(address.trim()) != null) { Text("Применить") }
        }, dismissButton = { ShareTextButton(close) { Text("Отмена") } })
        return
    }
    var formula by remember { mutableStateOf(original?.payload?.text("formula") ?: selection.take(400)) }
    var name by remember { mutableStateOf(when (kind) {
        "calculation" -> original?.payload?.text("label").orEmpty()
        "dice" -> original?.diceCaption().orEmpty()
        "stat" -> original?.label ?: selection.take(120)
        else -> original?.label?.takeUnless { it==formula }.orEmpty()
    }) }
    var stat by remember { mutableStateOf(original?.payload?.text("stat") ?: "hp") }
    var average by remember { mutableStateOf(original?.payload?.text("average").orEmpty()) }
    val math = kind == "dice" || kind == "calculation"
    val candidate = remember(formula,name,stat,average) {
        runCatching {
            when {
                kind=="dice" -> editedDice(formula,name,average,original)
                math -> formulaAtom(kind,formula,name,original)
                kind == "stat" && name.isNotBlank() -> RichAtom("stat",buildJsonObject { put("stat",stat) },name)
                else -> null
            }
        }
    }
    FormDialog(onDismissRequest=close,title={ ShareHeading(elementNames[kind].orEmpty()) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (math || kind=="stat") {
                    ShareLabeledField(name,{ name = it.take(120) },"Подпись")
                    if (math) {
                        ShareField(formula,{ formula=it.take(if(kind=="dice")80 else 400) },
                            Modifier.fillMaxWidth(),label = { Text("Формула") },maxLines=4,
                            placeholder = { Text(if (kind=="dice") "2d6 + 3" else "max(1, casting_mod)") })
                        if (formula.isNotBlank()) candidate.exceptionOrNull()?.let { ShareHint(it.message ?: "Проверьте формулу.") }
                        if (kind=="dice") {
                            ShareLabeledField(average,{ average=it.take(32) },"Среднее значение",
                                hint="Необязательно",keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                            candidate.getOrNull()?.let { atom ->
                                val roll=remember(atom) { richRoll(atom.payload,atom.label) }
                                if (roll!=null) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical=6.dp),
                                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                    DiceExpression(roll.expression,compact=true)
                                    if (atom.payload["average"]!=null) {
                                        ShareHint("или")
                                        ShareTitle(atom.payload.text("average"))
                                    }
                                }
                            }
                        }
                        if (kind=="calculation") {
                            if (candidate.isSuccess && formula.isNotEmpty()) Text(CalculationContext().equation(formula))
                            ShareHint("Функции min, max, floor и ceil. Нажмите на показатель, чтобы добавить его.")
                            richFormulaVariables.forEach { (key,title) ->
                                ShareTextButton({ if (formula.length + key.length <= 400) formula += key }) { Text(title) }
                            }
                        }
                    } else ChooseRow("Показатель",listOf("hp" to "Хиты","ac" to "Класс доспеха"),listOf(stat)) { stat=it }
                } else ReferenceSearch(kind,original,selection,apply)
            }
        },
        confirmButton = {
            if (math || kind=="stat") ShareButton({ candidate.getOrNull()?.let(apply) },
                enabled=candidate.getOrNull()!=null) { Text(if (original==null) "Вставить" else "Сохранить") }
        },
        dismissButton = { ShareTextButton(close) { Text("Назад") } })
}

@Composable
private fun ReferenceSearch(kind: String, original: RichAtom?, selection: String, apply: (RichAtom) -> Unit) {
    val catalogue = LocalSpace.current.catalogue
    val game = LocalEdition.current ?: return
    var query by remember { mutableStateOf(if (original == null) selection.take(80) else "") }
    val term = query.trim()
    val dictionary = kind=="suggest"
    var group by remember { mutableStateOf(original?.payload?.text("typeId")?.toLongOrNull()) }
    val updated by catalogue.revision.collectAsState()
    if (dictionary) {
        val listing = rememberRequest(catalogue, game, updated, cache = { catalogue.localIndex(game) }) {
            catalogue.handbookIndex(game)
        }
        Loaded(listing) { index ->
            val selected = index.dictionaries.firstOrNull { it.id==group }
            if (selected == null) {
                for (row in index.dictionaries) ShareTextButton({ group = row.id }) { Text(row.name) }
            } else ShareValueRow("Словарь",selected.name,filled=true,onClick={ group = null })
        }
        if (group==null) return
    }
    ShareLabeledField(query,{ query=it.take(100) },"Поиск")
    if (!dictionary && term.isBlank()) return
    val type = group
    val rows = rememberRequest(catalogue, game, type, term, updated) {
        delay(300)
        if (type != null) {
            val words = catalogue.handbookDictionary(game.sourceId, type)
            words.filter { it.value.contains(term,true) }.take(30).map { it.id to it.value }
        } else {
            val local = catalogue.offline(game.sourceId)
            val entries = local?.filter(game.sourceVersionId,null,term) ?: catalogue.page(game,null,term,null,0,30)
            entries.take(30).map { it.id to it.name }
        }
    }
    Loaded(rows) { results ->
        if (results.isEmpty()) ShareHint("Ничего не найдено.")
        results.forEach { (id,title) ->
            ShareTextButton({ apply(RichAtom(kind,buildJsonObject {
                put("id",id)
                if (type != null) put("typeId",type)
            },title)) }) { Text(title) }
        }
    }
}
