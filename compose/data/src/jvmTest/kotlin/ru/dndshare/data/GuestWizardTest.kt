package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.RedDraft

class GuestWizardTest {
    private val guest = CreationDraft(editionId = 2, version = "2024", name = "Тала", step = 5,
        choices = mapOf("cantrips" to listOf("31")))
    private fun client(db: Memory) = Client(Transport { path, _, _ ->
        when (path) {
            "/api/user/checkAuth" -> Response(200, """{"auth":false}""")
            "/api/user/auth" -> alice
            else -> error(path)
        }
    }, db)

    @Test fun importedEditionDoesNotInviteTheOtherWizardBack() = runTest {
        val db=Memory()
        val repo=login(Transport { _,_,_->alice },db).second.characters
        val old=PriorWizardKind.ClassicDnd
        val source=PriorWizards(object:PriorWizardStorage {
            override suspend fun wizard(owner:Long?,kind:PriorWizardKind)=
                PriorRecord(old.storageKey,"""{"version":"2014"}""","a".repeat(64))
        },7)
        val editions=mapOf("2014" to 1L,"2024" to 2L)
        val first=repo.openWizard(CreationDraft(editionId=1))
        val row=first.offers(source,old,editions) { first.initial.copy(name="Ника") }.rows.single()
        first.accept(source,row,first.initial)
        val second=repo.openWizard(CreationDraft(editionId=2,version="2024"))
        val none=second.offers(source,old,editions) { error("The draft was already transferred") }
        assertFalse(none.sourceUnavailable)
        assertTrue(none.rows.isEmpty())
        assertNull(repo.draft(2))
    }

    @Test fun previousWizardSwitchPreservesBothSlotsAndRejectsLateChanges() = runTest {
        val db=Memory()
        val repo=login(Transport { _,_,_->alice },db).second.characters
        var row=PriorRecord(PriorWizardKind.Red.storageKey,"Феникс","a".repeat(64))
        val source=PriorWizards(object:PriorWizardStorage {
            override suspend fun wizard(owner:Long?,kind:PriorWizardKind):PriorRecord {
                assertEquals(7L,owner)
                assertEquals(PriorWizardKind.Red,kind)
                return row
            }
        },7)
        val current=RedDraft(name="Лиса",step=3)
        val wizard=repo.openRedWizard(4)
        wizard.save(current)
        suspend fun offer(target:WizardCheckpoint<RedDraft>)=assertNotNull(
            target.offers(source,PriorWizardKind.Red) { RedDraft(name=it,step=5) }.rows.single())
        val stale=offer(wizard)
        row=row.copy(value="Гром",fingerprint="b".repeat(64))
        assertEquals(409,assertFailsWith<Problem>{wizard.accept(source,stale,current)}.status)
        assertEquals(current,repo.redDraft(4))
        val incoming=wizard.accept(source,offer(wizard),current)
        assertEquals("Гром",incoming.name)
        assertEquals(incoming,repo.redDraft(4))
        val reopened=repo.openRedWizard(4)
        val other=offer(reopened)
        assertTrue(other.fromBackup)
        assertEquals(current,other.value)
        val updated=incoming.copy(name="Новый гром")
        reopened.save(updated)
        assertEquals(current,reopened.accept(source,other,updated))
        assertEquals(updated,offer(reopened).value)
        val late=offer(reopened)
        repo.openRedWizard(4).save(current.copy(name="В другом окне"))
        assertEquals(409,assertFailsWith<Problem>{reopened.accept(source,late,current)}.status)
        assertEquals("В другом окне",repo.redDraft(4)?.name)
        assertNull(repo.redDraft(3))
    }

