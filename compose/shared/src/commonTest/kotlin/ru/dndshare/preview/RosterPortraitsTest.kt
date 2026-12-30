package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.sessions.RosterPortraits

class RosterPortraitsTest {
    private fun row(source:String)=Json.parseToJsonElement(source).jsonObject

    @Test fun groupingUsesIdentityAndDoesNotMutateTheRoster() {
        val members=listOf(row("""{"charId":1,"name":"Руна","color":"#ab2020","iconImageUrl":"/api/icon/a"}"""),
            row("""{"charId":2,"name":"Руна"}"""))
        val art=RosterPortraits(members,mapOf(10L to CatalogueItem(10,6,"Волк",svg="<svg/>")))
        val rows=listOf(
            row("""{"uid":"p1","type":"player","charId":1}"""),
            row("""{"uid":"p2","type":"player","charId":2}"""),
            row("""{"uid":"w1","type":"npc","itemId":10,"markerLetter":"B","override":{"name":"Альфа"}}"""),
            row("""{"uid":"w2","type":"npc","itemId":10}"""),
            row("""{"uid":"n1","type":"npc","override":{"name":"Страж"}}"""),
            row("""{"uid":"n2","type":"npc","override":{"name":" стРАЖ "}}"""))
        val groups=art.groups(rows+rows[0]+rows[2]+row("{}"))
        assertEquals(listOf("Руна","Руна","Волк × 2","Страж × 2"),groups.map { it.label })
        assertEquals("/api/icon/a",groups[0].portrait.text("imageUrl"))
        assertEquals("<svg/>",groups[2].portrait.text("svg"))
        assertEquals("",groups[2].portrait.text("letter"))
        assertEquals("B",art.portrait(rows[2]).text("letter"))
        assertEquals("Альфа",art.portrait(rows[2]).text("name"))
        assertEquals("#ab2020",art.portrait(rows[0]).text("color"))
        assertEquals("",art.portrait(rows[1]).text("color"))
        assertEquals(6,rows.size)
    }
}
