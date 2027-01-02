package ru.dndshare.preview

import kotlin.test.*
import ru.dndshare.preview.catalogue.collectionEdition
import ru.dndshare.data.*
import ru.dndshare.client.model.*

class NavigationTest {
    @Test fun onlyRestorePreviewFromItsOwnWizard() {
        val nav = Navigation()
        val preview = "/chars/preview"
        for (wizard in listOf("/chars/new/cyberpunk-red", "/chars/new/dnd5e", "/join/xyz?create=1", "/chars/new")) {
            nav.restoreHistory(listOf("/chars", wizard, preview))
            assertEquals(wizard, nav.current)
            assertEquals(wizard, previewOrigin("/#/chars/preview", "/#$wizard"))
            nav.back()
            assertEquals("/chars", nav.current)
        }
        assertEquals("/chars/new/cyberpunk-red", previewOrigin(preview, "/chars/new?system=cyberpunk-red"))
        for (other in listOf(null, "https://example.org/chars/new", "//chars/new", "/chars", "/join/abc", "/admin")) {
            assertNull(previewOrigin(preview, other))
        }
        assertNull(previewOrigin("/chars", "/chars/new"))
        nav.restoreHistory(listOf("/chars/new", "/admin", preview))
        assertEquals(preview, nav.current)
    }

    @Test fun oldBrowserPermalinksRespectBothTheOriginAndTheFirstFragment() {
        val nav=Navigation("/chars")
        assertTrue(nav.openLink("https://new.dndshare.ru/handbook?type=6#/char/hero?tab=weapons"))
        assertEquals("/char/hero?tab=weapons",nav.current)
        assertTrue(nav.openLink("dndshare-preview://open/char/old#/rules/basics#loop"))
        assertEquals("/rules/dnd5e/2014/basics#loop",nav.current)
        assertEquals(nav.current,Navigation("/rules/basics#loop").current)
        for (link in listOf("https://evil.invalid/handbook#/chars","https://dndshare.ru/api/account#/chars",
            "https://dndshare.ru//evil#/chars","https://dndshare.ru/handbook#//chars",
            "https://dndshare.ru/handbook#/chars#/account","https://dndshare.ru/handbook#/char/preview")) {
            assertFalse(nav.openLink(link),link)
            assertEquals("/rules/dnd5e/2014/basics#loop",nav.current)
        }
    }

    @Test fun indexShellAndEscapedQueryValuesKeepTheDestination() {
        val link="https://new.dndshare.ru/index.html#/char/hero?tab=weap%6Fns&session=table%2D2"
        val expected="/char/hero?tab=weapons&session=table-2"
        assertEquals(expected,Navigation(link).current)
        assertEquals(expected,appPath(expected))
        assertEquals("/sessions/table?view=npcs&npc=12",appPath("/sessions/table?view=%6Epcs&npc=%31%32"))
        assertEquals("/handbook/objects/5?item=2",appPath("/handbook/objects?type=%35&item=%32"))
        assertEquals("/rules/dnd5e/2014#basics",appPath("/handbook/rules#basics"))
        for (invalid in listOf("/other/index.html#/chars","/index.html#//other","/index.html#/char/a#/account"))
            assertNull(appPath(invalid), invalid)
        for (invalid in listOf("a%2Fb","a%5Cb","%252F","%00","x%26y","a%23b","%FF","%zz"))
            assertEquals("/char/hero",appPath("/char/hero?session=$invalid"))
    }

    @Test fun newLinkSupersedesExpiredEditorOnlyAfterAcceptance() {
        val nav=Navigation("/char/hero?tab=spells")
        nav.resolveOwner(7)
        nav.resolveOwner(null,expired=true)
        assertFalse(nav.openLink("https://example.org/char/other"))
        assertTrue(nav.renewingSession)
        var accept:(()->Unit)?=null
        nav.protectExit { accept=it;true }
        assertTrue(nav.openLink("https://dndshare.ru/sessions/table?view=events"))
        assertTrue(nav.renewingSession)
        assertNotNull(accept).invoke()
        assertFalse(nav.renewingSession)
        assertTrue(nav.auth)
        nav.resolveOwner(7)
        assertEquals("/sessions/table?view=events",nav.current)
        assertFalse(nav.history().any { it.contains("hero") })
    }

