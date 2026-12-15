package ru.dndshare.client.red

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** Known rooms on the character's fictional RED game board. Its checks are
 * dice requests. The shared Go rules own outcomes, action costs and REZ. */
enum class NetRoom(val wire:String,val title:String) {
    Password("password","Пароль"), File("file","Файл"), Control("control","Управляющий узел"),
    Ice("blackIce","Чёрный ЛЁД"), Demon("demon","Демон"), Program("program","Программа");

    val hasRez get()=this==Ice || this==Demon || this==Program
    val fields get()=when(this) {
        Demon -> mapOf("interface" to "Интерфейс","rez" to "REZ","netActions" to "NET-действия","combatNumber" to "Боевое число")
        Ice,Program -> mapOf("perception" to "PER","speed" to "SPD","attack" to "ATK","defense" to "DEF","rez" to "REZ")
        else -> mapOf("dv" to "Сложность")
    }
    companion object {
        fun from(key:String)=entries.firstOrNull { it.wire==key }
    }
}

data class DiscoveredRoom(
    val type:NetRoom=NetRoom.Password,val name:String="",val parent:String="",val preset:String="",
    val stats:Map<String,Int> = emptyMap(),
) {
    fun field(key:String)=stats[key] ?: if (key=="dv") 8 else 0
    fun choose(item:CatalogueItem):DiscoveredRoom {
        val category=requireNotNull(NetRoom.from(item.redKind))
        require(category==NetRoom.Ice || category==NetRoom.Demon)
        val fields=category.fields.keys.associateWith { key ->
            val value=when(key) {
                "attack" -> item.facts["atk"]
                "defense" -> item.facts["defense"] ?: item.facts["interface"]
                else -> item.facts[key]
            }
            value.number().coerceIn(0,100)
        }
        return copy(type=category,name=item.name,preset=item.redKey,stats=fields)
    }
}

class RedArchitecture(private val deck:RedDeck) {
    private val net=deck.net
    val nodes=net.records("nodes")
    val selected=nodes.singleOrNull { it.text("uid").isNotBlank() && it.text("uid")==net.text("nodeUid") }
    val project=net["virus"].objectValue()
    val cost=project["required"].number(1)
    val progress=project["spent"].number()
    val difficulty=project["dv"].number(10)
    val bottom=selected!=null && nodes.none { it.text("parentUid")==selected.text("uid") }
    val ready=deck.connected && bottom && cost in 1..1000 && progress>=cost && difficulty in 1..30
    val canInvest=deck.connected && bottom && deck.remaining>0 && progress in 0 until cost && cost<=1000
    val canEdit=nodes.size==net["nodes"].arrayValue().size &&
        nodes.all { it.text("uid").isNotBlank() } && nodes.distinctBy { it.text("uid") }.size==nodes.size

    private fun save(vararg values:Pair<String,JsonElement>):List<SheetPatch> {
        require(canEdit) { "В списке узлов есть повторяющиеся или отсутствующие идентификаторы." }
        return listOf(redPatch("netrunning",net.set(*values)))
    }

    fun add(draft:DiscoveredRoom,catalogue:Map<String,CatalogueItem>):List<SheetPatch> {
        require(draft.parent.isEmpty() || nodes.any { it.text("uid")==draft.parent }) { "Укажите существующий узел." }
        if (draft.preset.isNotEmpty())
            require(catalogue[draft.preset]?.redKind==draft.type.wire) { "Шаблон недоступен." }
        val uid=Uuid.random().toString()
        val row=buildJsonObject {
            put("uid",uid)
            put("name",draft.name.trim().ifBlank { draft.type.title })
            put("type",draft.type.wire)
            put("key",draft.preset.ifBlank { null }?.let(::JsonPrimitive) ?: JsonNull)
            put("parentUid",draft.parent.ifBlank { null }?.let(::JsonPrimitive) ?: JsonNull)
            for (key in draft.type.fields.keys) {
                val value=draft.field(key)
                require(if (key=="dv") value in 1..30 else value in 0..100)
                put(key,value)
            }
        }
        return save("nodes" to JsonArray(nodes+listOf(row)),"nodeUid" to JsonPrimitive(net.text("nodeUid").ifBlank { uid }))
    }

