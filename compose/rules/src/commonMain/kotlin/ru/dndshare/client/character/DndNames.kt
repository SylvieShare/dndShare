package ru.dndshare.client.character

import kotlin.random.Random

internal data class NameProfile(val key:String,val aliases:List<String>,val given:List<String>,val family:List<String>)

internal fun nameProfile(race:String):NameProfile {
    val label=race.lowercase().replace('ё','е').replace(Regex("[-_]+")," ")
    return nameProfiles.firstOrNull { profile -> profile.aliases.any { it in label } } ?: nameProfiles.last()
}

fun randomDndName(race:String,current:String,choose:(Int)->Int=Random.Default::nextInt):String {
    val profile=nameProfile(race)
    val first=profile.given[choose(profile.given.size)]
    val index=choose(profile.family.size)
    val candidate=first+" "+profile.family[index]
    return if (candidate==current.trim()) first+" "+profile.family[(index+1)%profile.family.size] else candidate
}
