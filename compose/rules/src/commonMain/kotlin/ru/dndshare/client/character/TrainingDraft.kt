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
        require(name !in proficiencyTypes && values[name] is JsonArray)
        return copy(values=JsonObject(values-name))
    }
    fun tags(key:String)=values[key].arrayValue().map {
        if (it is JsonObject) it.label() else (it as? JsonPrimitive)?.contentOrNull.orEmpty()
    }
    fun add(key:String,value:String):TrainingDraft {
        val tag=value.trim()
        require(key in names && (key !in values || values[key] is JsonArray))
        require(tag.isNotBlank() && tags(key).none { it.equals(tag,true) }) { "Укажите новое владение." }
        return copy(values=JsonObject(values+(key to JsonArray(values[key].arrayValue()+JsonPrimitive(tag)))))
    }
    fun remove(key:String,at:Int):TrainingDraft {
        val entries=values[key].arrayValue().toMutableList()
        require(at in entries.indices)
        entries.removeAt(at)
        return copy(values=JsonObject(values+(key to JsonArray(entries))))
    }
    fun changes(sheet:CharacterSheet):List<SheetPatch> {
        require(sheet.values["proficiencies"]==previous) { "Владения уже изменились. Откройте настройки заново." }
        if (values==previous.objectValue()) return emptyList()
        return listOf(SheetPatch(path=sheetPath("values","proficiencies"),value=values))
    }
}

data class DefenseDraft(val rows:List<JsonObject>,private val previous:JsonElement?) {
    companion object {
        fun read(sheet:CharacterSheet):DefenseDraft {
            val value=sheet.values["defenses"]
            require(value==null || value==JsonNull || value is JsonArray && value.all { it is JsonObject })
            return DefenseDraft(value.arrayValue().filterIsInstance<JsonObject>(),value)
        }
    }
    fun add()=copy(rows=rows+listOf(buildJsonObject { put("kind","resistance");put("damage_type",JsonNull) }))
    fun remove(index:Int)=copy(rows=rows.toMutableList().apply { removeAt(index) })
    fun update(index:Int,kind:String?=null,damage:Long?=null):DefenseDraft {
        require(index in rows.indices && (kind==null || kind in defenseNames) && (damage==null || damage>0))
        val row=rows[index].toMutableMap()
        if (kind!=null) row["kind"]=JsonPrimitive(kind)
        if (damage!=null) row["damage_type"]=JsonPrimitive(damage)
        return copy(rows=rows.toMutableList().apply { set(index,JsonObject(row)) })
    }
    fun changes(sheet:CharacterSheet):List<SheetPatch> {
        require(sheet.values["defenses"]==previous) { "Защиты уже изменились. Откройте настройки заново." }
        if (rows==previous.arrayValue()) return emptyList()
        require(rows.all { it["damage_type"].referenceId()!=null || it in previous.arrayValue() }) { "Выберите тип урона." }
        return listOf(SheetPatch(path=sheetPath("values","defenses"),value=JsonArray(rows)))
    }
}
