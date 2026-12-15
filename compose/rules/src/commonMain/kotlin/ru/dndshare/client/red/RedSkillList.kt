package ru.dndshare.client.red

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.text

data class RedSkillLine(val ref:JsonObject,val row:JsonObject) {
    val key=ref.text("key")
    val rank=row["rank"].number()
    val title=listOf(ref.text("name"),row.text("specialization")).filter(String::isNotBlank).joinToString(" · ")
    fun matches(group:String,query:String):Boolean {
        if (group=="trained" && rank<=0) return false
        if (group!="" && group!="trained" && group!=ref.text("groupKey")) return false
        val content=(title+" "+ref.text("statKey")).lowercase().replace('ё','е')
        return query.lowercase().replace('ё','е').split(" ").all { it in content }
    }
}

fun RedPlay.skillList():List<RedSkillLine> {
    val learned=skills.groupBy { it.text("key") }
    return core.skills.flatMap { ref ->
        val records=learned[ref.text("key")].orEmpty().ifEmpty { listOf(JsonObject(emptyMap())) }
        records.map { RedSkillLine(ref,it) }
    }
}
