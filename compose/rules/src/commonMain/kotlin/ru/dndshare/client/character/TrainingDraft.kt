package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

val defenseNames=linkedMapOf("resistance" to "Сопротивление","immunity" to "Невосприимчивость",
    "vulnerability" to "Уязвимость")
val proficiencyTypes=linkedMapOf("Доспехи" to 3L,"Оружие" to 4L,"Инструменты" to 5L,"Языки" to 6L)

/** Only the raw manual rows are editable. Granted labels are computed separately. */
data class TrainingDraft(
    val values:JsonObject,private val previous:JsonElement?,
) {
    companion object {
        fun read(sheet:CharacterSheet):TrainingDraft {
            val value=sheet.values["proficiencies"]
            require(value==null || value==JsonNull || value is JsonObject)
            return TrainingDraft(value.objectValue(),value)
        }
    }

    val names get()=proficiencyTypes.keys+values.keys
    fun section(name:String):TrainingDraft {
        val key=name.trim()
        require(key.isNotBlank() && names.none { it.equals(key,true) }) { "Укажите новое название раздела." }
        return copy(values=JsonObject(values+(key to JsonArray(emptyList()))))
    }
    fun drop(name:String):TrainingDraft {
        require(name !in proficiencyTypes && values[name] is JsonArray && values[name].arrayValue().isEmpty())
        return copy(values=JsonObject(values-name))
    }
    private fun group(key:String)=ManualSheetRows(values[key].arrayValue(),::proficiencyLabel)
    fun tags(key:String)=group(key).visible
    fun preserved(key:String)=group(key).preserved
    fun add(key:String,value:String):TrainingDraft {
        val tag=value.trim()
        require(key in names && (key !in values || values[key] is JsonArray))
        require(tag.isNotBlank() && tags(key).none { it.equals(tag,true) }) { "Укажите новое владение." }
        return copy(values=JsonObject(values+(key to JsonArray(values[key].arrayValue()+JsonPrimitive(tag)))))
    }
    fun remove(key:String,at:Int):TrainingDraft {
        val entries=group(key).remove(at)
        return copy(values=JsonObject(values+(key to JsonArray(entries))))
    }
    fun changes(sheet:CharacterSheet):List<SheetPatch> {
        require(sheet.values["proficiencies"]==previous) { "Владения уже изменились. Откройте настройки заново." }
        if (values==previous.objectValue()) return emptyList()
        return listOf(SheetPatch(path=sheetPath("values","proficiencies"),value=values))
    }
}

data class DefenseDraft(private val entries:List<JsonElement>,private val previous:JsonElement?) {
    private val editable=ManualSheetRows(entries,::manualDefenseRow)
    val rows get()=editable.visible
    val preserved get()=editable.preserved
    companion object {
        fun read(sheet:CharacterSheet):DefenseDraft {
            val value=sheet.values["defenses"]
            require(value==null || value==JsonNull || value is JsonArray)
            return DefenseDraft(value.arrayValue(),value)
        }
    }
    fun add()=copy(entries=entries+listOf(buildJsonObject { put("kind","resistance");put("damage_type",JsonNull) }))
    fun remove(index:Int)=copy(entries=editable.remove(index))
    fun update(index:Int,kind:String?=null,damage:Long?=null):DefenseDraft {
        require(index in rows.indices && (kind==null || kind in defenseNames) && (damage==null || damage>0))
        val row=rows[index].toMutableMap()
        if (kind!=null) row["kind"]=JsonPrimitive(kind)
        if (damage!=null) row["damage_type"]=JsonPrimitive(damage)
        return copy(entries=editable.replace(index,JsonObject(row)))
    }
    fun changes(sheet:CharacterSheet):List<SheetPatch> {
        require(sheet.values["defenses"]==previous) { "Защиты уже изменились. Откройте настройки заново." }
        if (entries==previous.arrayValue()) return emptyList()
        require(rows.all { it["damage_type"].referenceId()!=null || it in previous.arrayValue() }) { "Выберите тип урона." }
        return listOf(SheetPatch(path=sheetPath("values","defenses"),value=JsonArray(entries)))
    }
}