    @Test fun changedVueDraftCoexistsWithOlderLocalVariantsAndAnUnavailableSource()=runTest {
        val db=Memory()
        val kind=PriorWizardKind.ClassicDnd
        val repo=login(Transport { _,_,_->alice },db).second.characters
        val empty=CreationDraft(editionId=2,version="2024")
        val local=empty.copy(name="Лиса")
        val previous=empty.copy(name="Искра")
        val latest=empty.copy(name="Маяк")
        val key="account:7:wizard-alternate:"+kind.storageKey+":wizard:2"
        val first=repo.openWizard(empty)
        first.save(local)
        // The released single-backup format has no older field.
        db.rows[key]=buildJsonObject {
            put("imported","a".repeat(64))
            put("previous",WireJson.encodeToString(previous))
        }.toString()
        var unavailable=false
        val source=PriorWizards(object:PriorWizardStorage {
            override suspend fun wizard(owner:Long?,kind:PriorWizardKind):PriorRecord {
                if (unavailable) throw Problem(0,"Нет доступа к прежнему хранилищу")
                return PriorRecord(kind.storageKey,latest.name,"b".repeat(64))
            }
        },7)
        suspend fun choices(checkpoint:WizardCheckpoint<CreationDraft>)=
            checkpoint.offers(source,kind) { empty.copy(name=it) }
        val both=choices(first).rows
        assertEquals(listOf(latest,previous),both.map { it.value })
        assertEquals(latest,first.accept(source,both.first(),local))
        val next=repo.openWizard(empty)
        unavailable=true
        val saved=choices(next)
        assertTrue(saved.sourceUnavailable)
        assertEquals(listOf(local,previous),saved.rows.map { it.value })
        assertEquals(previous,next.accept(source,saved.rows.last(),latest))
        assertEquals(409,assertFailsWith<Problem> { next.accept(source,saved.rows.first(),previous) }.status)
        unavailable=false
        val alternatives=choices(repo.openWizard(empty)).rows
        assertEquals(listOf(latest,local),alternatives.map { it.value })
        assertTrue(alternatives.all { it.fromBackup })
        assertEquals(previous,repo.draft(2))
    }

    @Test fun pendingCreationInAnotherWindowBlocksSwitchingTheDraft()=runTest {
        val db=Memory()
        val repo=login(Transport { path,_,_->if(path.endsWith("checkAuth"))alice else Response(0) },db).second.characters
        val kind=PriorWizardKind.CompactDnd
        val source=PriorWizards(object:PriorWizardStorage {
            override suspend fun wizard(owner:Long?,kind:PriorWizardKind)=PriorRecord(kind.storageKey,"Искра","b".repeat(64))
        },7)
        val active=repo.openWizard(guest)
        active.save(guest)
        val offer=active.offers(source,kind) { guest.copy(name=it) }.rows.single()
        val peer=repo.openWizard(guest)
        assertEquals(0,assertFailsWith<Problem> { peer.create(repo,guest,1,2,buildJsonObject {}) }.status)
        assertEquals(409,assertFailsWith<Problem> { active.accept(source,offer,guest) }.status)
        assertNotNull(repo.openWizard(guest).pendingCreation.value)
        assertEquals(guest,repo.draft(2))
    }

    private var beforeReply:suspend ()->Unit={}
    private suspend fun creating(db:Memory)=login(Transport { path,method,_ ->
        if (path.startsWith("/api/chars/creation/")) {
            assertEquals("PUT",method)
            beforeReply()
            Response(200,"""{"uuid":"created"}""")
        } else alice
    },db).second.characters

    @Test fun lastEditSurvivesNavigationAndCannotOverwriteAnotherWindow() = runTest {
        val db=Memory()
        val repo=creating(db)
        val first=repo.openWizard(guest)
        val second=repo.openWizard(guest)
        first.save(guest.copy(name="Новая"))
        assertEquals(409,assertFailsWith<Problem> { second.save(guest) }.status)
        assertTrue(second.changedElsewhere.value)
        val reopened=repo.openWizard(guest)
        assertFalse(reopened.changedElsewhere.value)
        assertEquals("Новая",reopened.initial.name)
        beforeReply={ reopened.save(guest.copy(name="Ещё новее")) }
        first.create(repo,guest.copy(name="Новая"),1,2,JsonObject(emptyMap()))
        beforeReply={}
        first.save(guest)
        assertEquals("Ещё новее",repo.draft(2)?.name)
        reopened.create(repo,guest.copy(name="Ещё новее"),1,2,JsonObject(emptyMap()))
        // The key is empty again, just as when the second editor first opened.
        assertEquals(409,assertFailsWith<Problem> { second.save(guest) }.status)
        assertNull(repo.draft(2))
        repo.openWizard(guest).save(guest)
        assertEquals(guest,repo.draft(2))
    }

