package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class StockDraftTest {
    private val master=SessionView(Campaign("table","Маяк","active"),"gm")
    private val base=CatalogueItem(71,1,"Клинок")
    private val magic=CatalogueItem(99,19,"Пламя",data=buildJsonObject {
        putJsonObject("weapon") { putJsonArray("allowed_base_item_ids") { add(71) } }
        putJsonObject("initial_charges") { put("mode","fixed");put("value",4) }
    })

    @Test fun buildsUnassignedEquipmentWithoutCopyingHandbookStatistics() {
        val records=listOf(base,magic).associateBy { it.id }
        fun configure(id:Long)=configureMagicItem(null,magic,null,mapOf(MagicEquipmentKind.Weapon to id),
            JsonObject(emptyMap()),emptyMap(),records,HandbookMetadata())
        assertFails { configure(72) }
        assertFails { StockDraft.catalogue(magic) }
        val weapon=StockDraft.catalogue(magic,configured=configure(71))
        assertEquals("weapon",weapon.source)
        assertEquals(setOf("item_id","magic_item_id","count","params"),weapon.entry.keys)
        assertEquals(99L,weapon.entry["magic_item_id"].referenceId())
        assertEquals(71L,weapon.entry["item_id"].referenceId())
        val stock=weapon.entry["params"].objectValue()["magic"].objectValue()
        assertEquals(4,stock["max_use"].number())
        assertEquals(4,stock["remaining"].number())
        assertEquals("weapon",StockDraft.catalogue(base).source)
        for (type in listOf(2L,10L)) assertEquals("items",StockDraft.catalogue(base.copy(typeId=type)).source)
        assertFails { StockDraft.catalogue(base.copy(hidden=true)) }
        assertFails { StockDraft.catalogue(base.copy(typeId=12)) }
        assertFails { StockDraft.custom(" ",1,"") }
        assertFails { StockDraft.custom("Запасы",1000,"") }
    }

    @Test fun masterMovesCellsWithExpectedPositions()=runTest {
        val calls=mutableListOf<JsonObject>()
        val (_,space)=login(Transport { path,method,raw ->
            when {
                path.endsWith("checkAuth")->alice
                path=="/api/sessions/table/inventory/key/move" && method=="POST"->{
                    calls+=WireJson.parseToJsonElement(requireNotNull(raw)).jsonObject
                    Response(200,"{}")
                }
                else->error("unexpected request")
            }
        },Memory())
        val repo=space.exchange
        assertFails { repo.moveStock(master.copy(myRole="player"),"key",0,1,"other") }
        assertFails { repo.moveStock(master,"key",-1,1,null) }
        assertFails { repo.moveStock(master,"key",0,1,"key") }
        repo.moveStock(master,"key",0,0,null)
        assertTrue(calls.isEmpty())
        repo.moveStock(master,"key",0,1,"other")
        repo.moveStock(master,"key",1,2,null)
        assertEquals(listOf(0,1),calls.map { it["fromSlot"].number() })
        assertEquals(listOf(1,2),calls.map { it["slot"].number() })
        assertEquals(listOf(JsonPrimitive("other"),JsonNull),calls.map { it["targetEntryId"] })
    }

    @Test fun preservesDescriptionAndReusesOperationWhenResponseIsLost()=runTest {
        val calls=mutableListOf<String>()
        val (_,space)=login(Transport { path,method,raw ->
            when {
                path.endsWith("checkAuth")->alice
                path=="/api/sessions/table/inventory" && method=="POST"->{
                    calls+=requireNotNull(raw)
                    if(calls.size==1) Response(0) else Response(200,"{}")
                }
                else->error("unexpected request")
            }
        },Memory())
        val repo=space.exchange
        val draft=StockDraft.custom("  Карта  ",3,"<p>Север</p>")
        assertFails { repo.addStock(master.copy(myRole="player",myCharUuid="hero"),draft) }
        assertTrue(calls.isEmpty())
        assertFailsWith<Problem> { repo.addStock(master,draft) }
        val pending=requireNotNull(repo.pending(master))
        assertEquals("Карта",pending.body.text("name"))
        val entry=pending.body["entry"].objectValue()
        assertEquals(3,entry["count"].number())
        assertEquals("<p>Север</p>",entry["override"].objectValue().text("desc"))
        assertTrue(pending.body.text("clientActionId").isNotBlank())
        repo.retry(master,pending)
        assertEquals(2,calls.size)
        assertEquals(calls[0],calls[1])
        assertNull(repo.pending(master))
    }
}
