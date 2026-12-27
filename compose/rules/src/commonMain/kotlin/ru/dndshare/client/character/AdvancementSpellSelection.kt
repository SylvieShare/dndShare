package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

data class SpellcastingRules(
    val ability: Int,
    val start: Int,
    val mode: String,
    val classId: Long?,
    val cantrips: Int?,
    val spells: Int?,
    val progression: Boolean,
    val levelUpChoices: Int,
    val allowedSchools: Set<Long>,
    val unrestricted: Int,
)

fun spellcastingRules(item: CatalogueItem?, level: Int): SpellcastingRules? {
    val data = item?.data?.get("spellcasting").objectValue()
    val start=data["start_level"].number(1).coerceAtLeast(1)
    if (data.isEmpty() || level<start) return null
    fun row(key: String) =
        data[key]
            .arrayValue()
            .map { it.objectValue() }
            .filter { it["level"].number() <= level }
            .maxByOrNull { it["level"].number() }
            .objectValue()
    val known = row("known_progression")
    val cantrips=(known["cantrips"] ?: data["cantrips_known"])?.takeUnless { it==JsonNull }?.number()
    val spells=(known["spells"] ?: data["spells_known"])?.takeUnless { it==JsonNull }?.number()
    if (cantrips==null && spells==null && data["list_class"].referenceId()==null &&
        data["ability"].referenceId()==null && data["prepares"]!=JsonPrimitive(true)) return null
    return SpellcastingRules(
        data["ability"].number(),
        start,
        data.text("selection_mode").ifBlank {
            if (data["prepares"] == JsonPrimitive(true)) "prepared" else "known"
        },
        data["list_class"].referenceId(),
        cantrips?.coerceAtLeast(0),
        spells?.coerceAtLeast(0),
        data["known_progression"].arrayValue().isNotEmpty(),
        data["level_up_choices"].number(),
        data["allowed_schools"].arrayValue().mapNotNull { it.referenceId() }.toSet(),
        row("unrestricted_progression")["count"].number(),
    )
}

data class AdvancementSpellSelection(val plan: LevelAdvancement) {
    val rules = (spellcastingRules(plan.subclass,plan.classLevel)
        ?: spellcastingRules(plan.charClass,plan.classLevel))?.let { it.copy(classId=it.classId ?: plan.classId) }
    val tab =
        plan.sheet.values["spells"]
            .objectValue()["tabs"]
            .arrayValue()
            .map { it.objectValue() }
            .firstOrNull { it["class_item_id"].referenceId() == plan.classId }
            .objectValue()
    val original = tab["spells"].arrayValue().mapNotNull { it.referenceId() }
    val selected =
        if (plan.input["spells"] is JsonArray)
            plan.input["spells"].arrayValue().mapNotNull { it.referenceId() }
        else original
    val first = plan.oldClass==null || rules?.start==plan.classLevel
    val tabKey=tab.text("key").ifBlank { "class:"+plan.classId }
    private val grants=plan.sheet.values["spells"].objectValue()["grants"].arrayValue()
        .filterIsInstance<JsonObject>().filter { it.text("tab_key")==tabKey }
    private val excluded=grants.mapNotNull { it.referenceId() }.toSet()
    val counted=grants.filter { it["counts_as_known"]==JsonPrimitive(true) }.mapNotNull { it.referenceId() }
    val replacementLimit=when {
        rules?.mode=="prepared" -> Int.MAX_VALUE
        rules?.mode=="known" && !first -> 1
        else -> 0
    }

    fun allowance(cantrips:Boolean):Int? {
        val rule=rules ?: return null
        if (!cantrips && rule.mode=="spellbook" && (!first || rule.spells==null))
            return rule.levelUpChoices.takeIf { it>0 }
        if (!first && !rule.progression) return null
        val limit=(if (cantrips) rule.cantrips else rule.spells) ?: return null
        return (limit-(original+counted).count { (circle(it)==0)==cantrips }).coerceAtLeast(0)
    }

