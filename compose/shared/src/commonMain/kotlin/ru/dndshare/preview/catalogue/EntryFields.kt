package ru.dndshare.preview.catalogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private val numbers = setOf("int","integer","number","float","decimal")
private val choices = setOf("suggest","suggest_array","item","item_array","option_array","enum_array","enum","select")

private fun JsonObject.caption() = text("name").ifBlank { text("label").ifBlank { text("key") } }
internal fun JsonObject.fixed() = get("readonly") == JsonPrimitive(true) || get("readOnly") == JsonPrimitive(true)
internal fun JsonObject.children() = get("fields").arrayValue().filterIsInstance<JsonObject>()
private fun JsonObject.required() = get("required") == JsonPrimitive(true)
private fun JsonElement?.emptyField() = this == null || this == JsonNull || (this is JsonArray && isEmpty()) ||
    (this is JsonPrimitive && content.isBlank()) || (this is JsonObject && isEmpty())

internal fun validateForm(schema: List<JsonObject>,values: JsonObject,depth: Int = 0, prefix: String = "",type:Long=0L,root:JsonObject=values): String? {
    if (depth > 10) return null
    for (field in schema) {
        val key = field.text("key")
        val path = if (prefix.isEmpty()) key else "$prefix.$key"
        if (key.isBlank() || field.fixed() || !field.shownInEditor(values,type,path,root)) continue
        val current = values[key]
        val kind = field.text("type")
        val name = field.caption()
        if (current.emptyField()) {
            if (field.required()) return "Заполните поле «$name»."
            continue
        }
        if (path in setOf("usable.healing","usable.temporary_hp") || path.endsWith("duration.formula")) {
            if (!validCatalogueFormula(values.text(key))) return "Проверьте поле «$name». Например, 2d4 + 2."
        }
        if (kind=="int_by_suggest") costIssue(current.objectValue())?.let { return it }
        if (kind in numbers) {
            val n = (current as? JsonPrimitive)?.doubleOrNull
            if (n == null || !n.isFinite() || current.jsonPrimitive.isString ||
                kind in setOf("int","integer") && current.jsonPrimitive.longOrNull == null)
                return "Проверьте число в поле «$name»."
            if (path == "class_resources.level" && n !in 1.0..20.0) return "Укажите уровень от 1 до 20."
            if (path in setOf("class_resources.max_use","class_resources.scaling.uses") && n < 0)
                return "Количество использований не может быть отрицательным."
            if (prefix in setOf("spellcasting.known_progression","spellcasting.unrestricted_progression") &&
                key in setOf("cantrips","spells","count") && n < 0) return "Количество не может быть отрицательным."
            val minimum = field.text("min").toDoubleOrNull()
            val maximum = field.text("max").toDoubleOrNull()
            if (minimum != null && n < minimum || maximum != null && n > maximum)
                return "Число в поле «$name» выходит за допустимые границы."
        }
        if (kind in setOf("item","suggest","item_array","suggest_array")) {
            val refs = if (current is JsonArray) current else listOf(current)
            if (refs.any { ref -> runCatching { ref.referenceId() }.getOrNull()?.let { it>0 } != true })
                return "Выберите значение поля «$name»."
        }
        if (kind in setOf("object","object_array","speed_opt","blocks")) {
            val fields = catalogueSpec(field).children()
            if (current is JsonArray) repeatedIssue(path,fields,current)?.let { return "$name · $it" }
            val rows = if (current is JsonObject) listOf(current) else current.arrayValue()
            for ((i,row) in rows.withIndex()) {
                if (row !is JsonObject) continue
                validateForm(fields,row,depth+1,path,type,root)?.let {
                    val location = if (current is JsonArray) " №" + (i+1) else ""
                    return "$name$location · $it"
                }
            }
        }
    }
    return null
}

internal fun numeric(kind: String,value: String): JsonElement? {
    val clean = value.trim().replace(',','.')
    if (clean.isBlank()) return null
    val n = if (kind in setOf("int","integer")) clean.toLongOrNull()?.let(::JsonPrimitive)
        else clean.toDoubleOrNull()?.takeIf { it.isFinite() }?.let(::JsonPrimitive)
    return n ?: JsonPrimitive(clean)
}