    @Test fun leavingProtectedRouteDismissesItsLoginWithoutLeakingThePreviousEditor() {
        val nav=Navigation("/account")
        nav.resolveOwner(null)
        nav.login()
        nav.restore("/handbook")
        assertFalse(nav.auth)
        nav.resolveOwner(7)
        nav.go("/char/hero")
        nav.resolveOwner(null,expired=true)
        nav.openLink("https://dndshare.ru/rules/basics")
        assertFalse(nav.auth || nav.renewingSession)
        nav.resolveOwner(7)
        assertEquals("/rules/dnd5e/2014/basics",nav.current)
    }

    @Test fun printRouteKeepsTheOriginalSectionAndSessionInBackHistory() {
        val nav=Navigation()
        val path="/char/runner?tab=combat&session=table"
        nav.go(path)
        assertEquals(path,nav.current)
        nav.printSheet()
        assertEquals("/char/runner/print",nav.current)
        nav.back()
        assertEquals(path,nav.current)
    }

    @Test fun launcherUsesVerifiedOwnerWithoutChangingHistoryOrSwallowingLinks() {
        val nav=Navigation()
        val signed=AccountState(user=User(7,"Игрок"),checking=false)
        assertEquals("/",nav.displayPath(AccountState()))
        assertEquals("/handbook",nav.displayPath(AccountState(checking=false)))
        assertEquals("/chars",nav.displayPath(signed))
        assertEquals("/chars",nav.displayPath(signed.copy(offline=true)))
        assertEquals(listOf("/"),nav.history())
        nav.resolveOwner(7)
        assertEquals(listOf("/chars"),nav.history())
        val link=Navigation("/char/hero?tab=weapons")
        assertEquals("/char/hero?tab=weapons",link.displayPath(signed))
        assertEquals("/char/hero?tab=weapons",link.displayPath(AccountState()))
    }

    @Test fun dictionarySelectionKeepsTheListScopeAndBackReturnsToTheType() {
        val route="/handbook/dictionary/1"
        assertEquals("$route/24",appPath("/handbook/dictionary?type=1&item=24"))
        assertEquals(route,"$route/24".pageKey)
        assertNotEquals(route,"/handbook/dictionary/2/24".pageKey)
        assertNull(appPath("/handbook/dictionary/1/0"))
        val nav=Navigation(route)
        nav.setStartPage(true)
        nav.go("$route/24")
        nav.replace("$route/31")
        nav.back()
        assertEquals(route,nav.current)
        assertEquals(listOf("/chars",route),nav.history())
    }

    @Test fun deepLinkedCardReturnsToItsListBeforeLeavingTheHandbook() {
        for (incoming in listOf(
            "/handbook/objects?type=5&item=12&sourceVersionId=2&q=A%26B&contentSourceIds=9,4&group=lvl&filters=%7B%22lvl%22%3A%5B0%5D%7D",
            "/handbook/dictionary?type=1&item=24",
        )) {
            val nav=Navigation(incoming)
            nav.resolveOwner(7)
            val card=nav.current
            val list=card.pageKey
            val addresses=mutableListOf<String>()
            nav.replaceAddress={addresses.add(it)}
            var confirm:(()->Unit)?=null
            nav.protectExit { confirm=it;true }
            nav.back()
            assertEquals(card,nav.current)
            assertNotNull(confirm).invoke()
            assertEquals(list,nav.current)
            assertEquals(listOf("/chars",list),nav.history())
            assertEquals(listOf(list),addresses)
            nav.back()
            assertEquals("/chars",nav.current)
        }
        val standalone=Navigation("/handbook/item/12?sourceVersionId=2")
        standalone.resolveOwner(null)
        standalone.back()
        assertEquals("/handbook",standalone.current)
    }

    @Test fun legacyLinkIncludesTypeAndEditionOnlyForDirectItems() {
        val link="/handbook/item/54?sourceVersionId=1"
        assertEquals("/handbook/objects/3?item=54&sourceVersionId=1",legacyRoute(link,3L))
        assertEquals(link,legacyRoute(link,null))
        assertEquals("/char/hero?tab=magic",legacyRoute("/char/hero?tab=magic",3L))
    }

    @Test fun revokedAdminRoutesAreRemovedFromBackAndRestoredLinks() {
        val replaced=mutableListOf<String>()
        val nav=Navigation("/chars") { replaced+=it }
        nav.setStartPage(true)
        nav.go("/sessions")
        nav.go("/admin?tab=users")
        nav.go("/admin?tab=logs")
        nav.restrictAdministration(false,true)
        assertEquals(listOf("/chars","/sessions","/admin?tab=error-reports"),nav.history())
        assertEquals(nav.current,replaced.last())
        nav.restrictAdministration(false,false)
        assertEquals("/sessions",nav.current)
        nav.restore("/admin?tab=users")
        nav.restrictAdministration(false,false)
        assertEquals("/sessions",nav.current)
        nav.back()
        assertEquals("/chars",nav.current)
    }

