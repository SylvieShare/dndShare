package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** A session owns the instance until a recipient accepts. The server assigns the uid. */
class StockDraft private constructor(val source:String,val name:String,val entry:JsonObject) {
    companion object {
        val types=listOf(2L,1L,10L,19L)

        fun custom(name:String,count:Int,description:String):StockDraft {
            val title=name.trim()
            require(title.length in 1..160 && count in 1..999)
            return StockDraft("items",title,buildJsonObject {
                put("count",count)
                putJsonObject("override") { put("name",title);put("desc",description) }
            })
        }

        fun catalogue(item:CatalogueItem,charges:Map<String,String> = emptyMap(),configured:JsonObject?=null):StockDraft {
            require(!item.hidden && item.id>0 && item.typeId in types)
            val weapon=item.typeId==1L || (item.typeId==19L && item.data["weapon"] is JsonObject)
            val entry=buildJsonObject {
                put("count",1)
                if (item.typeId==19L) {
                    requireNotNull(configured)
                    val base=requireNotNull(configured["item_id"].referenceId())
                    if (weapon) {
                        require(configured["magic_item_id"].referenceId()==item.id && base>0 && base!=item.id)
                        put("magic_item_id",item.id)
                    } else require(base==item.id && "magic_item_id" !in configured)
                    put("item_id",base)
                    put("params",configured["params"].objectValue())
                } else {
                    require(configured==null)
                    put("item_id",item.id)
                    put("params",newItemParams(item,charges))
                }
            }
            return StockDraft(if (weapon) "weapon" else "items",item.name,entry)
        }
    }
}
