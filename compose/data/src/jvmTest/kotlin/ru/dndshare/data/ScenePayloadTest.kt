package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.sceneBlockWidths

class ScenePayloadTest {
    @Test fun creationUsesSceneCoordinatesAndWebWidths() = runTest {
        val view=SessionView(Campaign("table","Партия","active"),"gm")
        for ((type,width) in sceneBlockWidths) {
            var sent=false
            val story=Story(Transport { path,method,text ->
                assertEquals("/api/sessions/table/scenes/15/items",path)
                assertEquals("POST",method)
                val data=Json.parseToJsonElement(requireNotNull(text)).jsonObject
                assertEquals(type,data.text("type"))
                assertEquals(width,data["width"].number())
                assertEquals(41,data["x"].number())
                assertFalse("id" in data || "positionX" in data || "name" in data)
                sent=true
                Response(201)
            },view)
            story.save(StoryKind.Block,15,null,buildJsonObject {
                put("type",type);put("title","Маяк");put("id",1);put("positionX",41);put("name","Ignore")
            })
            assertTrue(sent)
        }
        assertFailsWith<IllegalArgumentException> { Story(Transport { _,_,_ -> error("no call") },view.copy(myRole="player")) }
    }

    @Test fun titleOnlyEditCannotClearBodyOrMaterial() {
        val original=Json.parseToJsonElement("""{"id":2,"type":"image","title":"Порт","materialId":15,"data":{"note":"Север"}}""").jsonObject
        val changed=storyPayload(StoryKind.Block,original,buildJsonObject { put("title","В гавани") })
        assertEquals(JsonPrimitive(false),changed["dataChanged"])
        assertEquals(JsonPrimitive(false),changed["materialChanged"])
        assertFalse("type" in changed)
        assertEquals(original["data"],changed["data"])
        val image=storyPayload(StoryKind.Block,original,buildJsonObject { put("materialId",22) })
        assertEquals(JsonPrimitive(true),image["materialChanged"])
    }
}
