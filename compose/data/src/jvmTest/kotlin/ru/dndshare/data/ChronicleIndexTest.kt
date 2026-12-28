package ru.dndshare.data

import kotlin.test.*
import kotlinx.serialization.json.*

class ChronicleIndexTest {
    private val dm=SessionView(Campaign("table","Партия","active"),"gm")
    private fun row(id:Int,type:String,actor:String="",author:Int=7,action:String="Атака",data:String="{}")=buildJsonObject {
        put("id",id);put("type",type);put("actorName",actor);put("authorUserId",author)
        put("authorIsSessionOwner",author==7);put("action",action);put("data",Json.parseToJsonElement(data))
    }

    @Test fun categoriesAreUnionedInsideTheSelectedAuthorAndActor() {
        val index=ChronicleIndex(listOf(row(1,"dice_roll","Кобольд А"),row(2,"rest_completed","Лиора",8),
            row(3,"chapter_started"),row(4,"encounter_finished","Кобольд А"),row(5,"item_transfer","Лиора",8)),dm)
        assertEquals(listOf("name:кобольд а","name:лиора","system"),index.actors.map { it.first })
        val filter=ChronicleFilter(EventAuthor.Owner,"name:кобольд а",setOf(EventCategory.Dice,EventCategory.Combat))
        assertEquals(4,filter.size)
        assertEquals(listOf(4L,1L),index.lines(filter).map { it.entry.id })
        assertEquals(listOf(5L,2L),index.lines(ChronicleFilter(EventAuthor.Players,categories=setOf(EventCategory.Character))).map { it.entry.id })
        assertEquals(listOf(5L),index.lines(ChronicleFilter(categories=setOf(EventCategory.Exchange))).map { it.entry.id })
    }

    @Test fun adjacentGroupsRespectNpcIdentityAuthorAndSourceAndIgnoreHiddenRows() {
        fun wolf(id:Int,uid:String,author:Int=7)=row(id,"dice_roll","Волк",author,"Урон: Укус",
            """{"npcActor":{"uid":"$uid","letter":"А","name":"Волк"},"source":{"itemId":16,"name":"Укус"}}""")
        val index=ChronicleIndex(listOf(wolf(1,"a"),wolf(2,"b"),wolf(3,"b",8),wolf(4,"b",8),
            row(5,"chapter_started"),wolf(6,"b",8)),dm)
        val lines=index.lines(ChronicleFilter(categories=setOf(EventCategory.Dice)))
        assertEquals(listOf(true,false,false,true,true),lines.map { it.startActor })
        assertEquals(lines.map { it.startActor },lines.map { it.startEntity })
        assertTrue(lines.all { it.entry.action=="Урон" })
        assertEquals(2,index.actors.count { it.first.startsWith("npc:") })
        assertEquals("",ChronicleEntry(row(1,"dice_roll",action="Инициатива")).action)
    }

    @Test fun unrelatedPrivateEventsAreExcludedBeforeCountsAndOptions() {
        val events=listOf(row(1,"chat_message","Один",8,data="""{"senderCharUuid":"a","recipientCharUuid":"b"}"""),
            row(2,"rps_challenge","Два",9,data="""{"senderCharUuid":"c","recipientCharUuid":"a"}"""))
        assertEquals(2,ChronicleIndex(events,dm).rows.size)
        val player=ChronicleIndex(events,dm.copy(myRole="player",myCharUuid="b"))
        assertEquals(listOf(1L),player.rows.map { it.id })
        assertEquals(listOf("Один"),player.actors.map { it.second })
        assertTrue(ChronicleIndex(events,dm.copy(myRole="player")).rows.isEmpty())
    }
}
