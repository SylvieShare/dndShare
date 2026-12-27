package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.characters.*

class SheetNavigationTest {
    @Test fun calculatorDoesNotPublishToAnUnrelatedSession() {
        val memberships=listOf(CharacterSession("a","A"),CharacterSession("b","B"))
        assertEquals("a",activeSheetSession(memberships,null))
        assertEquals("b",activeSheetSession(memberships,"b"))
        assertNull(activeSheetSession(memberships,"revoked"))
        assertNull(activeSheetSession(emptyList(),null))
    }

    @Test fun allRoutesHaveAnAvailableDestination() {
        val expected=listOf("stats","weapons","spells","abilities","inventory","personality","journal","combat","basic-actions")
        assertEquals(linkedSheetTabs,expected.toSet())
        val phone=availableSheetTabs(true,false,false,"Stats")
        assertEquals(phone,expected.map(::sheetLinkTab).distinct())
        assertEquals(SheetTab.Reference,sheetLinkTab("basic-actions"))
        assertEquals(phone-SheetTab.Stats,availableSheetTabs(true,true,false,"Stats"))
        assertEquals(phone-SheetTab.Diary,availableSheetTabs(true,false,true,"History"))
        assertEquals(phone+SheetTab.History,availableSheetTabs(true,false,false,"History"))
    }

    @Test fun combatReusesOnlyAvailableWeaponsFromTheSameSheet() {
        fun weapon(uid:String,count:Int=1)=buildJsonObject {
            put("uid",uid);put("item_id",11);put("count",count)
        }
        val entries=listOf(weapon("a"),weapon("b",0),weapon(""),weapon("c"),buildJsonObject {
            put("uid","missing");put("item_id",999)
        })
        val data=buildJsonObject { putJsonObject("values") { put("weapon",JsonArray(entries)) } }
        val sheet=CharacterSheet("DND5",1,data,1)
        val items=mapOf(11L to CatalogueItem(11,1,"Клинок"))
        val combat=CombatActions(DndDerivedValues(sheet,items))
        assertEquals(entries,combat.weaponEntries)
        for (entry in entries) assertEquals(weaponReadout(sheet,entry,items,HandbookMetadata()),combat.weaponViews[entry])
        assertEquals(listOf("a","c"),combat.activeWeapons.map { it.entry.text("uid") })
        assertSame(combat.weaponViews[entries.first()],combat.activeWeapons.first())
    }
}
