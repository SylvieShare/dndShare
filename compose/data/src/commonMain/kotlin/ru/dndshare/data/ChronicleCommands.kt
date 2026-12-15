package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

enum class ChronicleStep { Save, Targets, Impact }

@Serializable
data class TableRoll(val target:JsonObject,val requestId:String,val plan:PreparedD20Roll)

@Serializable
data class ChroniclePending(
    val id:String, val eventId:Long,val owner:Long,val step:ChronicleStep,
    val body:JsonObject,val rolls:List<TableRoll>,
)

/** Persist the prepared dice and identities only. Retry reuses server d20 receipts. */
class ChronicleCommands internal constructor(
    private val http:Transport,private val local:LocalStore,private val user:User?,
    private val encounters:Encounters,private val catalogue:Catalogue,
) {
    private val queue=DocumentQueue(local,"table-requests")
    private val gate=Mutex()
    private fun root(view:SessionView)="/sessions/"+segment(view.session.uuid)
    private fun key(view:SessionView)="chronicle:"+segment(view.session.uuid)
    suspend fun pending(view:SessionView):ChroniclePending?=local.record(key(view))
    fun master(view:SessionView,event:JsonObject)=view.master && user!=null &&
        event["sessionOwnerUserId"].referenceId()==user.id && event["id"].referenceId()?.let { it>0 }==true &&
        event.text("sessionUuid").let { it.isBlank() || it==view.session.uuid }

    suspend fun scales(view:SessionView):List<JsonObject> {
        require(view.master)
        return http.json(root(view)+"/karmic-dice")["scales"].arrayValue().filterIsInstance<JsonObject>()
    }

    suspend fun targets(view:SessionView,event:JsonObject):List<JsonObject> {
        require(master(view,event))
        if (encounters.pending(view)!=null) throw Problem(409,"Сначала сохраните изменения боя.")
        return http.json(root(view)+"/save-targets")["targets"].arrayValue().filterIsInstance<JsonObject>()
            .filter { sequenceTargetKey(it)!=null }.distinctBy(::sequenceTargetKey)
    }

    suspend fun effects(event:JsonObject):List<JsonObject> {
        val id=event["data"].objectValue()["source"].objectValue()["itemId"].referenceId() ?: return emptyList()
        val item=catalogue.sheetItems(setOf(id))[id] ?: return emptyList()
        return item.data["status_effects"].arrayValue().filterIsInstance<JsonObject>().filter {
            it.text("key").isNotBlank() && it["effect"].referenceId()!=null && it.text("apply_on") in setOf("","any","impact")
        }
    }

    suspend fun submit(view:SessionView,event:JsonObject,step:ChronicleStep,chosen:List<JsonObject>,
                       plans:Map<String,PreparedD20Roll> = emptyMap(),effect:String="",outcome:String=""):JsonObject=gate.withLock {
        require(master(view,event))
        val data=event["data"].objectValue()
        require(data["sequence"] !is JsonObject)
        val save=data["savingThrow"].objectValue()
        val rows=save["results"].arrayValue().associate { it.jsonObject.text("key") to it.jsonObject }
        val id=requireNotNull(event["id"].referenceId())
        val actionId=Uuid.random().toString()
        val targets=chosen.associateBy { requireNotNull(sequenceTargetKey(it)) }
        require(targets.size==chosen.size && chosen.size<=50 && (step==ChronicleStep.Targets || chosen.isNotEmpty()))
        val rolls=mutableListOf<TableRoll>()
        val body=buildJsonObject {
            when (step) {
                ChronicleStep.Save -> {
                    require(save["ability"].number() in 1..6 && save["dc"].number() in 1..100)
                    for ((key,row) in targets) {
                        val plan=plans.getValue(key)
                        require(key !in rows && plan.request.kind=="saving_throw" && plan.request.ability==save["ability"].number().toLong())
                        rolls.add(TableRoll(requireNotNull(applicationTarget(row)),Uuid.random().toString(),plan))
                    }
                }
                ChronicleStep.Targets -> {
                    require(data["attackRoll"]==JsonPrimitive(true))
                    put("targets",JsonArray(chosen.map { requireNotNull(applicationTarget(it)) }))
                }
                ChronicleStep.Impact -> {
                    require(outcome in setOf("","success","failure") && (outcome.isBlank() || chosen.size==1))
                    val applied=data["impacts"].arrayValue().map { it.jsonObject.text("key") }
                    put("eventId",id)
                    put("clientActionId",actionId)
                    put("effectKey",effect)
                    put("targets",buildJsonArray {
                        for ((key,row) in targets) add(buildJsonObject {
                            require(key !in applied)
                            put("target",requireNotNull(applicationTarget(row)))
                            val result=rows[key]
                            if (result!=null) put("outcome",outcome.ifBlank {
                                if (result["success"]==JsonPrimitive(true)) "success" else "failure"
                            })
                        })
                    })
                }
            }
        }
        val request=ChroniclePending(actionId,id,requireNotNull(user).id,step,body,rolls)
        val record=key(view)
        queue.commit(record,LocalChange(record,null,WireJson.encodeToString(request)),true,
            mapOf("encounter:"+segment(view.session.uuid) to null))
        send(view,request)
    }

    suspend fun retry(view:SessionView,expected:ChroniclePending):JsonObject=gate.withLock {
        if (pending(view)!=expected) throw Problem(409,"Хроника изменилась в другом окне.")
        send(view,expected)
    }

    private suspend fun roll(view:SessionView,row:TableRoll):JsonObject {
        val response=http.json(root(view)+"/d20","POST",buildJsonObject {
            put("requestId",row.requestId)
            put("kind","saving_throw")
            put("mode",row.plan.mode)
            for (field in listOf("charUuid","npcUid")) row.target[field]?.let { put(field,it) }
        })
        val dice=response["rolls"].arrayValue().map { it.number() }
        if (dice.size!=(if(row.plan.mode=="normal") 1 else 2) || dice.any { it !in 1..20 })
            throw Problem(502,"Сервер не подтвердил бросок.")
        val result=resolvePreparedD20(row.plan,dice)
        val karma=if (response["karmic"]==JsonPrimitive(true)) buildJsonObject {
            put("before",response["balanceBefore"] ?: JsonNull)
            put("after",response["balanceAfter"] ?: JsonNull)
        } else null
        return buildJsonObject {
            put("target",row.target)
            put("result",diceResultData(result.copy(karmicDice=karma)))
        }
    }

    private suspend fun send(view:SessionView,request:ChroniclePending):JsonObject {
        if (!view.master || user?.id!=request.owner) throw Problem(403,"Действие доступно мастеру.")
        val raw=WireJson.encodeToString(request)
        val base=root(view)
        val eventPath=base+"/events/"+request.eventId
        val response=try {
            when(request.step) {
                ChronicleStep.Save -> {
                    val results=request.rolls.map { roll(view,it) }
                    http.json("$eventPath/saves","POST",buildJsonObject { put("results",JsonArray(results)) })
                }
                ChronicleStep.Targets -> http.json("$eventPath/attack-targets","PUT",request.body)
                ChronicleStep.Impact -> http.json("$base/impacts","POST",request.body)
            }
        } catch(e:Problem) {
            if (e.status in listOf(400,403,404,409,413,422)) queue.clearCommand(key(view),raw)
            throw e
        }
        val event=response["event"].objectValue()
        val data=event["data"].objectValue()
        val confirmed=when(request.step) {
            ChronicleStep.Save -> {
                val keys=data["savingThrow"].objectValue()["results"].arrayValue().map { it.jsonObject.text("key") }
                request.rolls.all { sequenceTargetKey(it.target) in keys }
            }
            ChronicleStep.Targets -> data["attackTargets"].arrayValue().map { sequenceTargetKey(it.objectValue()) }.toSet()==
                request.body["targets"].arrayValue().map { sequenceTargetKey(it.objectValue()) }.toSet()
            ChronicleStep.Impact -> {
                val keys=data["impacts"].arrayValue().map { it.jsonObject.text("key") }
                request.body["targets"].arrayValue().all { sequenceTargetKey(it.jsonObject["target"].objectValue()) in keys }
            }
        }
        if (event["id"].referenceId()!=request.eventId || !confirmed) throw Problem(502,"Результат ещё не подтверждён.")
        queue.clearCommand(key(view),raw)
        return event
    }
}