@Composable
internal fun EntryFields(scope: FormScope,schema: List<JsonObject>,data: JsonObject,depth: Int,branch: EntryBranch,groupStocks:Boolean=true,change: (JsonObject)->Unit) {
    if (depth>10) { ShareHint("Глубокая структура сохранится без изменений.");return }
    val progression = depth == 0 && schema.any { it.text("key") == "scaling" && it.text("type") == "object_array" && !it.fixed() }
    val stocks = groupStocks && (depth==0 || branch.path=="use_resources") &&
        schema.any { it.text("key")=="max_use" && !it.fixed() } && schema.any { it.text("key")=="max_use_stat" }
    for (raw in schema) {
        val name=raw.text("key")
        val path=branch.childPath(name)
        if (name.isBlank() || !raw.shownInEditor(data,scope.typeId,path,scope.root) || raw.fixed()) continue
        if (progression && name == "display_scaling") continue
        if (stocks && name in stockFields) {
            if (name=="max_use") ItemResourceEditor(scope,schema,data,depth,branch,change)
            continue
        }
        val field=if (branch.path=="derived_effects") derivedField(raw,data) else editorField(raw,scope.typeId,path)
        key(name) {
            val value=data[name] ?: if (path=="caster_progression") data["spellcasting"].objectValue()["progression"] else null
            val label=when (path) {
                "last_charge.failure_max" -> "Опасный результат от 1 до"
                "confirmed_uses.cooldown_dawns" -> "Ожидание в рассветах"
                "choices.text" -> "Вопрос игроку"
                "choices.count" -> "Сколько вариантов выбрать"
                "choices.source" -> "Откуда выбирать"
                "choices.options.value" -> "Ключ варианта"
                "granted_spells.cast_level","choices.cast_level" -> "Круг сотворения"
                "weapon_damage.dice_count_level_divisor" -> "Одна кость на каждые N уровней"
                "weapon_damage.dice_count_rounding" -> "Неполная группа уровней"
                "weapon_damage.label" -> "Название переключателя"
                "sheet_widgets.value_source" -> "Источник значения"
                "sheet_widgets.kind" -> "Что показать"
                "roll_triggers.label" -> "Название предложения перебросить"
                "roll_adjustments.value" -> "Минимум на к20"
                else -> field.caption()
            } + if (field.required()) " *" else ""
            val kind=field.text("type")
            fun put(next: JsonElement?) {
                val changed = changedField(data,scope.typeId,path,next)
                change(if (depth == 0) followRuleRename(data,changed,name,scope.itemId) else changed)
            }
            when {
                path in weaponGroups -> WeaponGroup(scope,field,value,depth,branch,::put)
                path=="weapon_uses.resource_cost" -> WeaponCostField(scope,data,change)
                path=="weapon_uses.resource_key" -> StockLink(scope,data,::put)
                path=="weapon_uses.steps.dice" || path=="selected_target.damage.dice" ->
                    DieChooser(data.text(name)) { put(JsonPrimitive(it)) }
                path=="last_charge" -> LastChargeEditor(scope,field,value,depth,branch,::put)
                path=="last_charge.resource_key" || path=="confirmed_uses.resource_key" -> StockLink(scope,data,::put)
                path=="usable.spell_effect_key" -> ConsumableEffect(scope,data,::put)
                name=="activation" && scope.typeId==19L && depth>0 -> ChooseRow("Когда действует свойство",
                    listOf("" to "Как у предмета","carried" to "При персонаже","equipped" to "Экипирован"),
                    listOf(data.text(name))) { put(it.takeIf(String::isNotBlank)?.let(::JsonPrimitive)) }
                path in namedReferences -> ProfileReference(scope,field,label,value,::put)
                path in choiceControls -> ChoiceControl(scope,path,data,::put)
                path in combatControls || path=="sheet_widgets.key" && data.text("kind")=="note" ->
                    CombatControl(scope,path,field,data,change)
                progression && name == "scaling" -> ProgressionEditor(data,schema.any { it.text("key")=="display_scaling" && !it.fixed() },branch,change)
                branch.path=="derived_effects" && name in setOf("choice_key","choice_values","choice_value_prefix") ->
                    ChoiceCondition(scope,data,name,::put)
                path.endsWith("status_effects.parameter_bindings") -> EffectBindings(scope,data,field,depth,branch,::put)
                path=="feature_actions.menu_effects.kind" -> {
                    var picking by remember { mutableStateOf(false) }
                    ShareValueRow("Показатель персонажа","Выбрать",filled=true,onClick={picking=true})
                    if (picking) RulePicker(scope,"counter","Показатель персонажа",{ picking=false }) { ref ->
                        change(JsonObject(data + mapOf("kind" to JsonPrimitive("adjust_counter"),
                            "counter_key" to JsonPrimitive(ref.key),"value_id" to JsonPrimitive(ref.valueId))))
                        picking=false
                    }
                }
                path=="feature_actions.uses_resource" -> ActionSpend(scope,data,change)
                path=="feature_actions.required_status_codes" -> StatusLinks(scope,data,true,::put)
                path=="feature_actions.status_effect_code" -> StatusLinks(scope,data,false,::put)
                kind=="bool" || kind=="boolean" -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label,Modifier.weight(1f))
                    ShareSwitch(value == JsonPrimitive(true) || value == JsonPrimitive(1),{ put(JsonPrimitive(it)) })
                }
                kind in setOf("object","object_array","speed_opt","blocks","int_by_suggest") ->
                    CompositeField(scope,catalogueSpec(field),value,label,depth,branch,::put)
                kind=="text_array" && value.arrayValue().all { it is JsonPrimitive && it.isString } ->
                    StringsField(label,value.arrayValue().map { it.jsonPrimitive.content },::put)
                kind in choices -> ReferenceField(scope,field,value,label,::put)
                value is JsonObject || value is JsonArray -> ShareHint("$label · сохранится без изменений")
                kind in numbers -> {
                    var text by remember { mutableStateOf(data.text(name)) }
                    LaunchedEffect(value) { if (numeric(kind,text) != value) text = data.text(name) }
                    ShareLabeledField(text,{ text=it;put(numeric(kind,it) ?: if (path=="weapon_damage.dice_count_level_divisor" || !groupStocks && name in setOf("max_use","max_use_level_multiplier","short_rest_recovery")) JsonPrimitive("") else null) },label)
                }
                kind == "description" -> DescriptionField(data.text(name),label) { put(JsonPrimitive(it)) }
                kind in setOf("string","text","textarea","color","url","dice","short_text") -> {
                    val multi = path!="choices.text" && kind in setOf("textarea","text") && name !in setOf("key","title","label","name") && rowKey(branch.path,schema) != name
                    ShareField(data.text(name),{ typed ->
                        val stored = if (kind=="dice" && typed.toLongOrNull()!=null) JsonPrimitive(typed.toLong())
                            else JsonPrimitive(typed)
                        put(stored)
                    },Modifier.fillMaxWidth(),singleLine=!multi,minLines=if (multi) 3 else 1,maxLines=if (multi) 10 else 1,
                        label={ Text(label) })
                    if (kind=="text" && rowKey(branch.path,schema) != name) LinkedRule(scope,name,data) { put(JsonPrimitive(it)) }
                }
                else -> ShareHint("$label · сохранится без изменений")
            }
            if (path=="weapon_damage.once_per_turn" && value==JsonPrimitive(true))
                ShareHint("Памятка игроку. Ходы не отслеживаются автоматически.")
            val showHint = when (path) {
                in weaponGroups,"weapon_uses.resource_cost","weapon_uses.resource_key",
                "last_charge.resource_key","confirmed_uses.resource_key" -> false
                "weapon_damage.attack_mode" -> data.text(name).isNotBlank()
                "weapon_damage.uses_resource" -> data.spendsDamage()
                "weapon_damage.requires_damage_key" -> scope.root.objectRows("weapon_damage").size > 1
                else -> true
            }
            if (showHint && field.text("hint").isNotBlank()) ShareHint(field.text("hint"))
        }
    }
}

