package ru.dndshare.preview

import java.io.File
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*

class RedRoleNamesTest {
    @Test fun everyBundledRoleUsesTheSameTitleBeforeAndAfterReadingRules() {
        val core=RedCore(Json.parseToJsonElement(File("content/rules/red.json").readText()).jsonObject)
        val roles=core.roles.associate { it.text("key") to it.text("name") }
        assertEquals(roles,redRoleNames)
        for ((key,name) in roles) {
            val values=buildJsonObject { put("roles",buildJsonArray {
                add(buildJsonObject { put("key",key);put("rank",4) })
            }) }
            assertEquals("$name · 4",redRoleSummary(values,redRoleNames))
        }
    }
}
