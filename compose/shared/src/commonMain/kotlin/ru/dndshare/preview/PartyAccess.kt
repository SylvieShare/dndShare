package ru.dndshare.preview

import ru.dndshare.client.model.CharacterSession

/** Sheet and session UI share a selected session and one request for membership. */
internal data class PartyAccess(
    val character:String,
    val sessions:Request<List<CharacterSession>>,
    val selected:String?,
    val select:(String)->Unit,
    val ready:Boolean,
    val refresh:()->Unit,
)
