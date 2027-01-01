package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import kotlin.random.Random

internal fun initialLevelInput(sheet: CharacterSheet) = buildJsonObject {
    put("advance", true)
    put("hpMethod", "average")
    put("exp", sheet.values["lvl"].objectValue()["exp"].number())
    sheet.values["classes"].arrayValue().firstOrNull().referenceId()?.let { put("classId", it) }
}

internal fun nextLevelInput(
    sheet: CharacterSheet, current: JsonObject, key: String, value: JsonElement,
): JsonObject {
    if (current[key]==value) return current
    if (key == "classId") return JsonObject(initialLevelInput(sheet) + current.filterKeys { it == "exp" } + (key to value))
    val reset = when (key) {
        "subclassId" -> setOf("spells", "selections", "choices", "hpRoll", "hpManual")
        "asiMode" -> setOf("asi", "featId")
        "hpMethod" -> setOf("hpRoll")
        else -> emptySet()
    }
    return JsonObject((current - reset) + (key to value))
}

internal suspend fun availableLevels(space: Workspace, sheet: CharacterSheet): Library {
    val context = GameContext(sheet.sourceId, sheet.sourceName, requireNotNull(sheet.sourceVersionId), sheet.sourceVersion)
    val existing = space.catalogue.offline(context.sourceId)
    val settings = sheet.data["settings"].objectValue()["contentSources"].objectValue()
    val scope = CatalogueScope(allowLegacy = settings.catalogueScope().allowLegacy)
    val content = if (existing != null) {
        val allowed = existing.filter(context.sourceVersionId, null, "", sources = scope)
        Library(existing.metadata, allowed.associateBy { it.id })
    } else coroutineScope {
        val meta = async { space.catalogue.metadata(context) }
        val rows = space.catalogue.families(context, setOf(9L, 17L, 4L, 5L, 7L, 3L, 8L, 16L, 11L, 18L), scope)
        Library(meta.await(), rows.associateBy { it.id })
    }
    val owned = sheet.values["classes"].arrayValue().flatMap {
        listOfNotNull(it.referenceId(), it.objectValue()["subclass"].referenceId())
    }.toSet()
    if (owned.any { it !in content.entries }) throw Problem(409,
        "Справочник не содержит один из классов листа. Обновите справочник перед повышением.")
    return content.copy(entries = content.entries.filterValues { it.id in owned || contentSourceEligible(it, settings) })
}

/** Keep only the pending answers. The catalogue, preview and write packet
 * are always recalculated for the current authorized sheet after recreation. */
internal class LevelForm(private val sheet: CharacterSheet) {
    var input by mutableStateOf<JsonObject?>(null)
        private set
    var plain by mutableStateOf(sheet.sourceVersionId==null)

    fun open(experienceFloor:Int?=null) {
        val original=initialLevelInput(sheet)
        val exp=maxOf(original["exp"].number(),experienceFloor ?: 0)
        input=JsonObject(original+("exp" to JsonPrimitive(exp)))
        plain=sheet.sourceVersionId==null
    }

    fun change(key:String,value:JsonElement) {
        input=input?.let { nextLevelInput(sheet,it,key,value) }
    }

    fun close() { input=null }

    fun snapshot(id:String):String?=input?.let { answers ->
        buildJsonObject {
            put("id",id)
            put("owner",sheet.userId)
            put("edition",sheet.sourceVersionId)
            put("version",sheet.version)
            put("plain",plain)
            put("input",answers)
        }.toString()
    }

