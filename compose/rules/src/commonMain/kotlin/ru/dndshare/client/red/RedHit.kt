package ru.dndshare.client.red

import kotlinx.serialization.json.*

/** Same inputs for a sheet preview and a GM impact. Only the server commits encounter damage. */
data class RedHit(
    val location:String="body", val mode:String="full", val wear:Int=1,
    val critical:Boolean=false, val nonlethal:Boolean=false,
) {
    init {
        require(location=="body" || location=="head")
        require(mode in listOf("full","half","ignore") && wear in 0..10)
    }

    fun protection(sp:Int)=when(mode) {
        "ignore" -> 0
        "half" -> (sp+1)/2
        else -> sp
    }

    fun packet()=buildJsonObject {
        put("location",location)
        put("armorMode",mode)
        put("critical",critical && !nonlethal)
        put("nonlethal",nonlethal)
        put("ablation",wear)
    }

    fun preview(amount:Int,current:Int,sp:Int,guard:Int=0,headMultiplier:Int=2):RedHealthChange {
        require(amount in 0..100000 && sp>=0)
        val resistance=protection(sp)
        val deflected=if (mode=="ignore") 0 else guard.coerceIn(0,amount)
        val remainder=(amount-deflected-resistance).coerceAtLeast(0)
        val factor=if (location=="head") headMultiplier else 1
        val loss=remainder*factor + if (critical && !nonlethal) 5 else 0
        val left=(current-loss).coerceAtLeast(if(nonlethal) minOf(1,current) else 0)
        val ablation=if (remainder>0 && mode!="ignore" && !nonlethal) wear else 0
        return RedHealthChange(loss,resistance,ablation,emptyList(),left,remainder,deflected,
            !nonlethal && (critical || (current<=0 && loss>0)))
    }
}
