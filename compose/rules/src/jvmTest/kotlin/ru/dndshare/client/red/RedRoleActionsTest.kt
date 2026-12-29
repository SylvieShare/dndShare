package ru.dndshare.client.red

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class RedRoleActionsTest {
    private fun obj(raw:String)=Json.parseToJsonElement(raw).jsonObject
    private val values=obj("""{"roles":[
        {"key":"exec","uid":"assistant","rank":3,"notes":"Контракт"},
        {"key":"nomad","uid":"driver","rank":1},
        {"key":"medtech","uid":"doctor","rank":4,"choices":{"pharmaceuticals":1,"surgery":3}},
        {"key":"tech","uid":"maker","rank":4}
    ],"skills":[{"key":"basic-tech","uid":"wrench","rank":2},{"key":"science","uid":"botany",
                   "rank":3,"specialization":"Ботаника"}]}""")
    private val core=RedCore(obj("""{
        "workshop":[{"price":100,"dv":17,"time":"1 день","materials":50},
                    {"price":1000,"dv":24,"time":"2 недели","materials":500}],
        "skills":[{"key":"basic-tech","name":"Техника","groupKey":"technique","statKey":"TECH"},
                  {"key":"science","name":"Наука","groupKey":"education","statKey":"INT"}]}"""))
    private val items=mapOf(
        "ride" to CatalogueItem(40,20,"Транспорт",data=obj("""{"red_kind":"vehicle","facts":{"price":5000,"sdp":50}}""")),
        "p" to CatalogueItem(41,20,"Препарат",data=obj("""{"red_kind":"pharmaceutical","red_key":"p"}""")),
        "other" to CatalogueItem(42,20,"Другой",data=obj("""{"red_kind":"pharmaceutical","red_key":"other"}""")),
    )
    private val actor=RedPlay(values,core,items)
    private fun RedPlay.after(edits:List<SheetPatch>)=RedPlay(
        applySheetPatches(JsonObject(mapOf("values" to this.values)),edits)["values"].objectValue(),core,items)

    @Test fun recipesMustHaveAnAvailablePublicCatalogueKey() {
        val standard=items.getValue("p")
        assertTrue(standard.redRecipe())
        assertFalse(standard.copy(hidden=true).redRecipe())
        assertFalse(standard.copy(userId=7).redRecipe())
        assertFalse(standard.copy(data=obj("""{"red_kind":"pharmaceutical"}""")).redRecipe())
    }

    @Test fun limitsAndIdentitySurviveEditsAndStaleDialogs() {
        val role=actor.roles[0]
        val next=actor.after(actor.roleRecord(role,null," Лис ",2,"Связной"))
        val member=next.roles[0]["team"].arrayValue().single().jsonObject
        assertEquals("Лис",member.text("name"))
        assertFailsWith<IllegalArgumentException>{next.roleRecord(next.roles[0],null,"Друг",2,"")}
        assertFailsWith<IllegalArgumentException>{next.updateRole(role,"notes",JsonPrimitive("Поздно"))}
        val renamed=next.after(next.roleRecord(next.roles[0],member,"Тень",3,"Связной"))
        val current=renamed.roles[0]["team"].arrayValue().single().jsonObject
        assertEquals(member.text("uid"),current.text("uid"))
        assertEquals("Контракт",renamed.roles[0].text("notes"))
        val removed=renamed.after(renamed.roleRecord(renamed.roles[0],current,"",0,"",remove=true))
        assertTrue(removed.roles[0]["team"].arrayValue().isEmpty())
        assertEquals(actor.roles.drop(1),removed.roles.drop(1))
        assertEquals(listOf(0,1,2,3),listOf(1,3,5,9).map(::redTeamLimit))
    }

    @Test fun vehicleRecipeAndWorkshopRespectRoleContracts() {
        val changed=actor.after(actor.roleRecord(actor.roles[1],null,"ride",37,"Ремонт"))
        assertEquals(37,changed.roles[1]["vehicles"].arrayValue().single().objectValue()["sdp"].number())
        assertFailsWith<IllegalArgumentException>{changed.roleRecord(changed.roles[1],null,"ride",40,"")}
        val known=actor.after(actor.toggleRecipe(actor.roles[2],"p"))
        assertFailsWith<IllegalArgumentException>{known.toggleRecipe(known.roles[2],"other")}
        assertFailsWith<IllegalArgumentException>{known.assign("doctor","pharmaceuticals",0)}
        assertEquals(3,known.roles[2]["choices"].objectValue()["surgery"].number())
        val plan=actor.workshop("ride","upgrade")!!
        assertEquals(24,plan.dv)
        assertEquals(1000.0,plan.materials)
        val command=actor.workshopCheck("ride","basic-tech","upgrade")
        assertEquals("wrench",command.text("skillUid"))
        assertEquals("tech:upgrade",command.text("mode"))
        assertEquals(24,command["dv"].number())
        val line=actor.skillList().single { it.matches("education","Наука бот") }
        assertEquals("botany",line.row.text("uid"))
        assertTrue(line.matches("trained","INT"))
        assertFalse(line.matches("technique",""))
    }
}