    fun restore(id:String,raw:String) {
        val saved=runCatching { WireJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        if (saved["id"]!=JsonPrimitive(id) || saved["owner"]!=JsonPrimitive(sheet.userId) ||
            saved["version"]!=JsonPrimitive(sheet.version) || saved["edition"]!=JsonPrimitive(sheet.sourceVersionId)) return
        input=saved["input"] as? JsonObject ?: return
        plain=sheet.sourceVersionId==null || saved["plain"]==JsonPrimitive(true)
    }
}

@Composable
internal fun rememberLevelForm(id:String,sheet:CharacterSheet):LevelForm =
    rememberSaveable(id,sheet,saver=Saver(
        save={ it.snapshot(id) },
        restore={ raw -> LevelForm(sheet).apply { restore(id,raw) } },
    )) { LevelForm(sheet) }

private data class LevelCheck(val result:PreparedAdvancement?=null,val issue:String?=null)

@Composable
internal fun LevelUp(editor: SheetEditor, form:LevelForm) {
    val input=form.input ?: return
    val dismiss=form::close
    val space = LocalSpace.current
    val sheet = editor.sheet
    val engine=LocalSheetEngine.current
    val save=rememberAction()
    val plain=form.plain
    val request=if (sheet.sourceVersionId==null) null else rememberRequest(space,sheet.sourceVersionId,sheet.data,engine) {
        val content=availableLevels(space,sheet)
        content to advancementPolicy(sheet,content.entries,engine)
    }
    val loaded=request?.value
    val plan = remember(sheet,input,loaded,editor.sheetItems) {
        loaded?.let { (library,policy) -> LevelAdvancement(sheet,input,library.entries,policy,library.metadata,editor.sheetItems) }
    }
    // Validate the exact immutable patch set that will be submitted, including dependent choices.
    val prepared=if (!plain && plan?.charClass!=null && plan.missingRequirements.isEmpty() && plan.health.gain!=null)
        key(plan) {
            produceState(LevelCheck()) {
                value=withContext(Dispatchers.Default) {
                    try { LevelCheck(result=prepareAdvancement(plan)) }
                    catch (e:CancellationException) { throw e }
                    catch (e:IllegalArgumentException) { LevelCheck(issue=e.message ?: "Проверьте выбранные значения.") }
                    catch (e:IllegalStateException) { LevelCheck(issue=e.message ?: "Проверьте доступность способностей.") }
                }
            }.value
        } else null
    val change: (String, JsonElement) -> Unit = { key, value ->
        form.change(key,value)
        save.error = null
    }
    FormDialog(
        onDismissRequest = { if (!save.busy) dismiss() },
        title = { ShareHeading("Повышение уровня · " + (sheet.values["lvl"].objectValue()["level"].number(1) + 1)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (request!=null) ScrollTabs(listOf("Класс","Только уровень"),if (plain) 1 else 0) {
                    if (!save.busy) { form.plain=it==1;save.error=null }
                }
                if (plain) {
                    val current=sheet.values["lvl"].objectValue()["level"].number(1)
                    ShareValueRow("Уровень листа","$current → "+(current+1))
                    ShareHint("Классы, хиты, заклинания и способности останутся без изменений.")
                } else if (request!=null) Loaded(request) {
                    if (plan != null) {
                        LevelClass(plan, change)
                        for (message in plan.missingRequirements) Text(message,color=Share.colors.danger)
                        if (plan.charClass != null) {
                            LevelHealth(plan, prepared?.result?.maximum, change)
                            if (plan.hasAsi) LevelImprovement(plan, change)
                            LevelFeatures(plan, change)
                            LevelSpells(plan, change)
                        }
                    }
                }
                prepared?.issue?.let { Text(it,color=Share.colors.warning) }
                Feedback(save)
            }
        },
        confirmButton = {
            ShareButton({
                val onlyLevel=plain
                val patches=if (onlyLevel) levelOnlyPatches(sheet,input["exp"].number())
                    else prepared?.result?.patches ?: return@ShareButton
                save.run {
                    editor.advance(patches,if (onlyLevel) null else requireNotNull(loaded).first)
                    dismiss()
                }
            },busy=save.busy,enabled=editor.enabled && (plain || prepared?.result?.patches!=null)) { Text("Повысить уровень") }
        },
        dismissButton = { ShareTextButton(dismiss,enabled=!save.busy) { Text("Отмена") } },
    )
}

@Composable
private fun LevelClass(plan: LevelAdvancement, set: (String, JsonElement) -> Unit) {
    val previous = plan.oldClasses.mapNotNull { it.referenceId() }.toSet()
    val rows = plan.items.values.filter { it.typeId == 9L }
        .sortedWith(compareBy<CatalogueItem> { it.id !in previous }.thenBy { it.name })
        .map { it.id.toString() to it.name + if (it.id in previous) "" else " · новый класс" }
    ChooseRow("Класс", rows, listOfNotNull(plan.classId?.toString())) { set("classId", JsonPrimitive(it.toLong())) }
    val item = plan.charClass ?: return
    ShareHint(item.name + " · уровень класса " + plan.classLevel + " · общий уровень " + (plan.total + 1))
    val subclasses = plan.subclasses
    val known = plan.oldClass?.get("subclass").referenceId()
    if (known != null) ShareValueRow("Подкласс", plan.items[known]?.name.orEmpty())
    else if (plan.subclassDue && subclasses.isNotEmpty()) {
        ChooseRow("Подкласс", subclasses.map { it.id.toString() to it.name }, listOfNotNull(plan.subclassId?.toString())) {
            set("subclassId", JsonPrimitive(it.toLong()))
        }
    }
    for (choice in plan.training) {
        if (choice.exhausted) ShareHint("${choice.title} · все варианты уже освоены.")
        else ChooseRow(choice.title, choice.options.map { it.id.toString() to it.value },
            listOf(plan.input.text(choice.field)), choice.owned.associate { it.toString() to "Уже освоено" }) {
            set(choice.field, JsonPrimitive(it.toLong()))
        }
    }
}

@Composable
private fun LevelHealth(plan: LevelAdvancement, maximum: Int?, set: (String, JsonElement) -> Unit) {
    val hp=plan.health
    val modes=listOf("average","roll","manual")
    val gain=hp.gain
    val roll=hp.method=="roll"
    ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,padding=PaddingValues(14.dp),gap=10.dp) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(gain?.let { "+$it" } ?: "—",color=Share.colors.success,
                fontSize=30.sp,lineHeight=34.sp,fontWeight=FontWeight.Bold)
            Column(Modifier.weight(1f)) {
                Text("К базовым хитам",fontWeight=FontWeight.SemiBold)
                ShareHint(when {
                    gain == null -> hp.issue.orEmpty()
                    maximum != null -> "Максимум ${hp.maximum} → $maximum"
                    else -> "Текущий максимум ${hp.maximum}"
                })
            }
        }
        ScrollTabs(listOf("Среднее","Бросок","Вручную"),modes.indexOf(hp.method).coerceAtLeast(0)) {
            set("hpMethod",JsonPrimitive(modes[it]))
        }
        if (hp.method=="manual") {
            ShareField(hp.manual,{ value ->
                if (value.length<=2 && value.all { it in '0'..'9' }) set("hpManual",JsonPrimitive(value))
            },Modifier.fillMaxWidth(),singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
                label={ Text("Итоговый прирост") })
            ShareHint("Укажите от 1 до 99 хитов уже с учётом Телосложения.")
        } else {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp,Alignment.CenterHorizontally),
                verticalAlignment=Alignment.CenterVertically) {
                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    SystemDie(hp.face,38.dp,face=hp.die,tint=Share.colors.danger)
                    ShareHint((if (roll) "Бросок" else "Среднее")+" к"+hp.face)
                }
                Text(if (hp.constitution<0) "−" else "+",fontSize=22.sp)
                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(kotlin.math.abs(hp.constitution).toString(),fontSize=26.sp,lineHeight=38.sp,
                        fontWeight=FontWeight.Bold)
                    ShareHint("Мод. ТЕЛ")
                }
            }
            if (roll) ShareSecondaryButton({ set("hpRoll",JsonPrimitive(Random.nextInt(1,hp.face+1))) },
                Modifier.fillMaxWidth(),enabled=hp.face in 1..1000) {
                Text(if (hp.die!=null) "Перебросить" else "Бросить к"+hp.face)
            }
            if (hp.die?.let { it+hp.constitution<1 }==true) ShareHint("Минимальный прирост — 1 хит.")
        }
    }
}

