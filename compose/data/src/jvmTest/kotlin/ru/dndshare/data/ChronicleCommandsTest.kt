package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class ChronicleCommandsTest {
    private val view=SessionView(Campaign("table","Порт","active"),"gm")
    private val event=Json.parseToJsonElement("""{"id":56,"sessionOwnerUserId":7,"data":{
        "savingThrow":{"ability":2,"dc":15,"results":[]},"attackRoll":true}}""").jsonObject
    private val target=Json.parseToJsonElement("""{"kind":"character","charUuid":"hero","name":"Лира",
        "snapshot":{"private":true},"hp":{"current":2}}""").jsonObject
    private val plan=PreparedD20Roll(SheetRollRequest("Спасбросок","saving_throw",2L),"advantage",3,emptyList(),0,emptyList())

    @Test fun impactChoicesUseCatalogueNamesAndKeepDistinctConditionsAndKeys() {
        val source=CatalogueItem(813,19,"Печать",data=Json.parseToJsonElement("""{"status_effects":[
            {"key":"light","effect":{"id":811},"apply_on":"cast"},
            {"key":"burn","effect":{"id":811,"name":"Старое"},"condition":" Огонь ","apply_on":"impact"},
            {"key":"brand","effect":{"id":812},"condition":"Огонь","apply_on":"any"},
            {"key":"other","effect":{"id":8130},"title":"Снимок"},
            {"key":"empty","effect":{"id":0}}]}""").jsonObject)
        val options=impactEffectChoices(source,mapOf(811L to CatalogueItem(811,15,"Ожог")))
        assertEquals(listOf(ImpactEffectChoice("burn","Ожог","Огонь"),
            ImpactEffectChoice("brand","Эффект №812","Огонь"),ImpactEffectChoice("other","Снимок","")),options)
    }

    @Test fun saveRetryKeepsServerD20AndNeverSendsSnapshot()=runTest {
        val db=Memory()
        val dice=mutableListOf<String>()
        val sent=mutableListOf<String>()
        val network=Transport { path,method,raw->
            when {
                path.endsWith("checkAuth")->alice
                path.endsWith("/d20")->{
                    assertEquals("POST",method)
                    dice+=requireNotNull(raw)
                    Response(200,"""{"rolls":[4,12],"karmic":true,"balanceBefore":1,"balanceAfter":0}""")
                }
                else->{
                    assertEquals("/api/sessions/table/events/56/saves",path)
                    sent+=requireNotNull(raw)
                    val value=Json.parseToJsonElement(raw).jsonObject["results"].arrayValue().single().jsonObject
                    assertEquals(15,value["result"].objectValue()["total"].number())
                    assertFalse("snapshot" in raw || "private" in raw || "hp" in raw)
                    if (sent.size==1) Response(0) else
                        Response(200,"""{"event":{"id":56,"data":{"savingThrow":{"results":[{"key":"char:hero"}]}}}}""")
                }
            }
        }
        val (client,workspace)=login(network,db)
        val repo=workspace.chronicle
        val plans=mapOf("char:hero" to plan)
        assertFailsWith<IllegalArgumentException>{repo.submit(view.copy(myRole="player"),event,ChronicleStep.Save,listOf(target),plans)}
        assertFailsWith<Problem>{repo.submit(view,event,ChronicleStep.Save,listOf(target),plans)}
        assertEquals(1,client.account.pendingTableCommands().size)
        val next=login(network,db).second.chronicle
        next.retry(view,assertNotNull(next.pending(view)))
        assertNull(next.pending(view))
        assertEquals(2,dice.size)
        assertEquals(dice.first(),dice.last())
        assertEquals(sent.first(),sent.last())
    }

    @Test fun chooseTargetsAndApplyOnce()=runTest {
        val db=Memory()
        val attempts=mutableListOf<String>()
        val network=Transport { path,method,raw->
            when {
                path.endsWith("checkAuth")->alice
                path.endsWith("attack-targets")->{
                    assertEquals("PUT",method)
                    assertFalse("snapshot" in requireNotNull(raw))
                    Response(200,"""{"event":{"id":56,"data":{"attackTargets":[{"kind":"character","charUuid":"hero"}]}}}""")
                }
                else->{
                    assertEquals("/api/sessions/table/impacts",path)
                    attempts+=requireNotNull(raw)
                    if (attempts.size==1) Response(503) else
                        Response(200,"""{"event":{"id":56,"data":{"impacts":[{"key":"char:hero"}]}}}""")
                }
            }
        }
        val repo=login(network,db).second.chronicle
        repo.submit(view,event,ChronicleStep.Targets,listOf(target))
        assertFailsWith<Problem>{ repo.submit(view,event,ChronicleStep.Impact,listOf(target)) }
        val pending=assertNotNull(repo.pending(view))
        repo.retry(view,pending)
        assertEquals(attempts.first(),attempts.last())
        assertNull(repo.pending(view))
        assertFailsWith<Problem>{repo.retry(view,pending)}
    }
}