    fun moveError(uid:String):String? {
        val target=nodes.singleOrNull { it.text("uid")==uid } ?: return "Узел недоступен."
        if (net["immobilizedTurns"].number()>0) return "Движение временно заблокировано."
        val from=selected ?: return null
        if (uid==from.text("uid")) return "Текущий узел"
        if (uid==from.text("parentUid")) return null
        if (target.text("parentUid")!=from.text("uid")) return "Доступен переход только по связи."
        if (from.text("type")=="password" && from["unlocked"]!=JsonPrimitive(true))
            return "Сначала пройдите проверку пароля."
        return null
    }

    fun move(uid:String):List<SheetPatch> {
        val issue=moveError(uid)
        require(issue==null) { issue.orEmpty() }
        return save("nodeUid" to JsonPrimitive(uid))
    }

    fun remove(uid:String):List<SheetPatch> {
        val row=nodes.findUid(uid)
        require(nodes.none { it.text("parentUid")==uid }) { "Сначала удалите дочерние узлы." }
        val updated=nodes.change(row,null)
        return if (net.text("nodeUid")==uid)
            save("nodes" to updated,"nodeUid" to (row["parentUid"] ?: JsonNull))
        else save("nodes" to updated)
    }

    fun rez(uid:String,value:Int):List<SheetPatch> {
        val old=nodes.findUid(uid)
        require(NetRoom.from(old.text("type"))?.hasRez==true && value in 0..1000)
        return save("nodes" to nodes.change(old,old.set("rez" to JsonPrimitive(value))))
    }

    fun project(description:String,required:Int,dv:Int):List<SheetPatch> {
        require(required in 1..1000 && dv in 1..30) { "Проверьте сложность и число игровых действий." }
        return save("virus" to project.set("description" to JsonPrimitive(description),"dv" to JsonPrimitive(dv),
            "required" to JsonPrimitive(required),"spent" to JsonPrimitive(if (required==cost) progress else 0)))
    }

    fun invest():List<SheetPatch> {
        require(canInvest) { "Нужны свободные действия и нижний узел архитектуры." }
        val used=minOf(deck.remaining,cost-progress)
        return save("actionsRemaining" to JsonPrimitive(deck.remaining-used),"virus" to project.set(
            "required" to JsonPrimitive(cost),"dv" to JsonPrimitive(difficulty),"spent" to JsonPrimitive(progress+used)))
    }

    fun projectRoll():JsonObject {
        require(ready)
        return buildJsonObject {
            put("kind","interface");put("mode","virus");put("dv",difficulty);put("title","Размещение вируса")
        }
    }

    fun actions(uid:String):List<JsonObject> {
        val row=nodes.findUid(uid)
        val type=NetRoom.from(row.text("type")) ?: return emptyList()
        if (!deck.connected || !canEdit) return emptyList()
        val label=row.text("name").ifBlank { type.title }
        return buildList {
            fun offer(mode:String,title:String,cost:Int=1) {
                if (deck.remaining<cost) return
                add(buildJsonObject {
                    put("kind",if (mode=="net-threat") mode else "interface")
                    if (mode!="net-threat") put("mode",mode)
                    put("targetNodeUid",uid)
                    put("title",title+" · "+label.take(60))
                    if (!type.hasRez) put("dv",row["dv"].number(8))
                    if (mode=="zap") put("targetType",if (type==NetRoom.Ice) "blackIce" else "program")
                })
            }
            when(type) {
                NetRoom.Password -> offer("backdoor","Взломать")
                NetRoom.Control -> offer("control","Захватить контроль")
                NetRoom.File -> offer("eyedee","Опознать")
                else -> {
                    if (type==NetRoom.Ice) offer("speed","Первое столкновение",0)
                    offer("zap","Разряд")
                    if (type==NetRoom.Ice && net["slideUsed"]!=JsonPrimitive(true)) offer("slide","Ускользнуть")
                    if (type==NetRoom.Ice && row.text("key").isNotBlank() && row["rez"].number()>0 &&
                        row["attackedThisTurn"]!=JsonPrimitive(true)) offer("net-threat","Ход Чёрного ЛЬДА",0)
                }
            }
        }
    }
}