    @Test fun meetingLinkReplacesTheCurrentSessionAddress() {
        val nav=Navigation("/sessions/table?view=schedule&occurrence=21")
        assertEquals("/sessions/table?view=journal&occurrence=21",nav.current)
        val count=nav.history().size
        nav.sessionView("table","?view=journal&occurrence=24")
        assertEquals("/sessions/table?view=journal&occurrence=24",nav.current)
        assertEquals(count,nav.history().size)
        assertEquals("/sessions/table?view=journal",appPath("/sessions/table?view=schedule&occurrence=-2"))
    }

    @Test fun invitationLinksAreBoundedAndNeverAutoJoinFromUrl() {
        for (link in listOf(" ABC-123 ", "https://dndshare.ru/join/ABC-123?ref=123", "#/join/ABC-123/",
            "https://new.dndshare.ru/#/join/ABC-123")) assertEquals("ABC-123",invitationCode(link))
        for (bad in listOf("https://example.org/join/ABC","/char/hero","a b","a/b","a".repeat(129),""))
            assertNull(invitationCode(bad))
        val nav = Navigation("/join/abc")
        nav.go("/join/abc?create=1")
        nav.createdCharacter("new-id")
        assertEquals("/join/abc?character=new-id",nav.current)
        assertEquals("/join/abc",appPath("/join/abc?replaceExisting=true"))
        nav.go("/chars/new")
        nav.createdCharacter("other")
        assertEquals("/char/other",nav.current)
    }

    @Test fun resolvingRestoredHomeTrimsOnlyTheRoutesBeforeIt() {
        val nav = Navigation()
        nav.restoreHistory(listOf("/chars", "/sessions", "/handbook"))
        nav.resolveOwner(null)
        assertEquals(listOf("/handbook"), nav.history())
        nav.restoreHistory(listOf("/handbook", "/handbook/item/48", "/chars", "/char/hero"))
        nav.resolveOwner(7)
        assertEquals(listOf("/chars", "/char/hero"), nav.history())
    }

    @Test fun expiredLoginOnlyReturnsTheSameOwnerToTheInterruptedEditor() {
        val path="/char/hero?tab=journal"
        for (next in listOf(7L,9L)) {
            val nav=Navigation(path)
            nav.resolveOwner(7)
            nav.resolveOwner(null,expired=true)
            assertTrue(nav.renewingSession && nav.auth)
            assertEquals(listOf("/handbook"),nav.history())
            nav.resolveOwner(next)
            assertEquals(if(next==7L)path else "/chars",nav.current)
            assertFalse(nav.auth || nav.renewingSession)
        }
        val cancelled=Navigation(path)
        cancelled.resolveOwner(7)
        cancelled.resolveOwner(null,expired=true)
        cancelled.cancelAuth()
        cancelled.resolveOwner(7)
        assertEquals("/chars",cancelled.current)
        val gm=Navigation("/char/hero?session=table")
        gm.resolveOwner(7)
        gm.resolveOwner(null,expired=true)
        assertFalse(gm.auth || gm.renewingSession)
    }

    @Test fun leavingOwnerResetsHistoryAndInvalidatesPendingBack() {
        val addresses = mutableListOf<String>()
        val nav = Navigation("/sessions/table") { addresses += it }
        nav.resolveOwner(7)
        nav.go("/account")
        nav.settings = true
        var confirm: (() -> Unit)? = null
        nav.protectExit { confirm = it; true }
        nav.back()
        nav.resolveOwner(7)
        assertEquals("/account", nav.current)
        assertTrue(nav.settings)
        nav.resolveOwner(null)
        assertFalse(nav.settings)
        assertFalse(nav.auth)
        assertNotNull(confirm).invoke()
        assertEquals(listOf("/handbook"), nav.history())
        assertEquals("/handbook", addresses.last())
        nav.resolveOwner(8)
        nav.go("/sessions/table")
        nav.resolveOwner(9)
        assertEquals(listOf("/chars"), nav.history())
    }

