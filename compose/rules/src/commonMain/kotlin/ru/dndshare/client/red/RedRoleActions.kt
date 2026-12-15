package ru.dndshare.client.red

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

val workshopSkills = listOf("basic-tech","cybertech","electronics-security-tech","weaponstech",
    "air-vehicle-tech","land-vehicle-tech","sea-vehicle-tech")

fun RedPlay.updateRole(expected:JsonObject,field:String,value:JsonElement):List<SheetPatch> {
    val current=roles.findUid(expected.text("uid"))
    require(current==expected) { "Роль изменилась. Откройте её заново." }
    require(field in setOf("notes","team","vehicles","choices"))
    return listOf(redPatch("roles",roles.change(current,current.set(field to value))))
}

fun redTeamLimit(rank:Int)=when {
    rank>=9 -> 3
    rank>=5 -> 2
    rank>=3 -> 1
    else -> 0
}

fun RedPlay.roleRecord(role:JsonObject,previous:JsonObject?,name:String,amount:Int,notes:String,
                       remove:Boolean=false):List<SheetPatch> {
    val vehicle=role.text("key")=="nomad"
    require(vehicle || role.text("key")=="exec")
    val field=if (vehicle) "vehicles" else "team"
    val rank=role["rank"].number()
    val limit=if (vehicle) rank else redTeamLimit(rank)
    val existing=role.records(field)
    require(existing.size==role[field].arrayValue().size)
    if (previous==null) require(!remove && existing.size<limit) { "Достигнут предел для этого ранга." }
    else require(existing.findUid(previous.text("uid"))==previous)
    if (remove) return updateRole(role,field,existing.change(requireNotNull(previous),null))
    val raw=previous ?: buildJsonObject { put("uid",Uuid.random().toString()) }
    val next=if (vehicle) {
        require(amount in 0..1000)
        if (previous==null) require(catalogue[name]?.redKind=="vehicle") { "Выберите транспорт." }
        else require(name==raw.text("key"))
        raw.set("key" to JsonPrimitive(name),"sdp" to JsonPrimitive(amount),"upgrades" to JsonPrimitive(notes))
    } else {
        require(name.isNotBlank() && amount in -100..100)
        raw.set("name" to JsonPrimitive(name.trim()),"loyalty" to JsonPrimitive(amount),"notes" to JsonPrimitive(notes))
    }
    val updated=if(previous==null) JsonArray(existing+listOf(next)) else existing.change(previous,next)
    return updateRole(role,field,updated)
}

fun RedPlay.toggleRecipe(role:JsonObject,key:String):List<SheetPatch> {
    require(role.text("key")=="medtech")
    val choices=role["choices"].objectValue()
    val codes=choices["knownRecipes"].arrayValue()
    val ref=JsonPrimitive(key)
    val next=if(ref in codes) codes.filterNot { it==ref } else {
        require(catalogue[key]?.redKind=="pharmaceutical")
        require(codes.size<choices["pharmaceuticals"].number()) { "Больше нет свободных мест." }
        codes+ref
    }
    return updateRole(role,"choices",choices.set("knownRecipes" to JsonArray(next)))
}

data class Workshop(val dv:Int,val time:String,val materials:Double)

fun RedPlay.workshop(key:String,mode:String):Workshop? {
    val item=catalogue[key] ?: return null
    require(mode in roleCosts("tech"))
    val price=if(item.redKind=="vehicle" && mode=="upgrade") 1000 else item.facts["price"].number()
    if (price<=0) return null
    val plan=core.data["workshop"].arrayValue().map { it.objectValue() }.firstOrNull { price<=it["price"].number() }
    val dv=plan?.get("dv").number(29)
    val time=plan?.text("time") ?: (((price.toLong()+9999)/10000).toString()+" мес.")
    val materials=when(mode) {
        "field","invention" -> 0.0
        "upgrade" -> price.toDouble()
        else -> plan?.get("materials")?.jsonPrimitive?.doubleOrNull ?: price/2.0
    }
    return Workshop(dv,time,materials)
}

fun RedPlay.workshopCheck(key:String,skill:String,mode:String):JsonObject {
    require(roles.any { it.text("key")=="tech" && it["rank"].number()>0 })
    require(skill in workshopSkills)
    val plan=requireNotNull(workshop(key,mode))
    return redSkillRequest(this,skill,"Мастерская · "+catalogue.getValue(key).name)
        .set("dv" to JsonPrimitive(plan.dv),"mode" to JsonPrimitive("tech:$mode"))
}
