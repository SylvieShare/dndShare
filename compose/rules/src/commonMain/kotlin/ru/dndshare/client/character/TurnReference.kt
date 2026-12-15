package ru.dndshare.client.character

import kotlinx.serialization.Serializable

@Serializable
data class TurnEntry(val id:String,val title:String,val icon:String,val tone:String,val summary:String,
                              val cost:String,val details:List<String>,val example:String?=null)

@Serializable
data class TurnReference(val entries:List<TurnEntry>,val source:String)
