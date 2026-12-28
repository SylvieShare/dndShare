package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import ru.dndshare.client.model.*
import kotlin.test.*

class PriorPreferencesTest {
    private val sources = listOf(GameSource(3,"Cyberpunk",listOf(Edition(4,3,"RED"))))
    private val guest = AccountState(checking=false)
    private val context = GameContext(3,"Cyberpunk",4,"RED")
    private val prior = PriorPreferences.read("4","""[7,"7",8,0,-1,null,{},[],true]""")

    @Test fun onlyKnownGuestEditionAndPositiveBookIds() {
        assertEquals(context,prior.guest(guest,sources))
        assertNull(prior.guest(guest.copy(checking=true),sources))
        assertNull(prior.guest(guest.copy(user=User(5,"u")),sources))
        assertNull(prior.guest(guest.copy(edition=GameContext(1,"DND5e",1,"2014")),sources))
        assertNull(prior.guest(guest,emptyList()))
        assertEquals(setOf(7L,8L),prior.books)
        for(raw in listOf("null","{}", "bad", "1".repeat(20000))) {
            assertEquals(PriorPreferences(null,emptySet()),PriorPreferences.read(raw,raw))
        }
    }

    @Test fun inheritedBooksNeverReplaceAnExplicitEmptySelection() = runTest {
        val db=Memory()
        val repo=Catalogue(Transport { _,_,_ -> error("no network") },db)
        assertTrue(repo.selectedBooks(1,emptySet(),prior).isEmpty())
        assertTrue(db.rows.isEmpty())
        assertEquals(setOf(8L),repo.selectedBooks(1,setOf(8L,9L),prior))
        assertEquals(setOf(8L),repo.selectedBooks(1))
        repo.saveBooks(1,emptySet())
        assertTrue(repo.selectedBooks(1,prior.books,prior).isEmpty())
        assertEquals(setOf(7L),repo.selectedBooks(2,setOf(7L),prior))
    }

    @Test fun lightweightModelsRemainADeviceChoiceAfterReload() = runTest {
        val db=Memory()
        val quality=MapQuality(db,true)
        quality.restore()
        assertEquals(true,quality.forced.value)
        quality.set(false)
        val next=MapQuality(db,true)
        next.restore()
        assertEquals(false,next.forced.value)
        assertEquals(setOf("device:maps:force-lod"),db.rows.keys)
    }

    @Test fun existingChoiceInAnotherTabWins() = runTest {
        val db=Memory()
        val account=Account(Transport { _,_,_ -> Response(200,"""{"auth":false}""") },db)
        account.restore()
        val other=GameContext(1,"DND5e",1,"2014")
        db.cache("guest:edition",other)
        account.inheritGuestEdition(context,account.state.value.revision)
        assertEquals(other,account.state.value.edition)
        assertEquals(other,db.record<GameContext>("guest:edition"))
    }
}