@Composable
private fun LevelImprovement(plan: LevelAdvancement, set: (String, JsonElement) -> Unit) {
    ShareHeading("Улучшение характеристик")
    val mode = plan.input.text("asiMode")
    val modes = listOf("score", "feat", "skip")
    ScrollTabs(listOf("Характеристики", "Черта", "Позже"), modes.indexOf(mode).coerceAtLeast(0)) {
        set("asiMode", JsonPrimitive(modes[it]))
    }
    if (mode == "feat") {
        val (feats,unavailable)=remember(plan.sheet,plan.items,plan.classId,plan.subclassId,plan.metadata) {
            val options=plan.items.values.filter { it.typeId==7L }
            val reasons=options.mapNotNull { item ->
                val issues=plan.featIssues(item)
                if (issues.isEmpty()) null else item.id.toString() to issues.joinToString(" · ")
            }.toMap()
            options.sortedWith(compareBy<CatalogueItem> { it.id.toString() in reasons }.thenBy { it.name })
                .map { it.id.toString() to it.name } to reasons
        }
        ChooseRow("Черта",feats,listOfNotNull(plan.feat?.id?.toString()),unavailable) {
            set("featId", JsonPrimitive(it.toLong()))
        }
    } else if (mode != "skip") {
        val bonuses = plan.input["asi"].objectValue()
        val left = 2 - bonuses.values.sumOf { it.number() }
        ShareHint("Осталось очков · $left")
        creationStats.forEachIndexed { index, key ->
            val base = plan.sheet.statScore(key)
            val added = bonuses[key].number()
            Counter(statTitles[index] + " · $base", added, 0..minOf(left + added, 20 - base).coerceAtLeast(0)) {
                set("asi", JsonObject(bonuses + (key to JsonPrimitive(it))))
            }
        }
    }
}
