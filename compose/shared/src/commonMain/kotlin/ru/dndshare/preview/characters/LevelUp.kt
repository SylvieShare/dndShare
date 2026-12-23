package ru.dndshare.preview.characters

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
    if (key == "classId") return JsonObject(initialLevelInput(sheet) + current.filterKeys { it == "exp" } + (key to value))
    val reset = when (key) {
        "subclassId" -> setOf("spells", "selections", "choices", "hpRoll")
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
    val content = if (existing != null) {
        val allowed = existing.filter(context.sourceVersionId, null, "")
        Library(existing.metadata, allowed.associateBy { it.id })
    } else coroutineScope {
        val meta = async { space.catalogue.metadata(context) }
        val rows = space.catalogue.families(context, setOf(9L, 17L, 4L, 5L, 7L, 3L, 8L, 16L, 11L, 18L))
        Library(meta.await(), rows.associateBy { it.id })
    }
    val owned = sheet.values["classes"].arrayValue().flatMap {
        listOfNotNull(it.referenceId(), it.objectValue()["subclass"].referenceId())
    }.toSet()
    if (owned.any { it !in content.entries }) throw Problem(409,
        "Справочник не содержит один из классов листа. Обновите справочник перед повышением.")
    return content.copy(entries = content.entries.filterValues { it.id in owned || contentSourceEligible(it, settings) })
}

@Composable
internal fun LevelUp(editor: SheetEditor, experienceFloor: Int?, dismiss: () -> Unit) {
    val space = LocalSpace.current
    val sheet = editor.sheet
    val engine=LocalSheetEngine.current
    val request=rememberRequest(space,sheet.sourceVersionId,sheet.data,engine) {
        val content=availableLevels(space,sheet)
        content to advancementPolicy(sheet,content.entries,engine)
    }
    var input by remember(sheet, experienceFloor) {
        val original = initialLevelInput(sheet)
        val exp = maxOf(original["exp"].number(), experienceFloor ?: 0)
        mutableStateOf(JsonObject(original + ("exp" to JsonPrimitive(exp))))
    }
    var issue by remember { mutableStateOf<String?>(null) }
    val library = request.value?.first
    val plan = remember(sheet, input, library) {
        library?.let { LevelAdvancement(sheet,input,it.entries,requireNotNull(request.value).second,it.metadata) }
    }
    val change: (String, JsonElement) -> Unit = { key, value ->
        input = nextLevelInput(sheet, input, key, value)
        issue = null
    }
    FormDialog(
        onDismissRequest = dismiss,
        title = { ShareHeading("Повышение уровня · " + (sheet.values["lvl"].objectValue()["level"].number(1) + 1)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Loaded(request) {
                    if (plan != null) {
                        LevelClass(plan, change)
                        for (message in plan.missingRequirements) Text(message,color=Share.colors.danger)
                        if (plan.charClass != null) {
                            LevelHealth(plan, change)
                            if (plan.hasAsi) LevelImprovement(plan, change)
                            LevelFeatures(plan, change)
                            LevelSpells(plan, change)
                        }
                    }
                }
                issue?.let { Text(it, color = Share.colors.danger) }
            }
        },
        confirmButton = {
            ShareButton({
                if (plan != null && plan.charClass != null) {
                    val patches = try {
                        levelAdvancementPatches(plan)
                    } catch (e: IllegalArgumentException) {
                        issue = e.message ?: "Проверьте выбранные значения."
                        return@ShareButton
                    } catch (e: IllegalStateException) {
                        issue = e.message ?: "Проверьте доступность способностей."
                        return@ShareButton
                    }
                    editor.edit { patches }
                    dismiss()
                }
            }, enabled = editor.enabled && plan?.charClass != null && plan.missingRequirements.isEmpty()) { Text("Повысить уровень") }
        },
        dismissButton = { ShareTextButton(dismiss) { Text("Отмена") } },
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
    val subclasses = plan.items.values.filter {
        it.typeId == 17L && (it.data["class"].referenceId() == item.id ||
            item.data["subclasses"].arrayValue().any { row -> row.referenceId() == it.id })
    }
    val known = plan.oldClass?.get("subclass").referenceId()
    if (known != null) ShareValueRow("Подкласс", plan.items[known]?.name.orEmpty())
    else if (plan.classLevel >= item.data["subclass_level"].number(3) && subclasses.isNotEmpty()) {
        ChooseRow("Подкласс", subclasses.map { it.id.toString() to it.name }, listOfNotNull(plan.subclassId?.toString())) {
            set("subclassId", JsonPrimitive(it.toLong()))
        }
    }
    if (plan.oldClass == null && previous.isNotEmpty()) {
        val name = item.nameEn.orEmpty().trim().lowercase()
        if (name in setOf("bard", "ranger", "rogue")) {
            val allowed = item.data["skill_choice"].objectValue()["from"].arrayValue().mapNotNull { it.referenceId() }
            val skills = plan.metadata.suggests["15"].orEmpty().filter {
                (name == "bard" || allowed.isEmpty() || it.id in allowed) && skillStat(it.id) != null
            }
            ChooseRow("Навык мультикласса", skills.map { it.id.toString() to it.value },
                listOf(plan.input.text("multiclassSkill"))) { set("multiclassSkill", JsonPrimitive(it.toLong())) }
        }
        if (name == "bard") ChooseRow("Инструмент", plan.metadata.suggests["5"].orEmpty().map { it.id.toString() to it.value },
            listOf(plan.input.text("multiclassTool"))) { set("multiclassTool", JsonPrimitive(it.toLong())) }
    }
}

@Composable
private fun LevelHealth(plan: LevelAdvancement, set: (String, JsonElement) -> Unit) {
    val roll = plan.input.text("hpMethod") == "roll"
    ShareHeading("Хиты")
    ScrollTabs(listOf("Среднее", "Бросок к" + plan.face), if (roll) 1 else 0) {
        set("hpMethod", JsonPrimitive(if (it == 0) "average" else "roll"))
    }
    if (roll) ShareSecondaryButton({ set("hpRoll", JsonPrimitive(Random.nextInt(1, plan.face + 1))) },
        enabled = plan.face in 1..1000) {
        Text(if ("hpRoll" in plan.input) "Выпало " + plan.input.text("hpRoll") + " · перебросить" else "Бросить")
    }
    if (!roll || "hpRoll" in plan.input) ShareValueRow("Прибавка с учётом Телосложения", "+" + plan.hpGain.coerceAtLeast(1))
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
        val feats = plan.items.values.filter { it.typeId == 7L }
        ChooseRow("Черта", feats.map { it.id.toString() to it.name }, listOfNotNull(plan.feat?.id?.toString())) {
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
