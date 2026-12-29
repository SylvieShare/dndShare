package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*
import ru.dndshare.resources.*

internal suspend fun choiceCatalogue(
    repo:Catalogue,context:GameContext,settings:JsonObject,item:CatalogueItem,extras:Set<Long>,
):Map<Long,CatalogueItem> {
    val needed=itemChoices(item).mapNotNull { it["from_item_type_id"].referenceId() }.filter { it>0 }.toSet()+extras
    if (needed.isEmpty()) return emptyMap()
    val existing=repo.offline(context.sourceId)
    val rows=if (existing==null) repo.families(context,needed)
        else needed.flatMap { existing.filter(context.sourceVersionId,it,"") }
    return rows.filter { !it.hidden && contentSourceEligible(it,settings) }.associateBy { it.id }
}

private suspend fun magicLibrary(
    repo:Catalogue,context:GameContext,sources:JsonObject,item:CatalogueItem,entry:JsonObject,
):Library=coroutineScope {
    val existing=repo.offline(context.sourceId)
    val meta=async {
        existing?.metadata ?: if (itemChoices(item).isEmpty()) HandbookMetadata() else repo.metadata(context)
    }
    val fixed=magicBaseKinds(item).mapNotNull { chosenBase(item,entry,it) }.toSet()
    val needed=magicBaseKinds(item).filter { chosenBase(item,entry,it)==null }.map { it.typeId }.toSet()
    val all=async { choiceCatalogue(repo,context,sources,item,needed) }
    val selected=if (existing==null) repo.itemsByIds(fixed) else existing.entries.filterKeys { it in fixed }
    Library(meta.await(),all.await()+selected+(item.id to item))
}

@Composable
internal fun MagicInstanceForm(
    context:GameContext,sheet:CharacterSheet?,item:CatalogueItem,previous:JsonObject?,enabled:Boolean,
    close:()->Unit,accept:(JsonObject)->Unit,
) {
    val sources=sheet?.catalogueSources() ?: JsonObject(emptyMap())
    val repo=LocalSpace.current.catalogue
    val original=remember { previous }
    val entry=original ?: JsonObject(emptyMap())
    val state=entry["params"].objectValue()["magic"].objectValue()
    val request=rememberRequest(repo,context,sources,item,original) { magicLibrary(repo,context,sources,item,entry) }
    var selected by remember(item.id) { mutableStateOf(mapOf<MagicEquipmentKind,Long>()) }
    var choices by remember(item.id) { mutableStateOf(state["choices"].objectValue()) }
    var charges by remember(item.id) { mutableStateOf(mapOf<String,String>()) }
    val library=request.value
    val prepared=remember(sheet,choices,selected,charges,library,previous) {
        library?.let { runCatching {
            require(previous==original) { "Экземпляр изменился. Откройте настройки заново." }
            configureMagicItem(sheet,item,original,selected,choices,charges,it.entries,it.metadata)
        } }
    }
    FormDialog(onDismissRequest=close,title={ ShareHeading(item.name) },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Loaded(request) { available ->
                for (kind in magicBaseKinds(item)) {
                    val fixed=chosenBase(item,entry,kind)
                    val candidates=available.entries.values.filter { !it.hidden && eligibleMagicEquipmentBase(item,it,kind) }
                        .sortedBy { it.name }
                    when {
                        fixed!=null -> ShareValueRow(kind.title,available.entries[fixed]?.name ?: "Недоступно")
                        candidates.isEmpty() -> ShareHint("Нет подходящей основы в выбранных книгах.")
                        else -> ChooseRow(kind.title,candidates.map { it.id.toString() to it.name },
                            listOfNotNull(selected[kind]?.toString())) { key -> selected=selected+(kind to key.toLong()) }
                    }
                }
                if (itemChoices(item).isNotEmpty())
                    FeatureChoices(item,choices,available.entries,available.metadata) { choices=it }
                ChargeSetup(item,charges,state) { key,amount -> charges=charges+(key to amount) }
                if (magicBaseKinds(item).isEmpty() && itemChoices(item).isEmpty() && initialChargeStocks(item.data).isEmpty())
                    ShareHint(if (item.data.text("attunement")=="none") "Настройка не требуется." else "Настройка на персонажа доступна в карточке предмета.")
                prepared?.exceptionOrNull()?.message?.let { ShareHint(it) }
            }
        }
    },confirmButton={
        ShareButton({ prepared?.getOrNull()?.let(accept) },
            enabled=enabled && prepared?.isSuccess==true && prepared.getOrNull()!=original) {
            Text(if (previous==null) "Добавить" else "Сохранить")
        }
    },dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}

@Composable
internal fun ChargeSetup(
    item:CatalogueItem,input:Map<String,String>,state:JsonObject=JsonObject(emptyMap()),change:(String,String)->Unit,
) {
    for (stock in initialChargeStocks(item.data)) {
        val fixed = stock.rule.text("mode")=="fixed"
        val formula = stock.rule.text("formula")
        val maximum=initialChargeValue(state,stock.key)
        if (maximum!=null) ShareValueRow(stock.title,maximum.toString())
        else if (fixed) ShareValueRow(stock.title,stock.rule.text("value"))
        else {
            val text = input[stock.key].orEmpty()
            ShareLabeledField(text,{ change(stock.key,it.filter(Char::isDigit).take(3)) },stock.title,hint="От 0 до 100")
            if (formula.isNotBlank()) {
                val valid = remember(formula) { runCatching { chargeRange(formula) }.isSuccess }
                if (valid) ShareTextButton({ change(stock.key,rollDice(formula).total.toString()) }) { Text("Бросить · $formula") }
                else ShareHint("Проверьте формулу запаса в справочнике.")
            }
        }
    }
}
