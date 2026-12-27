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

    @Test fun lastEditSurvivesNavigationAndCannotOverwriteAnotherWindow() = runTest {
        val db=Memory()
        val repo=login(Transport { _,_,_->alice },db).second.characters
        val first=repo.openWizard(guest)
        val second=repo.openWizard(guest)
        first.save(guest.copy(name="Новая"))
        assertEquals(409,assertFailsWith<Problem> { second.save(guest) }.status)
        val reopened=repo.openWizard(guest)
        assertEquals("Новая",reopened.initial.name)
        reopened.save(guest.copy(name="Ещё новее"))
        first.complete()
        first.save(guest)
        assertEquals("Ещё новее",repo.draft(2)?.name)
        reopened.complete()
        assertNull(repo.draft(2))
    }

    @Test fun redCheckpointsAreSeparatedByEditionAndSystem() = runTest {
        val db=Memory()
        val repo=login(Transport { _,_,_->alice },db).second.characters
        val red=repo.openRedWizard(2)
        red.save(RedDraft(name="Эхо",step=4))
        repo.openWizard(guest).save(guest)
        assertEquals(RedDraft(),repo.openRedWizard(3).initial)
        assertEquals("Эхо",repo.openRedWizard(2).initial.name)
        red.complete()
        assertNull(repo.redDraft(2))
        assertEquals(guest,repo.draft(2))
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
