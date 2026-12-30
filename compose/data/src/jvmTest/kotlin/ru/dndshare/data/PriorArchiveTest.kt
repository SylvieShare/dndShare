package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PriorArchiveTest {
    private val draft = PriorRecord(PriorWizardKind.Red.storageKey,"secret draft","a".repeat(64))
    private val row = PriorRecord(priorPrefix+"character:7:hero:queue:a","private changes","b".repeat(64))
    private val bob = Response(200,"""{"auth":true,"user":{"id":9,"login":"bob"}}""")

    private inner class Vue : PriorMigrationSource {
        var entries = listOf(row,row.copy(key=row.key.replace("character:7","character-command:7")),
            row.copy(key=row.key.replace("character:7","character:72")))
        var wizard: PriorRecord? = draft
        var denied = false
        override suspend fun read(account: Long) = entries
        override suspend fun wizard(owner: Long?, kind: PriorWizardKind): PriorRecord? = null
        override suspend fun confirmedWizard(owner: Long, kind: PriorWizardKind): PriorRecord? {
            if (denied) throw Problem(413,"too large")
            return wizard?.takeIf { owner == 7L && it.key == kind.storageKey }
        }
    }

    @Test fun onlyConfirmedOwnerCanRecoverAfterVueClearsItsStores() = runTest {
        val db=Memory()
        val legacy=Vue()
        var identity=alice
        val client=Client(Transport { _,_,_ -> identity },db,prior=legacy)
        suspend fun open(): Workspace {
            client.account.restore()
            return client.workspace(client.account.state.value)
        }
        val initial=open()
        assertEquals(draft,initial.priorWizards.read(PriorWizardKind.Red))
        val sealed=db.rows.getValue("sealed-vue:v1:7")
        assertFalse(db.rows.values.any { it.contains("secret draft") || it.contains("private changes") })
        legacy.wizard=null
        legacy.entries=emptyList()
        identity=bob
        val stranger=open()
        assertNull(stranger.priorWizards.read(PriorWizardKind.Red))
        assertTrue(stranger.recovery.list().isEmpty())
        assertFailsWith<CancellationException> { initial.priorWizards.read(PriorWizardKind.Red) }
        identity=alice
        val returned=open()
        assertEquals(draft,returned.priorWizards.read(PriorWizardKind.Red))
        assertEquals(row.key,returned.recovery.list().single().key)
        assertEquals(sealed,db.rows["sealed-vue:v1:7"])
        identity=Response(0)
        val offline=open()
        assertTrue(client.account.state.value.offline)
        assertNull(offline.priorWizards.read(PriorWizardKind.Red))
        assertTrue(offline.recovery.list().isEmpty())
        assertFailsWith<CancellationException> { returned.priorWizards.read(PriorWizardKind.Red) }
    }

    @Test fun preferLiveRecordsAndDoNotMixJournalAndLocalFallback()=runTest {
        val db=Memory()
        val legacy=Vue()
        val archive=PriorArchive(legacy,db,db)
        db.rows["profile"]="alice"
        assertTrue(archive.capture(7,"alice"))
        val reader=archive.Reader(7) {}
        val newer=draft.copy(value="updated",fingerprint="c".repeat(64))
        legacy.wizard=newer
        assertEquals(newer,reader.wizard(7,PriorWizardKind.Red))
        val fallback=row.copy(key=row.key.replaceFirst("journal:","local:"))
        legacy.entries=listOf(fallback)
        assertNull(reader.selected(7,row.key))
        assertEquals(listOf(fallback),reader.read(7))
        assertTrue(archive.capture(7,"alice"))
        legacy.entries=emptyList()
        legacy.wizard=null
        assertTrue(reader.read(7).isEmpty())
        assertNull(reader.wizard(7,PriorWizardKind.Red))
        val returned=archive.Reader(7) {}
        assertEquals(listOf(fallback),returned.read(7))
        assertEquals(newer,returned.wizard(7,PriorWizardKind.Red))
    }

    @Test fun onlyPersonalReceiptAndCheckpointReturnAfterProfileSwitch()=runTest {
        val db=Memory()
        val legacy=Vue()
        val prefix="account:7:recovery:"
        val marker=prefix+"completed:"+row.key
        val attempt=prefix+"attempt:"+row.key.replaceFirst("journal:","local:")
        val gm=marker.replace("character:","character-command:")
        var identity=alice
        val client=Client(Transport { _,_,_ -> identity },db,prior=legacy)
        client.account.restore()
        db.rows[marker]="sha256:"+row.fingerprint
        db.rows[attempt]="original mutation"
        db.rows[gm]="not personal"
        identity=bob
        client.account.restore()
        assertTrue(db.rows.keys.none { it.startsWith(prefix) })
        identity=alice
        client.account.restore()
        assertEquals("sha256:"+row.fingerprint,db.rows[marker])
        assertEquals("original mutation",db.rows[attempt])
        assertNull(db.rows[gm])
    }

    @Test fun expiredIdentityDoesNotRevealDetailsBeforeClaimingTheseExactBytes()=runTest {
        val db=Memory()
        val legacy=Vue()
        val kind=PriorWizardKind.Red
        legacy.wizard=draft.copy(unclaimed=true)
        val client=Client(Transport { _,_,_ -> alice },db,prior=legacy)
        client.account.restore()
        val source=client.workspace(client.account.state.value).priorWizards
        val checkpoint=WizardCheckpoint(db,kotlinx.coroutines.sync.Mutex(),"red-wizard:4",null,"",null,{it},{it})
        var decoded=0
        suspend fun list()=checkpoint.offers(source,kind) { decoded++;it }
        val claim=list()
        assertTrue(claim.rows.isEmpty())
        assertEquals(0,decoded)
        source.confirmOrigin(kind,requireNotNull(claim.unclaimed))
        assertEquals(draft.value,list().rows.single().value)
        legacy.wizard=draft.copy(unclaimed=true,value="other",fingerprint="d".repeat(64))
        assertTrue(list().rows.isEmpty())
        assertEquals(1,decoded)
    }

    @Test fun logoutKeepsReceiptsButNotTheDisplacedWizard()=runTest {
        val db=Memory()
        val legacy=Vue()
        val client=Client(Transport { _,_,_ -> alice },db,prior=legacy)
        client.account.restore()
        val marker="account:7:recovery:completed:"+row.key
        val attempt="account:7:recovery:attempt:"+row.key.replaceFirst("journal:","local:")
        val shelf="account:7:wizard-alternate:"+draft.key+":red-wizard:4"
        db.rows[marker]="sha256:"+row.fingerprint
        db.rows[attempt]="waiting for receipt"
        db.rows[shelf]=kotlinx.serialization.json.Json.encodeToString(WizardShelf(draft.fingerprint,"private backup"))
        db.rows["account:7:red-wizard:4"]="personal data"
        client.account.logout()
        assertTrue(db.rows.keys.none { it.startsWith("account:7:") })
        client.account.authenticate("alice","demo",false)
        assertEquals("sha256:"+row.fingerprint,db.rows[marker])
        assertEquals("waiting for receipt",db.rows[attempt])
        assertEquals(WizardShelf(draft.fingerprint),db.record<WizardShelf>(shelf))
        assertNull(db.rows["account:7:red-wizard:4"])
        assertNull(db.rows["sealed-vue:v1:7"])
        legacy.wizard=draft.copy(value="changed",fingerprint="d".repeat(64))
        client.account.restore()
        assertNotNull(db.rows["sealed-vue:v1:7"])
    }

    @Test fun retryAfterLosingCrossTabWriteReadsTheNewSource()=runTest {
        val db=Memory()
        db.rows["profile"]="alice"
        val legacy=Vue()
        val next=draft.copy(value="changed",fingerprint="f".repeat(64))
        var attempts=0
        val store=object:LocalStore by db {
            override suspend fun replacePair(first:LocalChange,second:LocalChange,checks:Map<String,String?>):Boolean {
                if (++attempts==1) {
                    assertTrue(db.replacePair(first,second,checks))
                    legacy.wizard=next
                    return false
                }
                return db.replacePair(first,second,checks)
            }
        }
        val archive=PriorArchive(legacy,store,db)
        assertTrue(archive.capture(7,"alice"))
        assertEquals(2,attempts)
        legacy.wizard=null
        assertEquals(next,archive.Reader(7) {}.wizard(7,PriorWizardKind.Red))
    }

    @Test fun failureDoesNotBlockLoginOrOverwriteAnotherProfile()=runTest {
        val db=Memory()
        val legacy=Vue()
        val client=Client(Transport { _,_,_ -> alice },db,prior=legacy)
        legacy.denied=true
        client.account.restore()
        assertEquals(7L,client.account.state.value.user?.id)
        assertTrue(client.account.state.value.priorBackupFailed)
        legacy.denied=false
        assertFalse(PriorArchive(legacy,db,db).capture(7,"stale"))
        assertNull(db.rows["sealed-vue:v1:7"])
        client.account.restore()
        assertFalse(client.account.state.value.priorBackupFailed)
        assertNotNull(db.rows["sealed-vue:v1:7"])
    }
}
