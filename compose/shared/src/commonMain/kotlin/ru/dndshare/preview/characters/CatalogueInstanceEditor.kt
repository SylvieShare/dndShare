package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun InventoryIdentityFields(name:String,description:String,
    changeName:(String)->Unit,changeDescription:(String)->Unit) {
    ShareLabeledField(name,{ changeName(it.take(150)) },"Название")
    DescriptionField(description,"Описание") { changeDescription(it) }
}

@Composable
internal fun InventoryConsumableField(value:Boolean,onChange:(Boolean)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Расходуемый",Modifier.weight(1f))
        ShareSwitch(value,onChange)
    }
}

@Composable
internal fun CatalogueInstanceEditor(
    editor: SheetEditor, original: JsonObject, current: JsonObject, item: CatalogueItem,
    knownType: ItemType?, onType: (ItemType) -> Unit, close: () -> Unit,
) {
    val catalogue = LocalSpace.current.catalogue
    val offline = LocalOffline.current
    val context = editor.sheet.catalogueContext()
    val missing = knownType?.instanceFields !is JsonArray
    val refresh = if (missing) rememberRequest(catalogue, context, item.typeId) {
        val cached = catalogue.cachedIndex(context.sourceVersionId)?.types?.firstOrNull { it.id == item.typeId }
        if (cached?.instanceFields is JsonArray || offline) cached
        else catalogue.index(context).types.firstOrNull { it.id == item.typeId }
    } else null
    val type = if (missing) refresh?.value else knownType
    LaunchedEffect(type) { if (type?.instanceFields is JsonArray) onType(type) }
    val fields = remember(type, item) { type.inventoryParameters(item) }
    val start = remember(original, item) { item.instanceInput(original) }
    val defaults = remember(item) { item.instanceInput(JsonObject(emptyMap())) }
    val params = original["params"].objectValue()
    var input by remember(original) { mutableStateOf(start) }
    var edits by remember(original) { mutableStateOf(emptyMap<String, String>()) }
    val checks = fields.associateBy(InventoryParameter::key)
    val fieldsValid = edits.all { (key,draft) ->
        checks[key]?.let { runCatching { it.value(draft) }.isSuccess } == true
    }
    val pounds = input.weight.trim().replace(',','.').toDoubleOrNull()
    val valid = input.name.isNotBlank() && (input.weight.isBlank() || pounds != null && pounds.isFinite() && pounds >= 0)
    val stable = current == original
    FormDialog(onDismissRequest = close, scrollable = true, title = { ShareHeading("Изменить предмет") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!stable) ShareHint("Предмет изменился. Откройте настройки заново.")
                InventoryIdentityFields(input.name,input.description,{ input=input.copy(name=it) },
                    { input=input.copy(description=it) })
                ShareLabeledField(input.weight,{ input=input.copy(weight=it) },"Вес единицы, фн.",
                    hint = "Пустое поле берёт вес из справочника.",
                    keyboardOptions = KeyboardOptions(keyboardType=KeyboardType.Decimal))
                if (!item.isPotion()) InventoryConsumableField(input.consumable) { input=input.copy(consumable=it) }
                if (input != defaults) ShareTextButton({ input=defaults }) { Text("Сбросить переопределения") }
                if (refresh?.loading == true) ShareSkeleton(Modifier.fillMaxWidth().height(48.dp))
                else if (type?.instanceFields !is JsonArray && missing) {
                    if (offline) ShareHint("Параметры типа появятся после обновления справочника.")
                    else ShareTextButton({ refresh?.retry() }) { Text("Загрузить параметры предмета снова") }
                }
                if (fields.isNotEmpty()) {
                    ShareHeading("Параметры экземпляра")
                    for (field in fields) {
                        val baseline=field.text(params)
                        val value=edits[field.key] ?: baseline
                        fun set(next: String) {
                            edits=if (next == baseline) edits-field.key else edits+(field.key to next)
                        }
                        if (params[field.key] != null && params[field.key] !is JsonPrimitive) {
                            ShareHint("${field.name} сохранено в исходном формате.")
                            continue
                        }
                        when (field.kind) {
                            "int" -> ShareLabeledField(value,::set,listOf(field.name,field.unit).filter(String::isNotBlank).joinToString(", "),
                                keyboardOptions = KeyboardOptions(keyboardType=KeyboardType.Number))
                            "select" -> ChooseRow(field.name,field.options.map { (key,label) -> key.content to label },listOf(value),::set)
                            else -> Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(field.name,Modifier.weight(1f))
                                ShareSwitch(value == "true",{ set(it.toString()) })
                            }
                        }
                    }
                    if (!fieldsValid) ShareHint("Проверьте параметры экземпляра.")
                }
            }
        },
        confirmButton = {
            ShareButton({
                editor.checked(close, item) { editor.sheet.editCatalogueInstance(original,item,type,input,edits) }
            }, enabled = editor.enabled && stable && valid && fieldsValid && (input != start || edits.isNotEmpty())) {
                Text("Сохранить")
            }
        },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
