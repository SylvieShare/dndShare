package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.CharacterSheet
import ru.dndshare.client.model.text

class PartyAccessTest {
    private fun sheet(template:String,values:String)=CharacterSheet(template,7,
        buildJsonObject { put("values",Json.parseToJsonElement(values)) },1)

    @Test fun listAndOfferUseTheSameActiveStacks() {
        val hero=sheet("DND5","""{
          "items":{"equipped":[{"uid":"ring"},{"uid":"gone","params":{"magic":{"lost":true}}}],
            "sections":[{"items":[{"uid":"chalk","count":3},{"uid":"empty","count":0}]},
              {"items":[null,{"uid":"expired","params":{"creation":{"expired":true}}}]}]},
          "weapon":[{"uid":"bow"},{"uid":""}]
        }""")
        assertEquals(listOf("items" to "ring","items" to "chalk","weapon" to "bow"),
            hero.partyStacks().map { (source,item)->source to item.text("uid") }.toList())
        assertFalse(hero.hasPartyWallet())
    }

    @Test fun menuDoesNotConfuseOtherSystemsWithItemTransfers() {
        val runner=sheet("CYBERPUNK_RED","""{"inventory":{"entries":[{"uid":"gun"}]}}""")
        val vampire=sheet("VTM20","""{"money":{"amounts":{"1":25}}}""")
        assertTrue(runner.partyStacks().none())
        assertFalse(runner.hasPartyWallet())
        assertTrue(vampire.partyStacks().none())
        assertTrue(vampire.hasPartyWallet())
    }
}
