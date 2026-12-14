package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class GuideTest {
    @Test fun resultDependsOnRoleEditionAndLayoutButNotRevision() {
        val prior = GuideResult("character","edition:34","mobile","dismissed",1)
        assertTrue(prior.sameProfile(prior.copy(status="completed",revision=85)))
        assertFalse(prior.sameProfile(prior.copy(sourceKey="edition:35")))
        assertFalse(prior.sameProfile(prior.copy(device="desktop")))
        val dm = GuideResult("session-dm","unassigned","mobile","completed",12)
        assertFalse(dm.sameProfile(dm.copy(flowId="session-player")))
        assertFailsWith<IllegalArgumentException> { prior.copy(sourceKey="source:34").identity() }
        assertFailsWith<IllegalArgumentException> { dm.copy(sourceKey="edition:35").identity() }
    }

    @Test fun onlyTheCompletedProfileIsSent() = runTest {
        val writes = mutableListOf<JsonObject>()
        val api = AccountLibrary(Transport { path,method,text ->
            assertEquals("/api/account/tutorials",path)
            assertEquals("PUT",method)
            writes += Json.parseToJsonElement(requireNotNull(text)).jsonObject
            Response(204)
        })
        val key = GuideResult("session-player","source:17","desktop","completed",58)
        api.finish(key)
        assertFailsWith<IllegalArgumentException> { api.finish(key.copy(status="active")) }
        val payload = writes.single()
        assertEquals(setOf("flowId","sourceKey","device","status","revision"),payload.keys)
        assertEquals(JsonPrimitive("source:17"),payload["sourceKey"])
        assertEquals(JsonPrimitive(58),payload["revision"])
    }
}
