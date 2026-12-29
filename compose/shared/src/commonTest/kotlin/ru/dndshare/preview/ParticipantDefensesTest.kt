package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.data.*
import ru.dndshare.preview.sessions.defenseSheet
import ru.dndshare.preview.sessions.combatDefenseSheet
import ru.dndshare.preview.sessions.hasEquippedDefinitions

class ParticipantDefensesTest {
    private val session=Campaign("room","Маяк","active",systemName="DND5e",rulesVersion="2014",systemId=1,sourceVersionId=1)
    private val master=SessionView(session,"gm")
    private val member=Json.parseToJsonElement("""{"charUuid":"one","version":4,"canOpenSheet":true,
        "templateName":"DND5","sourceVersion":"2024","sourceVersionId":2,"data":{"values":{"name":"Руна"}}}""").jsonObject

    @Test fun onlyAReadableDndMemberOfTheMastersRosterGetsDefenses() {
        assertNull(defenseSheet(master.copy(myRole="player",myCharUuid="one"),member))
        assertNull(defenseSheet(master,JsonObject(member- "canOpenSheet")))
        assertNull(defenseSheet(master,JsonObject(member+("canOpenSheet" to JsonPrimitive(false)))))
        assertNull(defenseSheet(master,JsonObject(member- "data")))
        for (template in listOf("CYBERPUNK_RED","VTM20"))
            assertNull(defenseSheet(master,JsonObject(member+("templateName" to JsonPrimitive(template)))))
        val resolved=assertNotNull(defenseSheet(master,member))
        assertEquals(2L,resolved.sourceVersionId)
        assertEquals("2024",resolved.sourceVersion)
        assertEquals(4L,resolved.version)
        assertEquals(0L,resolved.userId)
        assertEquals("2014",defenseSheet(master,JsonObject(member- "sourceVersion"))?.sourceVersion)
    }

    @Test fun unavailableEquipmentCannotBeReportedAsUnarmored() {
        val missing=CharacterSheet("DND5",0,Json.parseToJsonElement(
            """{"values":{"items":{"equipped":[{"item_id":481}]}}}""").jsonObject,1)
        assertFalse(hasEquippedDefinitions(missing,emptyMap()))
        assertTrue(hasEquippedDefinitions(missing,mapOf(481L to ru.dndshare.client.model.CatalogueItem(481,12,"Кольчуга"))))
        val adjustments=Json.parseToJsonElement("""[{"value":6,"readonly":true,"name":"Экипировано: Кольчуга"},
            {"value":1,"title":"Защита"},{"value":-2,"name":"Проклятие"}]""")
        assertEquals(listOf("Защита" to 1,"Проклятие" to -2),armorAdjustments(adjustments))
    }

    @Test fun targetSnapshotIsRequiredAndNpcOverrideWins() {
        fun model(snapshot:String)=combatDefenseSheet(Json.parseToJsonElement(
            """{"kind":"npc","npcUid":"bat","encounterId":12,"snapshot":$snapshot}""").jsonObject)
        assertNull(model("null"))
        assertNull(model("""{"combatant":{}}"""))
        assertNull(model("""{"combatant":{"override":{"ac":""}},"item":{"combat":{"ac":12}}}"""))
        assertEquals(12,model("""{"combatant":{"override":{"ac":null}},"item":{"combat":{"ac":12}}}""")?.npcArmorBase)
        val bat=assertNotNull(model("""{"combatant":{"override":{"ac":15}},"item":{"combat":{"ac":12}}}"""))
        assertEquals(15,bat.npcArmorBase)
        assertEquals("npc:12:bat",bat.key)
    }

    @Test fun passiveExplanationUsesTheResolvedScore() {
        fun formula(value:Int)=PassiveCheck(10,"Внимание",CheckValue(1,6,0,0,value)).formula
        assertEquals("10 +6",formula(16))
        assertEquals("10 +6 + 5 (преимущество)",formula(21))
        assertEquals("10 +6 − 5 (помеха)",formula(11))
    }
}
