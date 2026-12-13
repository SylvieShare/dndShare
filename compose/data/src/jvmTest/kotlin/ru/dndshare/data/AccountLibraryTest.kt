package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class AccountLibraryTest {
    @Test fun tutorialReadDoesNotResetProgressAndReplayTargetsOneDevice() = runTest {
        val calls = mutableListOf<String>()
        val lib = AccountLibrary(Transport { path, method, raw ->
            calls += "$method $path"
            if (method == "GET") Response(200, """{"tutorials":[
                {"flowId":"session-player","sourceKey":"source:7","device":"desktop","status":"completed","revision":38}
            ]}""") else {
                assertEquals(Json.parseToJsonElement("""{"flowId":"session-player","sourceKey":"source:7","device":"desktop"}"""),
                    Json.parseToJsonElement(requireNotNull(raw)))
                Response(204)
            }
        })
        val row = lib.tutorials().single()
        assertEquals("completed", row.status)
        assertEquals(1, calls.size)
        assertFailsWith<IllegalArgumentException> { lib.reset(row.copy(flowId = "character")) }
        lib.reset(row)
        assertEquals(listOf("GET /api/account/tutorials", "POST /api/account/tutorials/reset"), calls)
    }

    @Test fun acceptsNullCountsAndUnknownFileSizes() = runTest {
        val lib = AccountLibrary(Transport { _, _, _ ->
            Response(200, """{"usedBytes":4294967296,"fileCount":1,"unknownFileCount":1,"breakdown":null,
                "files":[{"id":42,"kind":"image","source":"storage","name":"Маяк"}]}""")
        })
        val usage = lib.storage()
        assertEquals(4294967296L, usage.usedBytes)
        assertNull(usage.files!!.single().fileSize)
    }
}
