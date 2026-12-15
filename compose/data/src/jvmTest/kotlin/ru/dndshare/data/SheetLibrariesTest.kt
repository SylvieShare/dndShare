package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class SheetLibrariesTest {
    private val sheet=CharacterSheet("DND5",7,buildJsonObject {
        put("values",buildJsonObject { put("notes","DO_NOT_CACHE");put("spells",buildJsonArray {
            add(buildJsonObject { put("id",53) })
        }) })
    },3,sourceId=1,sourceVersionId=1)

    @Test fun reopenOfflineOnlyForSameOwnerEditionAndReferences()=runTest {
        val db=Memory()
        var status=200
        val network=Transport { path,_,_->
            when {
                path.endsWith("checkAuth")->alice
                status!=200 -> Response(status)
                path.contains("by-ids")->Response(200,"""{"items":[{"id":53,"typeId":5,"name":"Рука"}]}""")
                path.contains("suggest/batch")->Response(200,"""{"items":{"16":[{"id":4,"typeId":16,"value":"Интеллект"}]}}""")
                else->error(path)
            }
        }
        val first=login(network,db).second
        val value=first.sheetLibraries.load("hero",sheet)
        assertEquals("Рука",value.entries[53]?.name)
        val key="account:7:sheet-library:hero"
        assertFalse("DO_NOT_CACHE" in db.rows.getValue(key))
        first.sheetLibraries.load("guest",sheet.copy(userId=8))
        assertNull(db.rows["account:7:sheet-library:guest"])
        val second=login(network,db).second.sheetLibraries
        status=0
        assertEquals(value,second.load("hero",sheet))
        assertFailsWith<Problem>{second.load("hero",sheet.copy(sourceVersionId=2))}
        assertFailsWith<Problem>{second.load("hero",sheet,setOf(54L))}
        assertFailsWith<Problem>{second.load("hero",sheet.copy(userId=8))}
        status=403
        assertEquals(403,assertFailsWith<Problem>{second.load("hero",sheet)}.status)
        assertNull(db.rows[key])
        status=0
        assertFailsWith<Problem>{second.load("hero",sheet)}
    }
}
