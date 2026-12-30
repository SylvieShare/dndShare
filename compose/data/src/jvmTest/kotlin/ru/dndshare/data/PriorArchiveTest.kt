package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*

class PriorArchiveTest {
    private val draft = PriorRecord(PriorWizardKind.Red.storageKey,"secret draft","a".repeat(64))
    private val row = PriorRecord(priorPrefix+"character:7:hero:queue:a","private changes","b".repeat(64))
    private val bob = Response(200,"""{"auth":true,"user":{"id":9,"login":"bob"}}""")

    private inner class Vue : PriorMigrationSource {
        var entries = listOf(row,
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
        assertEquals(draft.copy(archived=true),returned.priorWizards.read(PriorWizardKind.Red))
        val recovered=returned.recovery.list().single()
        assertEquals(row.key,recovered.key)
        assertTrue(recovered.archived)
        assertEquals("Копия журнала",recovered.sourceLabel)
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
        assertEquals(listOf(fallback.copy(archived=true)),returned.read(7))
        assertEquals(newer.copy(archived=true),returned.wizard(7,PriorWizardKind.Red))
    }

    @Test fun preserveMapAndBattleQueuesForTheirExactOwner()=runTest {
        val db=Memory()
        val legacy=Vue()
        legacy.wizard=null
        val journal=row.copy(key=priorPrefix+"7:map:room:queue:a")
        val backup=journal.copy(key=journal.key.replace("journal:","local:").replace("room","other"))
        val master=listOf("7:session-map:s:room","7:global-map:s:room","encounter:7:s",
            "character-command:7:hero").map { row.copy(key=priorPrefix+it) }
        legacy.entries=listOf(journal,backup)+master+listOf("72:map:room","7:map:room:bad").map { row.copy(key=priorPrefix+it) }
        val archive=PriorArchive(legacy,db,db)
        db.rows["profile"]="alice"
        assertTrue(archive.capture(7,"alice"))
        legacy.entries=emptyList()
        assertTrue(archive.Reader(9) {}.read(9).isEmpty())
        assertEquals((listOf(journal,backup)+master).map { it.copy(archived=true) },archive.Reader(7) {}.read(7))
        db.rows["account:7:recovery:completed:"+journal.key]="sha256:"+journal.fingerprint
        assertTrue(archive.capture(7,"alice"))
        assertEquals((listOf(backup)+master).map { it.copy(archived=true) },archive.Reader(7) {}.read(7))
    }

    @Test fun mapRequiresLiveOwnershipAndResumesWithoutRepeatingALostWrite()=runTest {
        val db=Memory()
        val legacy=Vue()
        legacy.wizard=null
        val scene=newMapDocument(12,9)
        val base=buildJsonObject { put("name","Дом"); put("document",scene) }
        val edit=SheetPatch(path=sheetPath("name"),value=JsonPrimitive("Башня"))
        val queue=PriorQueue(base,1,listOf(PriorGroup(listOf(edit))))
        val entry=row.copy(key=priorPrefix+"7:map:room",value=WireJson.encodeToString(queue))
        legacy.entries=listOf(entry)
        var owned=false
        var published=false
        var writes=0
        var identity=alice
        fun remote()=buildJsonObject {
            put("id","room");put("owned",owned);put("revision",1+writes)
            put("name",if(writes==0) "Дом" else "Башня");put("document",scene)
            if (published) put("publishedAt","2026-12-01")
        }
        val client=Client(Transport { path,method,_ ->
            if (path!="/api/maps/room") identity
            else if (method=="GET") Response(200,remote().toString())
            else {
                assertEquals("PATCH",method)
                writes++
                Response(0)
            }
        },db,prior=legacy)
        suspend fun open(): Recovery {
            client.account.restore()
            return client.workspace(client.account.state.value).recovery
        }
        open()
        legacy.entries=emptyList()
        val service=open()
        val item=service.list().single()
        assertTrue(item.available)
        assertFailsWith<Problem> { service.synchronize(item) }
        owned=true
        published=true
        assertFailsWith<Problem> { service.synchronize(item) }
        published=false
        db.rows["account:7:map:room"]=WireJson.encodeToString(SavedMap(MapDraft(remote()),"Башня в работе"))
        assertFailsWith<Problem> { service.synchronize(item) }
        db.rows.remove("account:7:map:room")
        assertEquals(0,writes)
        assertFailsWith<Problem> { service.synchronize(item) }
        assertEquals(1,writes)
        identity=bob
        assertTrue(open().list().isEmpty())
        identity=alice
        val returned=open()
        returned.synchronize(returned.list().single())
        assertTrue(returned.list().single().synchronized)
        assertTrue(open().list().isEmpty())
        assertEquals(1,writes)
    }

    @Test fun unrecognizedRoleReceiptDoesNotReturnAfterProfileSwitch()=runTest {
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
        val mapAttempt=attempt.replace("character:7:hero","7:map:room")
        db.rows[mapAttempt]="map packet"
        identity=bob
        client.account.restore()
        assertTrue(db.rows.keys.none { it.startsWith(prefix) })
        identity=alice
        client.account.restore()
        assertEquals("sha256:"+row.fingerprint,db.rows[marker])
        assertEquals("original mutation",db.rows[attempt])
        assertNull(db.rows[gm])
        assertEquals("map packet",db.rows[mapAttempt])
    }

    @Test fun identicalLiveWizardReappearingRequiresNewConfirmation()=runTest {
        val db=Memory()
        val legacy=Vue()
        val client=Client(Transport { _,_,_ -> alice },db,prior=legacy)
        client.account.restore()
        legacy.wizard=null
        val source=client.workspace(client.account.state.value).priorWizards
        val checkpoint=WizardCheckpoint(db,kotlinx.coroutines.sync.Mutex(),"red-wizard:4",null,"",null,{it},{it})
        suspend fun offer()=checkpoint.offers(source,PriorWizardKind.Red) { it }.rows.single()
        assertFalse(checkpoint.hasSavedDraft)
        val saved=offer()
        assertTrue(saved.fromArchive)
        assertFalse(saved.fromBackup)
        legacy.wizard=draft
        assertEquals(409,assertFailsWith<Problem> { checkpoint.accept(source,saved,"") }.status)
        assertNull(db.rows["red-wizard:4"])
        val live=offer()
        assertFalse(live.fromArchive)
        assertEquals(draft.value,checkpoint.accept(source,live,""))
        assertTrue(checkpoint.hasSavedDraft)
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
        assertEquals(next.copy(archived=true),archive.Reader(7) {}.wizard(7,PriorWizardKind.Red))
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
