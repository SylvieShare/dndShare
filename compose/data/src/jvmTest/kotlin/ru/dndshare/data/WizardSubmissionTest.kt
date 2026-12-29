package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.creation.CreationDraft
import ru.dndshare.client.red.RedDraft

class WizardSubmissionTest {
    private val db=Memory()
    private val sent=mutableListOf<Pair<String,String>>()
    private var response=Response(0)
    private val document=buildJsonObject { put("values",buildJsonObject { put("uid","original-item") }) }
    private val draft=CreationDraft(editionId=1,name="Фея")
    private suspend fun open()=login(Transport { path,method,raw ->
        if(path=="/api/user/checkAuth") alice else {
            assertEquals("PUT",method)
            assertTrue(path.startsWith("/api/chars/creation/"))
            sent+=path to requireNotNull(raw)
            response
        }
    },db).second.characters

    @Test fun retryAfterRestartPreservesTheExactDocumentAndAConcurrentEdit()=runTest {
        val repo=open()
        val editor=repo.openWizard(draft)
        editor.save(draft)
        val invite=Invitation("session","Группа")
        val second=repo.openWizard(draft)
        assertFailsWith<Problem>{ editor.create(repo,draft,1,1,document,42,invite) }
        assertEquals(409,assertFailsWith<Problem>{second.create(repo,draft,1,1,document)}.status)
        editor.save(draft.copy(name="Новая"))
        val next=open()
        val restored=next.openWizard(draft)
        val pending=assertNotNull(restored.pendingCreation.value)
        assertEquals(invite,pending.invitation)
        assertEquals(42L,pending.iconId)
        assertEquals(1,sent.size)
        response=Response(200,"""{"uuid":"created","charId":33}""")
        assertEquals("created",restored.retryCreation(next,pending).uuid)
        assertEquals(2,sent.size)
        assertEquals(sent[0],sent[1])
        assertEquals(document,Json.parseToJsonElement(sent[1].second).jsonObject["data"])
        assertEquals("Новая",next.draft(1)?.name)
        assertNull(next.openWizard(draft).pendingCreation.value)
        assertFailsWith<Problem>{editor.retryCreation(repo,assertNotNull(editor.pendingCreation.value))}
        assertEquals(2,sent.size)
    }

    @Test fun validatedFailureReleasesTheOperationButAmbiguousErrorsRequireConsent()=runTest {
        val repo=open()
        val red=RedDraft(name="Неон",step=6)
        val editor=repo.openRedWizard(4)
        editor.save(red)
        response=Response(400)
        assertFailsWith<Problem>{editor.create(repo,red,3,4,document)}
        assertNull(editor.pendingCreation.value)
        response=Response(503)
        assertFailsWith<Problem>{editor.create(repo,red,3,4,document)}
        val pending=assertNotNull(editor.pendingCreation.value)
        response=Response(409)
        assertFailsWith<Problem>{editor.retryCreation(repo,pending)}
        assertSame(pending,editor.pendingCreation.value)
        assertEquals(sent[1],sent[2])
        editor.forgetCreation(pending)
        assertEquals(red,repo.redDraft(4))
        response=Response(200,"""{"uuid":"after"}""")
        editor.create(repo,red,3,4,document)
        assertNotEquals(sent[2].first,sent[3].first)
        assertNull(repo.redDraft(4))
    }
}