    @Test fun switchingAccountsKeepsOnlyTheOpenPublicMapFromThePreviousStack() {
        val nav = Navigation()
        nav.resolveOwner(7)
        nav.go("/char/hero")
        nav.go("/map-screen/DEMO")
        val replaced = mutableListOf<String>()
        nav.replaceAddress = { replaced += it }
        nav.resolveOwner(null,expired=true)
        assertEquals(listOf("/handbook","/map-screen/DEMO"),nav.history())
        assertFalse(nav.auth || nav.renewingSession)
        nav.resolveOwner(9)
        assertEquals(listOf("/chars","/map-screen/DEMO"),nav.history())
        assertTrue(replaced.isEmpty())
        nav.back()
        assertEquals("/chars",nav.current)
    }

    @Test fun startupResolvesAccountAndPreservesDeepLinks() {
        val nav = Navigation()
        val replaced = mutableListOf<String>()
        nav.replaceAddress = { replaced += it }
        nav.setStartPage(signedIn = false)
        assertEquals(listOf("/handbook"), nav.history())
        nav.setStartPage(signedIn = true)
        assertEquals(listOf("/chars"), nav.history())
        assertEquals(listOf("/handbook", "/chars"), replaced)
        assertFalse(nav.canGoBack)

        val linked = Navigation("/char/hero?tab=spells")
        linked.setStartPage(signedIn = true)
        assertEquals("/char/hero?tab=spells", linked.current)
        linked.back()
        assertEquals(listOf("/chars"), linked.history())

        val restored = Navigation()
        restored.restoreHistory(listOf("/", "/chars", "/handbook/item/48"))
        restored.setStartPage(signedIn = true)
        assertEquals(listOf("/chars", "/handbook/item/48"), restored.history())
    }

    @Test fun historyRejectsUntrustedRoutesAndPreservesBack() {
        val rendered = mutableListOf<String>()
        val nav = Navigation("/handbook") { rendered += it }
        nav.go("/handbook/objects/9")
        nav.go("/handbook/item/12")
        nav.back()
        assertEquals("/handbook/objects/9", nav.current)
        nav.restore("/handbook")
        nav.back()
        assertEquals("/", nav.current)
        nav.go("https://example.org")
        assertEquals("/", nav.current)
        assertFalse(nav.canGoBack)
    }

    @Test fun appLinksAcceptOnlyKnownWebHostsAndLocalDestinations() {
        for (scheme in listOf("https","http")) for (host in listOf("dndshare.ru","www.dndshare.ru","new.dndshare.ru")) {
            val nav=Navigation()
            assertTrue(nav.openLink("$scheme://$host/char/hero?tab=spells&session=table"))
            assertEquals("/char/hero?tab=spells&session=table",nav.current)
            assertTrue(nav.openLink("$scheme://$host/#/sessions/table?view=npcs&npc=12"))
            assertEquals("/sessions/table?view=npcs&npc=12",nav.current)
        }
        val nav=Navigation("/chars")
        for (bad in listOf("https://legacy.dndshare.ru/char/a","http://dndshare.ru:80/char/a",
            "https://x@www.dndshare.ru/char/a","https://www.dndshare.ru.evil/char/a",
            "https://dndshare.ru/char/preview/print","https://dndshare.ru/chars/preview",
            "https://dndshare.ru/api/user/logout","dndshare-preview://open/maps-other",
            "https://new.dndshare.ru/char/a%2Fb")) assertFalse(nav.openLink(bad),bad)
        assertEquals("/chars",nav.current)
    }

    @Test fun warmLinksPreserveStackAndIgnoreInvalidDestinations() {
        val nav = Navigation("/chars")
        assertTrue(nav.openLink("dndshare-preview://open/char/abc"))
        assertTrue(nav.openLink("https://new.dndshare.ru/char/abc"))
        assertTrue(nav.openLink("https://dndshare.ru/handbook?item=45"))
        assertEquals("/handbook/item/45",nav.current)
        for (link in listOf("https://dndshare.ru.example/char/abc","https://user@dndshare.ru/char/abc",
            "dndshare-preview://open/api/user/logout","dndshare-preview://open/char/preview",
            "dndshare-preview://open@user/char/a","dndshare-preview://open//invalid","/char/a"))
            assertFalse(nav.openLink(link))
        assertEquals("/handbook/item/45",nav.current)
        nav.back()
        assertEquals("/char/abc",nav.current)
        nav.back()
        assertEquals("/chars",nav.current)
    }

