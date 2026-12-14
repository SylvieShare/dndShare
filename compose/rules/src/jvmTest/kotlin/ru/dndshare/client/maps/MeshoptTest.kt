package ru.dndshare.client.maps

import java.security.MessageDigest
import kotlin.io.encoding.Base64
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

class MeshoptTest {
    // Compressed streams and hashes were generated with the independent upstream meshoptimizer v1.0 C++ codec.
    @Test fun matchesReferenceStreams() {
        val cases = requireNotNull(javaClass.getResourceAsStream("/meshopt.json")).use {
            WireJson.parseToJsonElement(it.readBytes().decodeToString()).jsonArray
        }
        assertTrue(cases.size >= 8)
        for (case in cases) {
            val row = case.jsonObject
            val data = Base64.decode(row.text("data"))
            val embedded = ByteArray(9) + data + ByteArray(3)
            val name = row.text("name")
            val count = row.text("count").toInt()
            val stride = row.text("stride").toInt()
            val actual = Meshopt.decode(embedded,9,data.size,count,stride,row.text("mode"),"NONE")
            assertEquals(row.text("sha"),MessageDigest.getInstance("SHA-256").digest(actual).toHexString(),name)
            assertFails(name) { Meshopt.decode(embedded,9,data.size-1,count,stride,row.text("mode"),"NONE") }
        }
    }

    @Test fun invalidOffsetsAndOversizedBuffersAreRejected() {
        val bad = ByteArray(512)
        assertFails { Meshopt.decode(bad,0,512,100,12,"ATTRIBUTES","") }
        assertFails { Meshopt.decode(bad,Int.MAX_VALUE,512,100,12,"ATTRIBUTES","") }
        assertFails { Meshopt.decode(bad,0,512,Int.MAX_VALUE,256,"ATTRIBUTES","") }
        assertFails { Meshopt.decode(bad,0,512,1_000_000,256,"ATTRIBUTES","") }
    }
}