    val maxCircle =
        spellSlotPools(
                listOf(
                    buildJsonObject {
                        put("id", plan.classId ?: 0)
                        put("level", plan.classLevel)
                        plan.subclassId?.let { put("subclass", it) }
                    }
                ),
                plan.items,
            )
            .values
            .flatMap { it.arrayValue() }
            .maxOfOrNull { it.objectValue()["level"].number() } ?: 0

    private fun knownItem(id:Long)=plan.items[id] ?: plan.sheetItems[id]
    fun circle(id:Long)=knownItem(id)?.data?.get("lvl").number(-1)

    fun errors(): List<String> = buildList {
        val rule = rules ?: return@buildList
        if (tab["spells"].arrayValue().size!=original.size ||
            (plan.input["spells"] is JsonArray && plan.input["spells"].arrayValue().size!=selected.size))
            add("Не удалось прочитать все заклинания класса.")
        if (selected.distinct().size != selected.size) add("Повторяющиеся заклинания.")
        val missing = (selected+original+counted).filter { circle(it)<0 }
        if (missing.isNotEmpty()) add("Дождитесь загрузки справочника заклинаний.")
        for (id in selected - original.toSet()) addAll(
            eligibility(plan.items[id], ignoreDuplicate = true)
        )
        val added = selected - original.toSet()
        val removed = original - selected.toSet()
        if (removed.any { circle(it)==0 }) add("Нельзя заменять заговоры при повышении.")
        if (removed.size>replacementLimit) add("Превышено число замен заклинаний.")
        val replacements=removed.count { circle(it)>0 }
        val spells=added.count { circle(it)>0 }
        if (replacements>spells) add("Выберите замену каждому убранному заклинанию.")
        allowance(true)?.let { if (added.count { id -> circle(id)==0 }>it) add("Можно добавить заговоров: $it.") }
        allowance(false)?.let { if (spells-replacements>it) add("Можно изучить новых заклинаний: $it.") }
    }

    fun remaining(cantrips:Boolean):Int? {
        val added=(selected-original.toSet()).count { (circle(it)==0)==cantrips }
        val replacements=if (cantrips) 0 else (original-selected.toSet()).size
        return allowance(cantrips)?.let { (it-added+replacements).coerceAtLeast(0) }
    }

    fun canReplace(index:Int):Boolean {
        val originalId=original.getOrNull(index) ?: return false
        return circle(originalId)>0 && (originalId !in selected ||
            (original-selected.toSet()).size<replacementLimit)
    }

    fun eligibility(item: CatalogueItem?, ignoreDuplicate:Boolean=false, replacing:Long?=null): List<String> =
        buildList {
            val rule = rules ?: return@buildList
            if (item == null) {
                add("Заклинание недоступно.")
                return@buildList
            }
            val circle = item.data["lvl"].number(-1)
            if (circle !in 0..maxCircle) add("Круг пока недоступен этому классу.")
            if (
                rule.classId != null &&
                    item.data["classes"].arrayValue().none { it.referenceId() == rule.classId }
            )
                add("Не входит в список класса.")
            if (item.id in excluded || (!ignoreDuplicate && (item.id in selected || item.id in original)))
                add("Уже известно или выбрано.")
            if (replacing!=null && circle==0) add("Нельзя заменять заклинание заговором.")
            if (
                circle > 0 &&
                    rule.allowedSchools.isNotEmpty() &&
                    item.data["schoolId"].referenceId() !in rule.allowedSchools
            ) {
                val count =
                    (selected+counted)
                        .filter { it != item.id && it != replacing && circle(it) > 0 }
                        .count {
                            knownItem(it)?.data?.get("schoolId").referenceId() !in
                                rule.allowedSchools
                        }
                if (count >= rule.unrestricted) add("Лимит заклинаний вне основных школ исчерпан.")
            }
        }
}