private data class Choice(val key: String,val title: String,val value: JsonElement)

@Composable
private fun ReferenceField(
    scope: FormScope,field: JsonObject,value: JsonElement?,label: String,put: (JsonElement?) -> Unit,
) {
    val kind=field.text("type")
    val multiple=kind.endsWith("_array")
    val item=kind.startsWith("item")
    val dictionary=kind.startsWith("suggest")
    val rows=if (multiple) value.arrayValue() else listOfNotNull(value?.takeIf { it!=JsonNull })
    fun identity(ref: JsonElement) = if (ref is JsonObject) ref.text("id") else ref.jsonPrimitive.content
    val keys=rows.map(::identity)
    if (!item && !dictionary) {
        val options = field["options"].arrayValue().mapNotNull { option ->
            val raw = ((option as? JsonObject)?.get("value") ?: option) as? JsonPrimitive ?: return@mapNotNull null
            Choice(raw.content,field.option(raw.content),raw)
        }
        val choices = options.map { it.key to it.title }.toMutableList()
        for (id in keys.distinct()) if (options.none { it.key == id }) choices.add(id to id)
        if (!multiple && !field.required() && keys.isNotEmpty() && choices.none { it.first.isEmpty() })
            choices.add("" to "Снять выбор")
        ChooseRow(label,choices,keys) { id ->
            val option = options.firstOrNull { it.key == id }
            when {
                multiple && id in keys -> put(JsonArray(rows.filterNot { identity(it) == id }))
                multiple && option != null -> put(JsonArray(rows + option.value))
                !multiple && option != null -> put(option.value)
                !multiple && id.isEmpty() -> put(null)
            }
        }
        return
    }
    var selecting by remember { mutableStateOf(false) }
    val selected = remember(rows,scope) {
        rows.map {
            val id = identity(it)
            val word = if (dictionary) scope.names["word:" + field.text("suggest_id") + ":" + id] else scope.pickedNames[id] ?: scope.names[id]
            word ?: (it as? JsonObject)?.label()?.takeIf(String::isNotBlank) ?: id
        }
    }
    ShareValueRow(label,if (rows.isEmpty()) "Выбрать" else if (multiple) "Выбрано · " + rows.size else selected.first(),
        filled=true,onClick={ selecting=!selecting })
    if (!selecting) return
    var query by remember { mutableStateOf("") }
    val anyType = item && listOf("item_type","item_type_id","itemTypeId").all { field[it].referenceId() == null }
    if (anyType && scope.library == null) SearchField(query,"Найти запись") { query = it }
    val options = rememberRequest(field,scope,query) {
        val type = if (item) listOf("item_type","item_type_id","itemTypeId") else
            listOf("suggest_id","suggest_type_id","suggestTypeId")
        val id=type.firstNotNullOfOrNull { field[it].referenceId() }
        when {
            item -> {
                val list=scope.library?.filter(scope.game.sourceVersionId,id,"")
                    ?: if (id!=null) scope.catalogue.families(scope.game,setOf(id))
                        else { kotlinx.coroutines.delay(240); scope.catalogue.page(scope.game,null,query.trim(),null,0) }
                list.filterNot { it.hidden }.map { row ->
                    Choice(row.id.toString(),row.name,if (multiple || field.text("reference_shape") == "object") buildJsonObject { put("id",row.id) } else JsonPrimitive(row.id))
                }
            }
            dictionary && id!=null -> {
                val words=scope.library?.metadata?.suggests?.get(id.toString()) ?: scope.catalogue.dictionary(id)
                words.map { Choice(it.id.toString(),it.value,JsonPrimitive(it.id)) }
            }
            else -> emptyList()
        }
    }
    Loaded(options) { list ->
        ChooseRow("Варианты",list.map { it.key to it.title },keys) { key ->
            val choice=list.first { it.key==key }
            if (item) scope.pickedNames[choice.key]=choice.title
            if (multiple) put(JsonArray(if (key in keys) rows.filterNot { identity(it)==key } else rows+choice.value))
            else { put(choice.value);selecting=false }
        }
        for (row in rows) {
            val key=identity(row)
            val name=list.firstOrNull { it.key==key }?.title ?: scope.names[key] ?: key
            if (multiple || !field.required()) ShareTextButton({
                put(if (multiple) JsonArray(rows-row) else null)
            }) { Text("$name ×") }
        }
    }
}