    @Test fun finishingAnEarlierSubmissionPreservesNewerEditsInTheSameEditor() = runTest {
        val repo=creating(Memory())
        val editor=repo.openWizard(guest)
        val submitted=guest.copy(name="Отправлено",choices=mapOf("spells1" to listOf("1054")))
        editor.save(submitted)
        val refreshed=submitted.copy(choices=emptyMap())
        beforeReply={ editor.save(refreshed) }
        editor.create(repo,submitted,1,2,JsonObject(emptyMap()))
        assertEquals(refreshed,repo.openWizard(guest).initial)
        val red=repo.openRedWizard(4)
        val alias=RedDraft(name="Эхо",step=6)
        red.save(alias)
        val edited=alias.copy(name="Эхо Сити")
        beforeReply={ red.save(edited) }
        red.create(repo,alias,3,4,JsonObject(emptyMap()))
        assertEquals(edited,repo.openRedWizard(4).initial)
    }

    @Test fun redCheckpointsAreSeparatedByEditionAndSystem() = runTest {
        val db=Memory()
        val repo=creating(db)
        val red=repo.openRedWizard(2)
        red.save(RedDraft(name="Эхо",step=4))
        repo.openWizard(guest).save(guest)
        assertEquals(RedDraft(),repo.openRedWizard(3).initial)
        assertEquals("Эхо",repo.openRedWizard(2).initial.name)
        red.create(repo,RedDraft(name="Эхо",step=4),3,2,JsonObject(emptyMap()))
        assertNull(repo.redDraft(2))
        assertEquals(guest,repo.draft(2))
    }

    @Test fun onlyAnExplicitRejectionOfTheSubmittedIconOffersRemoval() = runTest {
        val missing="""{"type":"BadRequestException","desc":"Неизвестная иконка персонажа"}"""
        var reply=Response(400,missing)
        var calls=0
        val characters=login(Transport { path,_,_ ->
            if (path.startsWith("/api/chars/creation/")) { calls++;reply } else alice
        },Memory()).second.characters
        suspend fun submit(icon:Long?)=characters.sendCreation(CreationAttempt("operation","",buildJsonObject {
            if(icon!=null)put("iconImageUploadId",icon)
        },null))
        assertFailsWith<UnavailableCharacterIcon> { submit(42) }
        assertFalse(assertFailsWith<Problem> { submit(null) } is UnavailableCharacterIcon)
        for (error in listOf(Response(403,missing),Response(400,"not-json"),Response(400,"[]"),
            Response(400,missing.replace("иконка","версия")),Response(400,missing.replace("BadRequestException","Other")))) {
            reply=error
            val problem=assertFailsWith<Problem> { submit(42) }
            assertEquals(error.status,problem.status)
            assertFalse(problem is UnavailableCharacterIcon)
        }
        assertEquals(7,calls)
    }

    @Test fun loginCannotReplaceAConcurrentGuestEdit() = runTest {
        val db=Memory()
        val client=client(db)
        client.account.restore()
        val repo=client.workspace(client.account.state.value).characters
        val changed=guest.copy(name="Новая версия")
        repo.openWizard(guest).save(changed)
        assertEquals(409,assertFailsWith<Problem> { repo.prepareLogin(guest) }.status)
        assertEquals(changed,repo.draft(2))
    }

    @Test fun onlyExplicitEditionMovesToTheSignedInAccount() = runTest {
        val db = Memory()
        val client = client(db)
        client.account.restore()
        val characters = client.workspace(client.account.state.value).characters
        val ticket = characters.prepareLogin(guest)
        db.rows["guest:wizard:1"] = "untouched"
        db.rows["account:9:wizard:2"] = "another"
        client.account.authenticate("demo","demo",false)
        assertFailsWith<Problem> { client.account.receiveWizard(ticket,9) }
        assertNull(client.account.receiveWizard(ticket,7))
        assertEquals(guest,client.workspace(client.account.state.value).characters.draft(2))
        assertNull(db.rows["guest:wizard:2"])
        assertEquals("untouched",db.rows["guest:wizard:1"])
        assertEquals("another",db.rows["account:9:wizard:2"])
        assertNull(client.account.receiveWizard(ticket,7))
    }

