package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.text

enum class StatSection { Ability, Save, Skill }

/** Preserve unknown fields, automatic grants and all unaffected skills.
 * The editor always refers to the same original stat, even during remote refreshes. */
class StatDraft private constructor(
    private val raw:JsonElement?,private val initialValue:JsonElement?,val id:String,val section:StatSection,val skill:String?,
    val score:ScoreDraft,val rank:Int,val title:String,
) {
    private val original=raw.objectValue()
    private val skills=original["skills"].objectValue()
    val removable get()=skill!=null && skill in skills && skill.toLongOrNull()?.let(::skillStat)!=id
    val valid get()=score.total!=null && when (section) {
        StatSection.Ability -> score.base.toIntOrNull() in 1..30
        StatSection.Save -> rank in 0..1
        StatSection.Skill -> rank in 0..2
    }
    fun current(sheet:CharacterSheet)=sheet.templateName=="DND5" && sheet.values[id]==raw &&
        (section!=StatSection.Ability || sheet.values.storedAbility(id)==initialValue)
    fun edit(score:ScoreDraft=this.score,rank:Int=this.rank,title:String=this.title)=
        StatDraft(raw,initialValue,id,section,skill,score,rank,title)

    fun changes(sheet:CharacterSheet,remove:Boolean=false):List<SheetPatch> {
        check(current(sheet)) { "Характеристика изменилась. Откройте её заново." }
        if (remove) {
            require(removable)
            return listOf(SheetPatch("remove",sheetPath("values",id,"skills",requireNotNull(skill))))
        }
        require(valid)
        val bonuses=score.save().getValue("bonuses")
        val updates=linkedMapOf<String,JsonElement>()
        when (section) {
            StatSection.Ability -> {
                val previous=ScoreDraft.read(initialValue)
                if (previous?.save()!=score.save()) updates["value"]=score.save()
            }
            StatSection.Save -> {
                if ((original["save_up"]==JsonPrimitive(true))!=(rank==1)) updates["save_up"]=JsonPrimitive(rank==1)
                if (original["save_bonuses"].arrayValue()!=bonuses) updates["save_bonuses"]=bonuses
            }
            StatSection.Skill -> {
                val key=requireNotNull(skill)
                val before=skills[key].objectValue()
                val after=before.toMutableMap()
                if (before["up"].number()!=rank) after["up"]=JsonPrimitive(rank)
                val previousTitle=before.text("override_title")
                if (title!=previousTitle && title.trim()!=previousTitle) after["override_title"]=JsonPrimitive(title.trim())
                if (before["bonuses"].arrayValue()!=bonuses) after["bonuses"]=bonuses
                if (after!=before) {
                    if (original["skills"] is JsonObject)
                        return listOf(SheetPatch(path=sheetPath("values",id,"skills",key),value=JsonObject(after)))
                    updates["skills"]=JsonObject(mapOf(key to JsonObject(after)))
                }
            }
        }
        if (updates.isEmpty()) return emptyList()
        if (raw !is JsonObject) return listOf(SheetPatch(path=sheetPath("values",id),value=JsonObject(updates)))
        return updates.map { (key,row) -> SheetPatch(path=sheetPath("values",id,key),value=row) }
    }

    companion object {
        fun read(sheet:CharacterSheet,id:String,section:StatSection,skill:String?=null):StatDraft? {
            require(id in creationStats && sheet.templateName=="DND5")
            require((section==StatSection.Skill)==(skill!=null))
            val raw=sheet.values[id]
            if (raw!=null && raw!=JsonNull && raw !is JsonObject) return null
            val stat=raw.objectValue()
            val skills=stat["skills"]
            if (section==StatSection.Skill && skills!=null && skills!=JsonNull && skills !is JsonObject) return null
            if (skill!=null && (skill.isBlank() || skill !in statSkills(id,stat))) return null
            val entry=skill?.let { skills.objectValue()[it] }
            if (entry!=null && entry!=JsonNull && entry !is JsonObject) return null
            val row=entry.objectValue()
            val value=when(section) {
                StatSection.Ability -> sheet.values.storedAbility(id)
                StatSection.Save -> buildJsonObject { stat["save_bonuses"]?.let { put("bonuses",it) } }
                StatSection.Skill -> buildJsonObject { row["bonuses"]?.let { put("bonuses",it) } }
            }
            val rank=if (section==StatSection.Save) {
                if (stat["save_up"]==JsonPrimitive(true)) 1 else 0
            } else row["up"].number()
            return StatDraft(raw,value,id,section,skill,ScoreDraft.read(value) ?: return null,rank,row.text("override_title"))
        }
    }
}