    @Test fun accountEditionTakesPrecedenceOverDefault() {
        val source = GameSource(1, "DND5e", listOf(Edition(2, 1, "2024"), Edition(1, 1, "2014")))
        assertEquals("2014", listOf(source).preferred(null)?.version)
        assertEquals("2024", listOf(source).preferred(GameContext(1, "", 2))?.version)
        assertTrue(privateRoute("/sessions/example"))
        val diary = "/sessions/campaign?view=journal&occurrence=42"
        assertEquals(diary, appPath("/sessions/campaign?view=schedule&occurrence=42"))
        assertTrue(privateRoute(diary))
        assertEquals("/sessions/campaign?view=journal",appPath("/sessions/campaign?view=schedule"))
        assertEquals("/admin?tab=error-reports",appPath("/admin?tab=error-reports"))
        assertEquals("/admin?tab=ui-kit",appPath("/admin?tab=ui-kit"))
        assertTrue(privateRoute("/admin?tab=users"))
        assertTrue(privateRoute("/account"))
        assertFalse(privateRoute("/chars/new"))
        assertFalse(privateRoute("/char/public"))
    }

    @Test fun aLinkCannotApplyAnotherSystemsEditionToASpellList() {
        val game=GameSource(1,"DND5e",listOf(Edition(1,1,"2014"),Edition(1799,1,"2024")))
        val active=GameContext(2,"Vampire: TM",2,"V20")
        assertEquals(1L,collectionEdition(1,active,listOf(game),null))
        assertEquals(1799L,collectionEdition(1,active,listOf(game),game.context(game.versions.last())))
        assertNull(collectionEdition(2,active,listOf(game),null))
        assertNull(collectionEdition(22,active,listOf(game),null))
    }

    @Test fun facetLinksRoundTripWithBooksAndAnchors() {
        val filters=catalogueFilters("""{"classes.id":[12,15],"x":false}""")
        val raw="/handbook/objects?type=5&filters="+encodeQueryValue(filters.toString())+
            "&q=Свет&group=classes.id&sourceVersionId=2&contentSourceIds=4,3,4"
        val safe=assertNotNull(appPath(raw))
        assertEquals(safe,appPath(safe))
        assertEquals(filters,catalogueFilters(linkArgument(safe,"filters")))
        assertEquals("3,4",linkArgument(safe,"contentSourceIds"))
        assertEquals("/rules/dnd5e/2024#origin",appPath("/rules/dnd5e/2024#origin"))
    }

    @Test fun preserveSheetAndSearchIntent() {
        for (tab in linkedSheetTabs) {
            val url="/char/hero?tab=$tab&session=party"
            assertEquals(url,appPath(url))
            assertEquals(url,Navigation("/#$url").current)
        }
        assertEquals("/char/hero",appPath("/char/hero?tab=stats&tab=spells&session=../bad"))
        assertEquals("/maps/editor?copy=hall",appPath("/maps/editor?copy=hall"))
        val url=appPath("/handbook/objects?type=5&q=Огонь+%26+лёд%23&sourceVersionId=2")
        assertNotNull(url)
        assertEquals(url,appPath(url))
        assertEquals("Огонь & лёд#",linkArgument(url,"q"))
        assertEquals("2",linkArgument(url,"sourceVersionId"))
        assertEquals("/handbook/objects/5",appPath("/handbook/objects/5?q=%FF"))
        assertEquals("/handbook/objects/5",appPath("/handbook/objects/5?q=%00"))
    }

    @Test fun vueLinksBecomeSafeLocalPaths() {
        assertEquals("/maps/editor/hall", appPath("https://dndshare.ru/maps/editor?id=hall"))
        assertEquals("/handbook/item/48", appPath("/handbook?type=5&item=48"))
        assertEquals("/handbook/objects/5", appPath("/handbook/objects?type=5"))
        assertEquals("/handbook/dictionary/1/16", appPath("/handbook/dictionary?type=1&item=16"))
        assertEquals("/rules/dnd5e/2014/basics", appPath("/handbook/rules/basics"))
        assertEquals("/rules/dnd5e/2014/basics", appPath("/rules/basics"))
        assertEquals("/rules/dnd5e/2014/basics#loop", appPath("https://dndshare.ru/rules/basics#loop"))
        assertEquals("/join/abc", appPath("https://dndshare.ru/#/join/abc"))
        for (invalid in listOf("https://dndshare.ru.example.org/char/abc", "https://user@dndshare.ru/char/abc",
            "/char/../admin", "/sessions/%2F", "//evil", "/api/user/logout", "/handbook/item/0", "/char/abc/unknown")) {
            assertNull(appPath(invalid), invalid)
        }
    }

