package ru.dndshare.client.red

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/** Vue stores the free native language as a second language skill. Compose derives
 * that row from language, and indexes paid ranks by skill key. */
fun RedCore.priorDraft(source:String):RedDraft {
    val root=WireJson.parseToJsonElement(source).jsonObject
    val draft=root.getValue("draft").jsonObject
    val schema=draft.getValue("schemaVersion").jsonPrimitive.int
    require(schema in 1..2)
    val role=draft.text("role")
    val method=draft.text("method")
    require(roles.any { it.text("key")==role } && method in setOf("streetrat","edgerunner","complete"))
    val oldSteps=listOf("method","role","lifepath","stats","skills","equipment","cyberware","finish")
    val step=root.text("stepKey").ifBlank { oldSteps.getOrNull(root.text("step").toIntOrNull() ?: 0).orEmpty() }
    val steps=listOf("role","lifepath","method","stats","skills","equipment","finish")
    val position=steps.indexOf(if (step=="cyberware") "equipment" else step)
    require(position>=0)
    fun JsonObject.string(key:String,default:String=""):String {
        val raw=this[key]?.takeUnless { it is JsonNull } ?: return default
        require(raw.jsonPrimitive.isString)
        return raw.jsonPrimitive.content
    }
    fun strings(key:String)=draft[key]?.jsonObject?.let { obj -> obj.keys.associateWith { obj.string(it) } }.orEmpty()
    fun ints(key:String)=draft[key]?.jsonObject?.mapValues { it.value.jsonPrimitive.int }.orEmpty()
    val language=draft.string("nativeLanguage","Русский")
    val ranks=mutableMapOf<String,Int>()
    val specs=RedDraft().specializations.toMutableMap().apply { putAll(strings("specializations")) }
    for (entry in draft["skills"]?.jsonArray.orEmpty()) {
        val row=entry.jsonObject
        val key=row.string("key")
        val specialization=row.string("specialization").trim()
        val rank=row.getValue("rank").jsonPrimitive.int
        if (key=="language" && specialization==language.trim() && rank==4 && specialization!="Streetslang") continue
        require(key in byKey && key !in ranks && rank in 0..maxSkill)
        if (key=="language") require(specialization=="Streetslang")
        ranks[key]=rank
        if (specialization.isNotBlank() && key !in setOf("language","local-expert"))
            specs[key]=specialization
    }
    val rolls=draft["statRolls"]?.jsonArray.orEmpty().map { it.jsonPrimitive.int }
        .takeUnless { schema==1 && it.all { die->die==1 } }.orEmpty()
    require(rolls.all { it in 1..10 } && (rolls.isEmpty() || rolls.size==if(method=="streetrat") 1 else stats.size))
    val attributes=ints("stats")
    require(attributes.keys.all { key -> stats.any { it.text("key")==key } })
    val cart=draft["cart"]?.jsonArray.orEmpty().map { raw ->
        val row=raw.jsonObject
        RedLine(row.string("key"),row.getValue("count").jsonPrimitive.int,row.string("pool","general"),row.string("location")).also {
            require(it.key.isNotBlank() && it.count in 1..9999 && it.pool in setOf("general","fashion"))
        }
    }
    val choices=draft["roleChoices"]?.jsonObject
    choices?.forEach { (key,value) ->
        if (key=="knownRecipes" && role=="medtech") require(value.jsonArray.all { it.jsonPrimitive.isString })
        else require(key in roleCosts(role) && value.jsonPrimitive.int in 0..8)
    }
    return RedDraft(step=position,role=role,method=method,name=draft.string("name"),
        language=language,home=draft.string("homeArea","Твой дом"),life=strings("lifepath"),
        roleLife=strings("roleLifepath"),roleChoices=choices,rolls=rolls,stats=attributes,
        skills=ranks,specializations=specs,kit=ints("kitChoices"),cart=cart)
}
