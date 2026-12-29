package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlin.test.*
import ru.dndshare.client.model.*

class DraftRetentionTest {
    private val bob = WireJson.encodeToString(Profile(User(9,"bob"),Long.MAX_VALUE))
    private val owner = WireJson.encodeToString(Profile(User(7,"alice"),Long.MAX_VALUE))

    @Test fun expiredPersonalTextIsRestoredOnlyForItsOwner()=runTest {
        val db=Memory()
        val key="account:7:form:personal:hero:notes"
        db.rows[key]="unconfirmed text"
        db.expireAccount(7)
        assertNull(db.rows[key])
        assertFalse(db.rows.values.any { it.contains("unconfirmed text") })
        db.acceptProfile(9,null,bob)
        assertNull(db.rows[key])
        assertTrue(db.replace("profile",bob,null))
        db.acceptProfile(7,null,owner)
        assertEquals("unconfirmed text",db.rows[key])
    }

    @Test fun snapshotReceiptsReturnOnlyToTheirOwner()=runTest {
        val db=Memory()
        val key="account:7:snapshot-copy:hero:vue:original"
        db.rows[key]="sending:pending:9"
        db.rows[key+"-done"]="created:ready"
        db.expireAccount(7)
        assertNull(db.rows[key])
        db.acceptProfile(9,null,bob)
        assertNull(db.rows[key])
        assertTrue(db.replace("profile",bob,null))
        db.expireAccount(9)
        db.acceptProfile(7,null,owner)
        assertEquals("sending:pending:9",db.rows[key])
        assertNull(db.rows[key+"-done"])
    }

    @Test fun anInterruptedRestoreCanResumeButCannotOverwriteANewerDraft() = runTest {
        val db=Memory()
        db.rows["account:7:wizard:2"]="first"
        db.rows["account:7:red-wizard:4"]="second"
        db.expireAccount(7)
        val sealed=db.rows.getValue("sealed-work:v1:7")
        val interrupted=object:LocalStore by db {
            override suspend fun replacePair(first: LocalChange,second: LocalChange,checks: Map<String,String?>):Boolean {
                if (first.key=="account:7:red-wizard:4") return false
                return db.replacePair(first,second,checks)
            }
        }
        assertFailsWith<Problem>{interrupted.acceptProfile(7,null,owner)}
        assertNull(db.rows["profile"])
        assertEquals(sealed,db.rows["sealed-work:v1:7"])
        db.rows["account:7:red-wizard:4"]="newer"
        assertFailsWith<Problem>{db.acceptProfile(7,null,owner)}
        assertEquals("newer",db.rows.remove("account:7:red-wizard:4"))
        db.acceptProfile(7,null,owner)
        assertEquals("first",db.rows["account:7:wizard:2"])
        assertEquals("second",db.rows["account:7:red-wizard:4"])
        assertEquals(owner,db.rows["profile"])
        assertNull(db.rows["sealed-work:v1:7"])
    }

    @Test fun expirationCannotDeleteFreshLoginAndArchivesAreBoundToOneAccount() = runTest {
        val db=Memory()
        db.rows["account:7:wizard:2"]="draft"
        db.rows["profile"]=owner
        db.expireAccount(7)
        assertEquals("draft",db.rows["account:7:wizard:2"])
        db.rows.remove("profile")
        db.expireAccount(7)
        db.rows["sealed-work:v1:9"]=db.rows.getValue("sealed-work:v1:7")
        assertFailsWith<IllegalArgumentException>{db.acceptProfile(9,null,bob)}
        assertNull(db.rows["profile"])
        assertFalse(db.rows.containsKey("account:9:wizard:2"))
        db.rows["profile"]=bob
        assertFailsWith<Problem>{db.acceptProfile(7,null,owner)}
        assertEquals(bob,db.rows["profile"])
        assertNotNull(db.rows["sealed-work:v1:7"])
    }
}