    @Test fun worldLinksUseTheCorrectEntityKeyAndRetainTheParentPage() {
        val nav=Navigation("/sessions")
        nav.go("/sessions/table")
        val published=mutableListOf<String>()
        nav.replaceAddress={ published.add(it) }
        for (kind in worldKinds) {
            val expected="/sessions/table?view="+kind.endpoint+"&"+kind.relationKey+"=42"
            assertEquals(expected,appPath("https://dndshare.ru"+expected+"&occurrence=21"))
            assertTrue(nav.openLink("dndshare-preview://open"+expected))
            val position=WorldBookmark().atAddress(expected)
            assertEquals(WorldRef(kind,42),position.focus)
            assertEquals(expected.substringAfter("table"),position.query())
            assertEquals("/sessions/table",nav.current.pageKey)
        }
        assertEquals("/sessions/table?view=npcs",appPath("/sessions/table?view=npcs&npc=-1&material=21"))
        assertEquals("/sessions/table?view=npcs",appPath("/sessions/table?view=npcs&npc=8&npc=4"))
        assertEquals("/sessions/table",appPath("/sessions/table?view=unknown&location=2"))
        val size=nav.history().size
        nav.sessionView("table","?view=quests&quest=10")
        nav.sessionView("other","?view=quests&quest=1")
        assertEquals(size,nav.history().size)
        assertEquals(listOf("/sessions/table?view=quests&quest=10"),published)
        val mark=WorldBookmark().select(StoryKind.Npc,WorldRef(StoryKind.Npc,1)).follow(WorldRef(StoryKind.Quest,10))
        assertEquals(mark,mark.atAddress(nav.current))
        assertNull(mark.atAddress("/sessions/table?view=story").focus)
    }

    @Test fun restoreKeepsParentsAndBoundsHistory() {
        val nav = Navigation("/maps")
        nav.go("/maps/editor?id=hall")
        val restored = Navigation()
        restored.restoreHistory(nav.history())
        assertEquals("/maps/editor/hall", restored.current)
        restored.back()
        assertEquals("/maps", restored.current)
        restored.restoreHistory((1..80).map { "/char/$it" })
        assertEquals(64, restored.history().size)
        assertEquals("/", restored.history().first())
    }

    @Test fun guardedNavigationDefersBackAndRejectsLateConfirmations() {
        val published=mutableListOf<String>()
        val replaced=mutableListOf<String>()
        val nav=Navigation("/maps") { published+=it }
        nav.replaceAddress={ replaced+=it }
        nav.go("/maps/editor/hall")
        val pending=mutableListOf<()->Unit>()
        nav.protectExit { pending.add(it);true }
        nav.back()
        assertEquals("/maps/editor/hall",nav.current)
        assertEquals(1,published.size)
        nav.restore("/chars")
        assertEquals(listOf("/maps/editor/hall"),replaced)
        pending[0]()
        assertEquals("/maps/editor/hall",nav.current)
        pending[1]()
        assertEquals("/chars",nav.current)
        assertEquals(listOf("/maps/editor/hall","/chars"),replaced)
        nav.back()
        assertEquals("/maps/editor/hall",nav.current)
        val dispose=nav.protectExit { pending.add(it);true }
        nav.replace("/maps")
        dispose()
        pending.last()()
        assertEquals("/maps/editor/hall",nav.current)
        nav.replace("/maps")
        assertEquals(listOf("/","/maps"),nav.history())
    }

    @Test fun dirtyEditorConfirmationHandlesLinksAndBackWithoutDuplicatingEntries() {
        val nav=Navigation("/maps/editor/hall")
        var accept:(()->Unit)?=null
        nav.protectExit { accept=it;true }
        assertTrue(nav.openLink("dndshare-preview://open/char/abc"))
        assertEquals("/maps/editor/hall",nav.current)
        accept?.invoke()
        assertEquals("/char/abc",nav.current)
        nav.back()
        assertEquals("/maps/editor/hall",nav.current)
        nav.protectExit { accept=it;true }
        nav.back()
        assertTrue(nav.canGoBack)
        accept?.invoke()
        assertEquals(listOf("/"),nav.history())
        nav.protectExit { false }
        nav.go("/maps")
        assertEquals("/maps",nav.current)
    }
}
