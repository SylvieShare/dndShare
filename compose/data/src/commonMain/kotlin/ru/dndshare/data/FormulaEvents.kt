package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** A local result can be explicitly shared. Never repeat the dice or
 * replay an inventory operation to recover the timeline event. */
@ConsistentCopyVisibility
@Serializable
data class PendingFormula internal constructor(val session:CharacterSession,val body:JsonObject) {
    val actionId get()=body.text("clientActionId")
    val title get()=body.text("action")
    val total get()=body["data"].objectValue()["result"].objectValue().text("total")
}

class FormulaEvents internal constructor(private val network:Transport,private val local:LocalStore) {
    private val gate=Mutex()
    private val queue=DocumentQueue(local,"table-requests")
    private fun key(id:String)="formula:"+segment(id)
    suspend fun pending(id:String):PendingFormula?=local.record(key(id))

    suspend fun publish(
        actor:String,session:CharacterSession,request:SheetRollRequest,roll:SheetRollResult,actionId:String,
    )=gate.withLock {
        require(request.formula!=null && request.title==roll.title && roll.selected==null)
        val allowed=setOf("entryKey","castLevel","castId","damageType","savingThrow","temporaryHp","critical")
        val filtered=request.copy(eventData=JsonObject(request.eventData.filterKeys { it in allowed }))
        submit(actor,session,"dice_roll",roll.title,diceEventData(filtered,roll),actionId)
    }

    suspend fun announce(actor:String,session:CharacterSession,notice:SpellSaveNotice,actionId:String)=gate.withLock {
        require(notice.dc in 1..100 && notice.ability in 1..6)
        require(notice.save["results"]==JsonArray(emptyList()))
        val data=JsonObject(notice.data.filterKeys { it in setOf("source","entryKey","savingThrow","castId") })
        submit(actor,session,"spell_used",notice.title,data,actionId)
    }

    private suspend fun submit(
        actor:String,session:CharacterSession,type:String,title:String,data:JsonObject,actionId:String,
    ) {
        require(title.isNotBlank() && title.length<=255) { "Название слишком длинное для хроники." }
        require(actionId==Uuid.parse(actionId).toString())
        segment(session.uuid)
        val command=PendingFormula(session,buildJsonObject {
            put("type",type);put("action",title);put("data",data)
            put("actorCharUuid",segment(actor));put("visibility","public");put("clientActionId",actionId)
        })
        if (pending(actor)!=null) throw Problem(409,"Сначала проверьте отправку предыдущего результата.")
        queue.putCommand(key(actor),WireJson.encodeToString(command))
        send(actor,command)
    }

    suspend fun retry(actor:String,expected:PendingFormula)=gate.withLock {
        if (pending(actor)!=expected) throw Problem(409,"Состояние отправки изменилось. Обновите лист.")
        send(actor,expected)
    }

    private suspend fun send(actor:String,command:PendingFormula) {
        require(command.body.text("actorCharUuid")==actor && command.body.text("type") in setOf("dice_roll","spell_used"))
        val raw=WireJson.encodeToString(command)
        val path="/sessions/"+segment(command.session.uuid)+"/events"
        val result=try { network.json(path,"POST",command.body) }
        catch (failure:Problem) {
            if (failure.status in setOf(400,403,404,409,413,422)) queue.clearCommand(key(actor),raw)
            throw failure
        }
        val event=result["event"].objectValue()
        if (event.text("clientActionId")!=command.actionId || event.text("actorCharUuid")!=actor ||
            event.text("type")!=command.body.text("type") || (event["id"].referenceId() ?: 0L)<=0L)
            throw Problem(502,"Не удалось проверить запись в хронике. Получите подтверждение ещё раз.")
        queue.clearCommand(key(actor),raw)
    }
}
