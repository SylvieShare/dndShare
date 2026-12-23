package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.text

/** Vue's INPUT_INT_BLOCK accepts an initial scalar or a base with named adjustments. */
class ScoreDraft private constructor(
    private val source:JsonObject,
    val base:String,
    val rows:List<Adjustment>,
) {
    class Adjustment internal constructor(
        private val raw:JsonElement,
        val name:String=raw.bonusRow().text("name").ifBlank { raw.bonusRow().text("title") },
        val amount:String=raw.bonusRow().text("value").ifBlank { "0" },
        val rowKey: Any = Any(),
    ) {
        val locked = raw.bonusRow()["readonly"] == JsonPrimitive(true) ||
            raw.bonusRow()["source"].objectValue()["sourceId"].referenceId() != null
        val origin=raw.bonusRow().text("source_label")
        fun edit(name:String=this.name,amount:String=this.amount):Adjustment {
            require(!locked)
            return Adjustment(raw,name,amount,rowKey)
        }
        internal fun save():JsonElement {
            val before=Adjustment(raw)
            if (locked || (before.name==name && before.amount==amount)) return raw
            val row=raw.bonusRow()
            val key=if ("title" in row && "name" !in row) "title" else "name"
            return JsonObject(row + mapOf(key to JsonPrimitive(name), "value" to JsonPrimitive(amount.toInt())))
        }
    }

    val total:Long? get() {
        var value=base.toIntOrNull()?.toLong() ?: return null
        for (row in rows) value += row.amount.toIntOrNull() ?: return null
        return value
    }

    fun base(value:String)=ScoreDraft(source,value,rows)
    fun add()=ScoreDraft(source,base,rows+Adjustment(buildJsonObject { put("name","");put("value",0) }))
    fun adjust(index:Int,change:Adjustment.()->Adjustment):ScoreDraft {
        require(!rows[index].locked)
        return ScoreDraft(source,base,rows.toMutableList().apply { set(index,rows[index].change()) })
    }
    fun remove(index:Int):ScoreDraft {
        require(!rows[index].locked)
        return ScoreDraft(source,base,rows.filterIndexed { i,_ -> i!=index })
    }
    fun save():JsonObject {
        require(total!=null)
        return JsonObject(source+mapOf("base" to JsonPrimitive(base.toInt()),"bonuses" to JsonArray(rows.map { it.save() })))
    }

    companion object {
        fun read(value:JsonElement?):ScoreDraft? {
            val source=value.objectValue()
            if (value is JsonArray) return null
            val raw=if (value is JsonObject) value["base"] else value
            val base=if (raw==null || raw==JsonNull) 0 else (raw as? JsonPrimitive)?.intOrNull ?: return null
            val bonuses=source["bonuses"]
            if (bonuses!=null && bonuses!=JsonNull && bonuses !is JsonArray) return null
            val rows=bonuses.arrayValue().map {
                if (it is JsonArray || it.bonusRow()["value"] !is JsonPrimitive) return null
                Adjustment(it)
            }
            return ScoreDraft(source,base.toString(),rows).takeIf { it.total!=null }
        }
    }
}
