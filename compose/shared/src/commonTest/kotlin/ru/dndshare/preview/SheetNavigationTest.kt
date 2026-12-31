package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.characters.*

class SheetNavigationTest {
    @Test fun snapshotDifferencesDescribeChangedValuesRatherThanOnlyCollectionSizes() {
        val now=Json.parseToJsonElement("""{"values":{"hp":{"current":21},"notes":"Сегодня","items":[{"name":"Мел"}]}}""").jsonObject
        val old=Json.parseToJsonElement("""{"values":{"hp":{"current":15},"items":[{"name":"Верёвка"}]}}""").jsonObject
        val diff=snapshotDifferences(now,old)
        assertEquals(3,diff.size)
        assertEquals("Хиты › Текущее значение",diff.first().title)
        assertEquals(JsonPrimitive(15),diff.first().after)
        assertNull(diff[1].after)
        assertEquals("Инвентарь › №1 › Имя",diff.last().title)
        assertTrue(snapshotDifferences(now,now).isEmpty())
    }

    @Test fun calculatorDoesNotPublishToAnUnrelatedSession() {
        val memberships=listOf(CharacterSession("a","A"),CharacterSession("b","B"))
        assertEquals("a",activeSheetSession(memberships,null))
        assertEquals("b",activeSheetSession(memberships,"b"))
        assertNull(activeSheetSession(memberships,"revoked"))
        assertNull(activeSheetSession(emptyList(),null))
    }

    @Test fun sheetsKeepSessionScopeAndDoNotAddOneHistoryEntryPerTab() {
        val pushed=mutableListOf<String>()
        val replaced=mutableListOf<String>()
        val nav=Navigation("/sessions/party?view=npcs&npc=19") { pushed+=it }
        nav.replaceAddress={ replaced+=it }
        nav.setStartPage(true)
        nav.go("/char/hero?session=party")
        val key=nav.current.pageKey
        for (tab in linkedSheetTabs) {
            nav.sheetSection("hero",tab)
            assertEquals("/char/hero?tab=$tab&session=party",nav.current)
            assertEquals(key,nav.current.pageKey)
            assertEquals(3,nav.history().size)
        }
        nav.sheetSection("hero",null)
        assertEquals("/char/hero?session=party",nav.current)
        nav.sheetSection("other","spells")
        nav.sheetSection("hero","bad&session=other")
        assertEquals("/char/hero?session=party",nav.current)
        val exit=nav.sheetExit(true)
        assertEquals("/sessions/party?view=npcs&npc=19",exit.route)
        assertEquals("/sessions",nav.sheetExit(true,true).route)
        nav.replace(exit.route)
        assertEquals(listOf("/chars",exit.route),nav.history())
        assertEquals(exit.route,replaced.last())
        assertEquals(listOf("/char/hero?session=party"),pushed)
    }

    @Test fun directAndRestoredSheetLinksHaveASafeWayOut() {
        val nav=Navigation("/char/hero?tab=cyberware")
        nav.setStartPage(false)
        assertEquals("/handbook",nav.sheetExit(false).route)
        nav.restore("/char/hero?tab=roles")
        assertEquals(2,nav.history().size)
        nav.setStartPage(true)
        assertEquals("/chars",nav.sheetExit(true).route)
        nav.restore("/char/hero?tab=skills&session=other")
        assertNotEquals(nav.history()[1].pageKey,nav.current.pageKey)
        assertEquals("/sessions/other",nav.sheetExit(true).route)
        val guest=Navigation("/char/x?session=foreign")
        guest.setStartPage(false)
        assertEquals("/handbook",guest.sheetExit(false).route)
        assertEquals(listOf("base","skills","combat","cyberware","netrunning","inventory","roles","personality","journal"),redSheetIds)
        assertEquals(listOf("base","stats","abilities","advantages","personality","journal"),vampireSheetIds)
    }

    @Test fun combatIsTheTabDestinationAndTheOldGuideKeepsItsOwnLink() {
        val nav=Navigation("/char/hero?tab=journal&session=table")
        val depth=nav.history().size
        for ((reference,section) in listOf(false to "combat",true to "basic-actions",false to "combat")) {
            nav.sheetSection("hero",SheetTab.Reference.sectionId(reference))
            assertEquals("/char/hero?tab=$section&session=table",nav.current)
            assertEquals(depth,nav.history().size)
            assertEquals(SheetTab.Reference,sheetLinkTab(linkArgument(nav.current,"tab")))
        }
    }

    @Test fun allRoutesHaveAnAvailableDestination() {
        val expected=listOf("stats","health","states","weapons","spells","abilities","inventory","personality","journal","combat","basic-actions")
        assertEquals(linkedSheetTabs,expected.toSet()+"history"+redSheetIds+vampireSheetIds)
        for (tab in SheetTab.entries) assertEquals(tab,sheetLinkTab(tab.sectionId()))
        assertEquals(SheetTab.Stats,sheetLinkTab("health"))
        assertEquals(SheetTab.History,sheetLinkTab("history"))
        for (dnd in listOf(true,false)) for (wide in listOf(true,false)) {
            assertFalse(SheetTab.History in availableSheetTabs(dnd,wide,false,"History",owner=false))
        }
        val phone=availableSheetTabs(true,false,false,"Stats")
        assertEquals(phone,expected.map(::sheetLinkTab).distinct())
        assertEquals(SheetTab.Reference,sheetLinkTab("basic-actions"))
        assertEquals(phone-SheetTab.Stats,availableSheetTabs(true,true,false,"Stats"))
        assertEquals(phone-SheetTab.Diary,availableSheetTabs(true,false,true,"History"))
        assertEquals(phone+SheetTab.History,availableSheetTabs(true,false,false,"History"))
    }

    @Test fun historyMatchesInverseBySelectorAndSummarizesMetadataOutsideThePatchList() {
        val change=Json.parseToJsonElement("""{
          "patches":[{"op":"set","path":["values","hp","current"],"value":9},
            {"op":"remove","path":["values","items",{"id":"rope","idField":"uid"}]}],
          "inverse":[{"op":"insert","path":["values","items",{"idField":"uid","id":"rope"}],"value":{"name":"Верёвка"}},
            {"op":"set","path":["values","hp","current"],"value":14}],
          "metadata":[{"kind":"metadata","field":"publicVisible","before":false,"after":true},
            {"events":[{"action":"Урон"}]}]}""").jsonObject
        val rows=changeFields(change)
        assertEquals("14",historyValue(rows[0].before))
        assertEquals("9",historyValue(rows[0].after))
        assertEquals("Верёвка",historyValue(rows[1].before))
        assertEquals("Доступ по ссылке",rows[2].title)
        assertEquals("Да",historyValue(rows[2].after))
        assertEquals("Урон",historyValue(rows[3].after))
        assertEquals("Происхождение",changePath(sheetPath("values","person_origin")))
        assertEquals("Заметка",historyValue(JsonPrimitive("<p>Заметка</p>")))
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
