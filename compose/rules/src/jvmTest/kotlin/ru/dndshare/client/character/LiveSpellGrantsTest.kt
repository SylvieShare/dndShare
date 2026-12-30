package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class LiveSpellGrantsTest {
    private fun obj(raw:String)=Json.parseToJsonElement(raw).jsonObject
    private val cloak=CatalogueItem(71,19,"Плащ",data=obj("""{"activation":"equipped","attunement":"required",
        "granted_spells":[{"spell":91,"ability":5,"slotless":true}]}"""))
    private val spell=CatalogueItem(91,5,"Свет",data=obj("""{"lvl":0}"""))
    private val items=mapOf(71L to cloak,91L to spell)
    private fun instance(key:String)=obj("""{"uid":"$key","item_id":71,"params":{"magic":{"attuned":true}}}""")
    private val hero=CharacterSheet("DND5",1,obj("""{"values":{"lvl":{"level":2},
        "items":{"equipped":[${instance("one")},${instance("two")}],"sections":[]},
        "abilities_story":[{"id":999}],
        "spells":{"tabs":[{"key":"bard","spells":[{"id":91,"key":"learned"}]}],
        "grants":[{"key":"offline","id":91,"source":{"kind":"ability","item_id":999}},
        {"key":"custom","id":91,"source":{"kind":"manual"},"note":"сохранить"}]}}}"""),1)
    private fun CharacterSheet.apply(edits:List<SheetPatch>)=copy(data=applySheetPatches(data,edits))
    private fun CharacterSheet.keys()=values["spells"].objectValue()["grants"].arrayValue().map { it.objectValue().text("key") }
    private val one="magic_item:71:one:spell:91"
    private val two="magic_item:71:two:spell:91"

    @Test fun changingOneInstanceKeepsOtherCopiesAndUncachedGrantsInOneUndoStep() {
        val active=hero.apply(abilitySpellGrantPatches(hero,items))
        assertEquals(listOf("offline","custom",one,two),active.keys())
        val inventory=obj("""{"equipped":[${instance("two")}],"sections":[{"id":"bag","items":[${instance("one")}]}]}""")
        val move=SheetPatch(path=sheetPath("values","items"),value=inventory)
        val edits=reconcileFeatures(active,listOf(move),items,HandbookMetadata())
        assertEquals(2,edits.size)
        val after=active.apply(edits)
        assertEquals(listOf("offline","custom",two),after.keys())
        assertEquals(setOf("learned","custom",two),after.testedBook().keys)
        assertEquals("сохранить",findSpellReference(after,"custom")?.text("note"))
        val step=sheetHistoryStep(active.data,edits)
        assertEquals(active.data,after.apply(historyEdit(step,after.data,false).patches).data)
        assertTrue(abilitySpellGrantPatches(after,items).isEmpty())
        val equip=SheetPatch(path=sheetPath("values","items"),value=hero.values.getValue("items"))
        val back=after.apply(reconcileFeatures(after,listOf(equip),items,HandbookMetadata()))
        assertEquals(setOf("learned","custom",one,two),back.testedBook().keys)
    }

    private fun CharacterSheet.testedBook()=testBook(this,items)

    @Test fun staleRemoteGrantCannotBeRolledOrCastAndReadingDoesNotRewriteIt() {
        val active=hero.apply(abilitySpellGrantPatches(hero,items))
        val stale=active.apply(listOf(SheetPatch(path=sheetPath("values","items","equipped"),
            value=JsonArray(listOf(instance("two"))))))
        val before=stale.data
        assertEquals(listOf("custom",two),stale.availableGrants(items).map { it.text("key") })
        assertEquals(setOf("learned","custom",two),stale.testedBook().keys)
        assertFailsWith<IllegalStateException> { spellCastIntent(stale,obj("""{"entryKey":"$one"}"""),items,null) }
        assertFailsWith<IllegalStateException> { spellReadout(stale,one,items,HandbookMetadata(),active.testedBook().getValue(one)) }
        assertEquals(before,stale.data)
        assertTrue(one in stale.keys())
    }

    @Test fun missingCatalogueAndLostMagicNeverDiscardOtherRecords() {
        val active=hero.apply(abilitySpellGrantPatches(hero,items))
        assertTrue(abilitySpellGrantPatches(active,emptyMap()).isEmpty())
        val owner=CatalogueItem(999,18,"Дар",data=obj("""{"granted_spells":[{"spell":91}]}"""))
        assertTrue(active.availableGrants(items+(999L to owner)).any { it.text("key")=="offline" })
        val lost=JsonObject(instance("one")+("params" to obj("""{"magic":{"lost":true}}""")))
        val change=SheetPatch(path=sheetPath("values","items","equipped"),value=JsonArray(listOf(lost,instance("two"))))
        val after=active.apply(reconcileFeatures(active,listOf(change),items,HandbookMetadata()))
        assertEquals(listOf("offline","custom",two),after.keys())
    }
}
