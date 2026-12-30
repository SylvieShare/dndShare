package ru.dndshare.preview.characters

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal fun printMagic(derived:DndDerivedValues):List<PrintSection> = buildList {
    val book=derived.sheet.values["spells"].objectValue()
    val tabs=book["tabs"].arrayValue().filterIsInstance<JsonObject>()
    val scores=derived.calculated?.takeUnless { derived.missingEffects }
    val summary=PrintRows()
    for(tab in tabs) {
        val label=tab.label().ifBlank { "Магия" }
        val casting=scores?.tabs?.get(tab.text("key"))
        val ability=spellAbilityNames.getOrNull(tab["casting_ability"].number()).orEmpty()
        summary.add(label to if(casting==null) "$ability · нет расчёта" else
            "$ability · СЛ ${casting.save} · Атака ${signed(casting.attack)}")
    }
    summary.section("Магия",false)?.let { add(it) }
    val slots=PrintRows()
    for((pool,rest) in listOf("long_rest" to "Длительный отдых","short_rest" to "Короткий отдых")) {
        for(slot in book["slot_pools"].objectValue()[pool].arrayValue().filterIsInstance<JsonObject>()) {
            val total=slot["total"].number().coerceAtLeast(0)
            val used=slot["used"].number().coerceIn(0,total)
            val marks=if(total in 1..20) "●".repeat(used)+"○".repeat(total-used)+"  " else ""
            slots.add(rest+" · круг "+slot["level"].number() to "$marks${total-used} / $total")
        }
    }
    slots.section("Ячейки заклинаний",true)?.let { add(it) }
    val groups=tabs.map { it.label().ifBlank { "Заклинания" } to it["spells"].arrayValue() }+
        listOf("Дарованные заклинания" to derived.spellGrants)
    for((heading,rows) in groups) {
        val section=PrintRows()
        for(raw in rows) {
            val reference=raw.objectValue()
            val item=derived.items[raw.referenceId()]
            val level=item?.data?.get("lvl").number(-1)
            val key=reference.text("key")
            val casting=scores?.spells?.get(key)
            val info=item?.let { spellPresentation(it.data) }
            val details=buildList {
                val status=buildList {
                    add(when { level==0 -> "Заговор";level>0 -> "Круг $level";else -> "—" })
                    if(reference["prepared"]==JsonPrimitive(true))add("Подготовлено")
                    addAll(info?.traits.orEmpty())
                }
                add(status.joinToString(" · "))
                val grant=listOfNotNull(reference["source"].objectValue().text("label").takeIf { it.isNotBlank() },
                    spellAbilityNames.getOrNull(reference["casting_ability"].number())?.takeIf { "casting_ability" in reference },
                    reference["cast_level"].number().takeIf { it>0 }?.let { "Круг $it" })
                if(grant.isNotEmpty())add(grant.joinToString(" · "))
                if(info!=null) {
                    if(info.parameters.isNotEmpty())add(info.parameters.joinToString(" · ") { it.first+" "+it.second })
                    if(info.condition.isNotBlank())add(info.condition)
                    if(info.material.isNotBlank())add(info.material)
                }
                if(item!=null && casting!=null) {
                    val readout=spellReadout(derived.sheet,key,derived.items,derived.metadata,casting,derived.spellGrants)
                    addAll(printSpellRolls(readout,derived.metadata))
                }
            }
            section.prose(item?.name ?: reference.label().ifBlank { "Заклинание" },
                info?.description.orEmpty(),details.joinToString("\n"))
        }
        section.section(heading,false)?.let { add(it) }
    }
}

private fun printSpellRolls(spell:SpellReadout,metadata:HandbookMetadata):List<String> = buildList {
    val damage=spell.item.data["damage"].objectValue()
    if(damage["range_attack"]==JsonPrimitive(true))add("Атака заклинанием "+signed(spell.attack))
    fun save(label:String,rule:JsonObject) {
        val test=spellSavingThrow(rule,spell) ?: return
        val stat=spellAbilityNames.getOrNull(test["ability"].number()).orEmpty()
        val effect=if(test.text("onSuccess")=="half") " · половина урона" else ""
        add("$label · $stat · СЛ "+test["dc"].number()+effect)
    }
    save("Спасбросок",damage)
    val base=spell.item.data["lvl"].number()
    val circle=spell.reference["cast_level"].number(base).coerceAtLeast(base)
    for(option in spellRuleOptions(spell.item)) {
        if(option.key!="damage")save(option.label,option.rule)
        if(option.kind=="save")continue
        val types=option.rule["type_choices"].arrayValue().mapNotNull { it.referenceId() }.filter { it>0 }.distinct()
        val variants:List<Long?> = if(types.isEmpty()) listOf(null) else types
        val formulas=variants.mapNotNull { type ->
            val options=SpellRollOptions(kind=option.kind,optionKey=option.key,castLevel=circle,damageType=type)
            val terms=spellRollTerms(spell,option,options,metadata)
            if(terms.isEmpty())return@mapNotNull null
            val expression=terms.joinToString(" + ") { it.expression }.replace(" + -"," − ")
            val labels=terms.map { it.label }.filter(String::isNotBlank).distinct()
            (listOf(expression)+labels).joinToString(" · ")
        }.distinct()
        if(formulas.isNotEmpty()) {
            val count=spellInstances(option.rule,base,circle,spell.characterLevel)
            val title=if(option.rule.text("kind")=="temporary_hp") "Временные хиты" else option.label
            add(title+" · "+(if(count>1)"$count × " else "")+formulas.joinToString(" / "))
        }
    }
}
