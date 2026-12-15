package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class ModelCatalogueTest {
    private val id="20000000-0000-4000-8000-000000000022"
    private val original=Json.parseToJsonElement("""{"id":"bridge","uuid":"$id","collection":"harbour",
        "name":"Мост","previewUrl":"url","behaviour":{"revision":5,"transitions":[]},
        "previewSignature":"a","assetBytes":{"lod":250},"blockers":[[[0,0],[1,0],[1,1]]]}""").jsonObject
    private val draft=JsonObject(original+("name" to JsonPrimitive("Подъёмный мост")))
    @Test fun adminOnlyKeepsIdentityAndChecksForChangedDefinitions()=runTest {
        val db=Memory()
        var writes=0
        var live=original
        val transport=Transport { path,method,text->
            when(method) {
                "GET" -> Response(200,JsonArray(listOf(live)).toString())
                "PUT" -> {
                    writes++
                    assertEquals("/api/maps/models/$id",path)
                    val data=Json.parseToJsonElement(requireNotNull(text)).jsonObject
                    assertEquals("bridge",data.text("id"))
                    assertEquals(id,data.text("uuid"))
                    assertEquals("",data.text("variantCode"))
                    assertEquals(original["blockers"],data["blockers"])
                    assertEquals(original["behaviour"],data["behaviour"])
                    assertNull(data["previewUrl"])
                    assertNull(data["assetBytes"])
                    assertNull(data["previewSignature"])
                    live=draft
                    Response(200,draft.toString())
                }
                else->error(method)
            }
        }
        val model=ModelCatalogue(transport,db,User(7,"test",listOf("ADMIN")))
        val other=ModelCatalogue(transport,db,User(8,"other"))
        assertEquals(403,assertFailsWith<Problem>{other.save(original,draft)}.status)
        assertFailsWith<IllegalArgumentException>{model.save(original,JsonObject(draft+("id" to JsonPrimitive("another"))))}
        assertEquals(draft,model.save(original,draft))
        assertEquals(409,assertFailsWith<Problem>{model.save(original,draft)}.status)
        assertEquals(1,writes)
    }
}