    @Test fun conflictRequiresExplicitChoiceAndRejectsConcurrentChanges() = runTest {
        val db = Memory()
        val client = client(db)
        client.account.restore()
        val ticket = client.workspace(client.account.state.value).characters.prepareLogin(guest)
        client.account.authenticate("demo","demo",false)
        val chars = client.workspace(client.account.state.value).characters
        chars.saveDraft(guest.copy(name="Первый"))
        val conflict = assertNotNull(client.account.receiveWizard(ticket,7))
        assertEquals("Первый",conflict.name)
        assertEquals("Первый",chars.draft(2)?.name)
        chars.saveDraft(guest.copy(name="Второй"))
        assertFailsWith<Problem> { client.account.receiveWizard(ticket,7,conflict) }
        assertEquals("Второй",chars.draft(2)?.name)
        assertNotNull(db.rows["guest:wizard:2"])
        val latest = assertNotNull(client.account.receiveWizard(ticket,7))
        assertNull(client.account.receiveWizard(ticket,7,latest))
        assertEquals(guest,chars.draft(2))
    }

    @Test fun redDraftIsIndependentAndCannotConsumeAnEditedGuestRecord() = runTest {
        val db = Memory()
        val client = client(db)
        client.account.restore()
        val draft = RedDraft(role="tech",name="Тех",step=6)
        val ticket = client.workspace(client.account.state.value).characters.prepareLogin(4, draft)
        client.account.authenticate("demo","demo",false)
        val original = db.rows.getValue("guest:red-wizard:4")
        db.rows["guest:red-wizard:4"] = "modified"
        assertFailsWith<Problem> { client.account.receiveWizard(ticket,7) }
        assertNull(db.rows["account:7:red-wizard:4"])
        db.rows["guest:red-wizard:4"] = original
        assertNull(client.account.receiveWizard(ticket,7))
        assertEquals(draft,client.workspace(client.account.state.value).characters.redDraft(4))
        assertNull(db.rows["guest:red-wizard:4"])
    }

    @Test fun referencedPersonalCatalogueTypesLoadOnceAndRespectFilters() = runTest {
        val requests = mutableListOf<String>()
        val catalogue = Catalogue(Transport { path,_,_ ->
            requests += path
            Response(200, when {
                path.startsWith("/api/item-types?") -> """{"types":[]}"""
                path.startsWith("/api/content-sources?") -> """{"sources":[]}"""
                path.startsWith("/api/suggest/types?") -> """{"items":[]}"""
                path.startsWith("/api/items?typeId=8&") -> """{"items":[{"id":10,"typeId":8,"name":"Свой вид","userId":7}]}"""
                path.startsWith("/api/items?typeId=3&") -> """{"items":[{"id":11,"typeId":3,"name":"Спутник","userId":7,
                    "data":{"race_ids":[10],"choices":[{"key":"companion","source":"item","from_item_type_id":201},
                    {"key":"second","source":"item","from_item_type_id":201}]}}]}"""
                path.startsWith("/api/items?typeId=201&") -> """{"items":[
                    {"id":22,"typeId":201,"name":"Личный","userId":7,"contentSources":[{"id":99,"name":"Вне выбора"}]},
                    {"id":23,"typeId":201,"name":"Скрытый","hidden":true},
                    {"id":24,"typeId":201,"name":"Другая книга","contentSources":[{"id":99,"name":"Вне выбора"}]}]}"""
                else -> """{"items":[]}"""
            })
        }, Memory())
        val lib = catalogue.creationLibrary(GameContext(1,"DND5e",1,"2014"))
        assertEquals(1, requests.count { it.startsWith("/api/items?typeId=201&") })
        val draft = CreationDraft(selected = mapOf("race" to 10L), choices = mapOf(
            "11|companion" to listOf("22"), "11|second" to listOf("22")),
            contentSources = WireJson.parseToJsonElement("""{"mode":"selected","ids":[1]}""").jsonObject)
        val ctx = CreationContext(draft,lib.entries.values.toList(),lib.metadata,JsonObject(emptyMap()))
        assertEquals(2, creationChoices(ctx,1).size)
        for (choice in creationChoices(ctx,1)) assertEquals(listOf("22" to "Личный"),choice.options)
        val saved = creationEvaluation(ctx).values.getValue("abilities_race").jsonArray.single().jsonObject
        assertEquals(JsonPrimitive(22),saved.getValue("choices").jsonObject.getValue("companion").jsonArray.single())
    }
}
