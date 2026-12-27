package ru.dndshare.preview.catalogue

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.searchKey
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private fun FormScope.localTargets(kind: String): List<RuleTarget> =
    if (kind == "status") emptyList() else ruleTargets(kind,itemId,"Текущая запись",root)

private fun FormScope.cachedTargets(kind: String): Sequence<RuleTarget> =
    library?.entries.orEmpty().values.asSequence().filter { item ->
        item.id != itemId && when (kind) {
            "status" -> item.typeId == 15L
            "widget" -> "sheet_widgets" in item.data
            "counter" -> "feature_actions" in item.data
            "resource_pool" -> "class_resources" in item.data
            else -> "use_resources" in item.data || item.typeId in setOf(3L,4L,7L,18L,19L) && item.data.hasMainResource()
        }
    }.flatMap { ruleTargets(kind,it.id,it.name,it.data) }

@Composable
internal fun ActionSpend(scope: FormScope, row: JsonObject, change: (JsonObject) -> Unit) {
    val mode = row.spend()
    ChooseRow("Расход",Spend.entries.map { it.name to it.label },listOf(mode.name)) {
        if (it != mode.name) change(row.withSpend(Spend.valueOf(it)))
    }
    if (mode == Spend.Resource || mode == Spend.Pool) {
        val pool = mode == Spend.Pool
        val kind = if (pool) "resource_pool" else "resource"
        val owner = row["resource_item_id"].referenceId() ?: 0L
        val key = row.text(if (pool) "resource_pool_key" else "resource_key")
        val own = owner == 0L || owner == scope.itemId
        val cached = remember(kind,owner,key,scope.library,scope.root["use_resources"],scope.root["class_resources"]) {
            if (own && key.isEmpty()) null
            else if (!pool && own) scope.localTargets(kind).find { it.key == key }
            else scope.cachedTargets(kind).find { it.key == key && (pool || it.owner == owner) }
        }
        var chosen by remember { mutableStateOf<RuleTarget?>(null) }
        val selected = chosen?.takeIf { it.key == key && (pool || it.owner == owner || own && it.owner == scope.itemId) }
        val selection = cached ?: selected ?: if (!LocalOffline.current && (!own || pool && key.isNotBlank())) {
            rememberRequest(kind,owner,key,scope.itemId) {
                scope.catalogue.ruleReferences(kind,key,if (pool) 0L else owner,scope.itemId,0)
                    .map(RuleTarget::read).firstOrNull { it.key == key && (pool || it.owner == owner) }
            }.value
        } else null
        var open by remember { mutableStateOf(false) }
        ShareValueRow("Источник",selection?.title ?: key.ifBlank { if (own) "Выбрать" else "Запись №$owner" },
            filled=true,onClick={open=true})
        selection?.let { ShareHint(it.source + " · " + it.block) }
        if (open) RulePicker(scope,kind,"Источник расхода",{ open=false }) {
            chosen=it
            change(row.withSpend(mode,it,scope.itemId))
            open=false
        }
    }
}

@Composable
internal fun StatusLinks(scope: FormScope, row: JsonObject, many: Boolean, put: (JsonElement?) -> Unit) {
    val codes = if (many) row["required_status_codes"].arrayValue().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        else listOf(row.text("status_effect_code")).filter(String::isNotBlank)
    val names = remember(scope.library) { mutableStateMapOf<String,String>() }
    val cached = remember(scope.library,codes) {
        if (codes.isEmpty()) emptyMap() else scope.cachedTargets("status").filter { it.key in codes }.associate { it.key to it.title }
    }
    val missing = codes.filter { it !in cached && it !in names }.distinct()
    val resolved = if (missing.isEmpty() || LocalOffline.current) emptyMap() else
        rememberRequest(missing,scope.itemId) {
            buildMap {
                for (code in missing) {
                    val ref = scope.catalogue.ruleReferences("status",code,0,scope.itemId,0)
                        .firstOrNull { it.text("key") == code }
                    if (ref != null) put(code,ref.text("title"))
                }
            }
        }.value.orEmpty()
    fun set(next: List<String>) = put(when {
        next.isEmpty() -> null
        many -> JsonArray(next.map(::JsonPrimitive))
        else -> JsonPrimitive(next.single())
    })
    var open by remember { mutableStateOf(false) }
    val label = if (many) "Необходимые эффекты" else "Эффект оружия"
    ShareValueRow(label,if (codes.isEmpty()) "Выбрать" else if (many) "Добавить" else "Заменить",
        filled=true,onClick={open=true})
    if (codes.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        for (code in codes) ShareChip(true,{set(codes-code)}) { Text((names[code] ?: cached[code] ?: resolved[code] ?: code) + "  ×") }
    }
    if (open) RulePicker(scope,"status",label,{open=false}) {
        names[it.key]=it.title
        set(if (many) (codes+it.key).distinct() else listOf(it.key))
        open=false
    }
}

@Composable
internal fun RulePicker(scope: FormScope, kind: String, title: String, close: () -> Unit, pick: (RuleTarget) -> Unit) {
    var query by remember { mutableStateOf("") }
    val typed = query.trim()
    val term = typed.searchKey()
    val offline = LocalOffline.current
    var offset by remember(term,offline) { mutableIntStateOf(0) }
    fun matches(ref:RuleTarget) = listOf(ref.title,ref.source,ref.key).any { term in it.searchKey() }
    val own = remember(term,scope.root,offset) { if (offset == 0) scope.localTargets(kind).filter(::matches) else emptyList() }
    val result = rememberRequest(scope.catalogue,scope.itemId,kind,term,offset,offline) {
        if (term.isNotEmpty()) delay(220)
        if (offline) scope.cachedTargets(kind).filter(::matches).drop(offset).take(40).toList()
        else scope.catalogue.ruleReferences(kind,typed,0,scope.itemId,offset).map(RuleTarget::read)
    }
    FormDialog(onDismissRequest=close,title={ ShareHeading(title) },text={
        Column(Modifier.fillMaxWidth().imePadding(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            SearchField(query,"Название, источник или ключ") { query=it.take(100) }
            val rows = own + result.value.orEmpty()
            if (result.loading) ShareHint("Поиск…")
            result.failure?.let { ShareTextButton({ result.retry() }) { Text("Повторить поиск") } }
            if (!result.loading && rows.isEmpty() && result.failure == null) ShareHint("Подходящих связей нет.")
            key(term,offset) {
                LazyColumn(Modifier.heightIn(max=360.dp)) {
                    items(rows) { ref ->
                        Column(Modifier.fillMaxWidth().clickable { pick(ref) }.padding(vertical=10.dp,horizontal=6.dp)) {
                            ShareTitle(ref.title,style=MaterialTheme.typography.titleMedium)
                            ShareHint(listOf(ref.source,ref.block,ref.valueId,ref.key).filter(String::isNotBlank).distinct().joinToString(" · "))
                        }
                    }
                }
            }
        }
    },confirmButton={
        if (offset>0) ShareTextButton({offset-=40}) { Text("Назад") }
        if (result.value?.size==40) ShareTextButton({offset+=40}) { Text("Ещё") }
        ShareTextButton(close) { Text("Закрыть") }
    })
}
