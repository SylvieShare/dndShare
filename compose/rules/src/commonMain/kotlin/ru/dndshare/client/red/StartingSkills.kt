package ru.dndshare.client.red

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlin.uuid.Uuid
import ru.dndshare.client.character.number
import ru.dndshare.client.model.text

const val nativeLanguageGrant=4

/** Additional rows need identity independent of the catalogue key and the editable title. */
@Serializable
data class StartingSpecialization(val uid:String,val key:String,val name:String,val rank:Int=0)

fun RedCore.skillPrice(key:String)=byKey[key]?.get("costMultiplier").number(1).coerceAtLeast(1)

fun RedCore.skillCost(draft:RedDraft,base:Map<String,Int> = ranks(draft)):Int =
    skillCost(base)+(draft.nativeRank-nativeLanguageGrant).coerceAtLeast(0)*skillPrice("language")+
        draft.extraSkills.sumOf { it.rank*skillPrice(it.key) }

fun RedCore.specialtyOptions(draft:RedDraft):List<JsonObject> {
    if (draft.method=="streetrat") return emptyList()
    val allowed=ranks(draft).keys
    return skills.filter { it.text("key") in allowed && it.text("specializationKind").isNotBlank() }
}

internal fun RedCore.specializationIssue(draft:RedDraft,base:Map<String,Int>):String? {
    if (draft.nativeRank !in nativeLanguageGrant..maxSkill) return "Проверьте ранг родного языка."
    if (draft.method=="streetrat" && (draft.extraSkills.isNotEmpty() || draft.nativeRank!=nativeLanguageGrant))
        return "Шаблон роли не допускает дополнительных рангов."
    val titles=mutableSetOf<Pair<String,String>>()
    val ids=mutableSetOf<String>()
    for ((key,rank) in base) if (rank>0) specialization(draft,key)?.let { titles+=key to it.trim().lowercase() }
    titles+="language" to draft.language.trim().lowercase()
    for (row in draft.extraSkills) {
        if (row.uid.isBlank() || !ids.add(row.uid) || row.key !in base ||
            byKey[row.key]?.text("specializationKind").isNullOrBlank()) return "Проверьте доступность специализации."
        if (row.rank !in 0..maxSkill) return "Проверьте ранг специализации."
        if (row.name.isBlank()) return "Введите название специализации."
        if (!titles.add(row.key to row.name.trim().lowercase())) return "Специализация «${row.name.trim()}» уже есть."
    }
    return null
}

fun RedCore.addSpecialization(draft:RedDraft,key:String,name:String):RedDraft {
    require(draft.method!="streetrat" && name.isNotBlank())
    val row=StartingSpecialization(Uuid.random().toString(),key,name.trim())
    val updated=draft.copy(extraSkills=draft.extraSkills+row)
    require(specializationIssue(updated,ranks(updated))==null) { "Проверьте название и доступность специализации." }
    return updated
}
