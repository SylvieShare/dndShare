package ru.dndshare.preview

import kotlin.test.*
import ru.dndshare.data.*
import ru.dndshare.preview.sessions.sessionTab
import ru.dndshare.preview.sessions.inFrame

class SessionAddressTest {
    private val gm=SessionView(Campaign("table","Порт","active"),"gm")
    private val player=gm.copy(myRole="player")
    private val base="/sessions/table"
    private val story=listOf("gm",base,"Сюжет")
    private val mark=WorldBookmark()

    @Test fun playerCanFollowChronicleLinksWithoutRestoringPrivateTabs() {
        val nav=Navigation("/handbook#/sessions/table?view=events")
        val party=listOf("player",base,"Партия")
        assertEquals("Хроника",sessionTab(player,nav.current,mark,party))
        nav.sessionView("table","")
        assertEquals("Партия",sessionTab(player,nav.current,mark,party))
        for (mode in listOf("settings","combat","maps","npcs","music","journal","story","globalMaps")) {
            nav.restore("$base?view=$mode")
            assertEquals("Партия",sessionTab(player,nav.current,mark,story))
        }
    }

    @Test fun timerClampsForSplitScreenAndNeverLeavesTheReachableArea() {
        assertEquals(BoardPoint(74f,105f),BoardPoint(640f,512f).inFrame(390f,280f,306f,165f))
        assertEquals(BoardPoint(10f,10f),BoardPoint(-64f,52f).inFrame(100f,98f,120f,100f))
    }

    @Test fun masterViewSurvivesRestartButCannotOverrideALinkOrRoleChange() {
        val music=mark.copy(primary="music")
        assertEquals("Музыка",sessionTab(gm,base,music))
        assertEquals("Партия",sessionTab(player,base,music))
        assertEquals("Сюжет",sessionTab(gm,base+"?view=story",music))
        assertEquals("NPC",sessionTab(gm,base+"?view=npcs",music.atAddress(base+"?view=npcs")))
        assertEquals("Сюжет",sessionTab(gm,base,mark.copy(primary="unknown")))
    }

    @Test fun explicitSessionViewWinsWhenReturningFromAnotherPage() {
        for (kind in worldKinds) {
            val url=base+"?view="+kind.endpoint+"&"+kind.relationKey+"=41"
            val position=mark.atAddress(url)
            assertEquals(WorldRef(kind,41),position.focus)
            assertEquals(ru.dndshare.preview.sessions.worldTabs.getValue(kind),sessionTab(gm,url,position,story))
            assertEquals("Партия",sessionTab(player,url,position,story))
        }
        assertEquals("Дневник",sessionTab(gm,base+"?view=journal&occurrence=42",mark,story))
        assertEquals("Карты",sessionTab(gm,base+"?view=maps",mark,story))
        val combat = base + "?view=combat"
        assertEquals(combat, Navigation(combat).current)
        val health = "/char/hero?session=table&tab=health"
        assertEquals("/char/hero?tab=health&session=table", Navigation(health).current)
        assertEquals("Бой", sessionTab(gm, combat, mark, story))
        assertEquals("Партия", sessionTab(player, combat, mark, story))
    }

    @Test fun inPlaceFieldBlocksExternalLinksUntilTheDecision() {
        val nav=Navigation("/sessions/table?view=locations&location=41")
        val guard=ru.dndshare.preview.sessions.WorldGuard()
        nav.protectExit(guard::defer)
        guard.editing=true
        nav.restore("/sessions/table?view=npcs&npc=53")
        assertEquals("/sessions/table?view=locations&location=41",nav.current)
        guard.saving=true
        nav.back()
        assertTrue(nav.canGoBack)
        guard.saving=false
        guard.editing=false
        nav.back()
        assertFalse(nav.canGoBack)
    }

    @Test fun stockIsTransientEvenWhenAnOlderSessionSavedItAsATab() {
        val stock=listOf("gm",base,"Инвентарь")
        assertEquals("Карты",sessionTab(gm,base,mark.copy(primary="maps"),stock))
        assertEquals("Сюжет",sessionTab(gm,base,mark,stock))
        assertEquals("Партия",sessionTab(player,base,mark,stock))
    }

    @Test fun localTabsBelongToTheirRoleAndOriginalAddress() {
        val chat=listOf("player",base,"Общение")
        val battle=listOf("gm",base,"Бой")
        assertEquals("Общение",sessionTab(player,base,mark,chat))
        assertEquals("Бой",sessionTab(gm,base,mark,battle))
        assertEquals("Сюжет",sessionTab(gm,base,mark,chat))
        assertEquals("Партия",sessionTab(player,base,mark,battle))
        assertEquals("Сюжет",sessionTab(gm,"/sessions/other",mark,battle))
    }
}
