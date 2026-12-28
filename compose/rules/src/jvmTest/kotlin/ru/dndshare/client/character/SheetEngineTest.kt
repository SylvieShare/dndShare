package ru.dndshare.client.character

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class SheetEngineTest {
    private val request = buildJsonObject { put("version",SheetProtocol) }

    @Test fun onlyAcceptCompleteEnvelopesForTheRequestedSection() = runBlocking {
        for (section in listOf("metrics","advance","vampire","red")) {
            val value = buildJsonObject {
                put("version", SheetProtocol)
                put(section, buildJsonObject {})
            }
            assertEquals(value, SheetEngine { value.toString() }.result(request,section))
            for (bad in listOf("[]","{","{}", """{"version":1,"$section":false}""",
                """{"version":2,"$section":{}}""","""{"version":"1","$section":{}}""",
                """{"version":1,"$section":{},"error":"secret"}""")) {
                val failure = assertFailsWith<SheetCalculationFailure> { SheetEngine { bad }.result(request,section) }
                assertFalse(failure.message.orEmpty().contains("secret"))
            }
        }
    }

    @Test fun failureDoesNotPoisonRetryOrHideCancellation() = runBlocking {
        var attempts=0
        val engine=SheetEngine {
            if (++attempts==1) """{"error":"unavailable"}""" else """{"version":1,"metrics":{}}"""
        }
        val error=assertFailsWith<SheetCalculationFailure> { engine.result(request,"metrics") }
        assertTrue(error.message.orEmpty().contains("недоступен"))
        assertTrue("metrics" in engine.result(request,"metrics"))
        assertFailsWith<CancellationException> { SheetEngine { throw CancellationException() }.result(request,"metrics") }
        Unit
    }
}
