package ru.dndshare.preview

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditionPickerTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun persistEachEditionWithoutRebuildingTheProfile(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="edition")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        val app=ui.activity.application as PreviewApplication
        val account=app.client.account
        fun open(matcher:SemanticsMatcher){
            val nodes=ui.onAllNodes(matcher and hasClickAction())
            ui.waitUntil(15000){ nodes.fetchSemanticsNodes().isNotEmpty() && nodes.onFirst().isDisplayed() }
            nodes.onFirst().performClick()
        }
        ui.waitUntil(20000){ !account.state.value.checking && account.state.value.user?.id==7L }
        AndroidStorage(app).use { storage ->
            fun saved()=Json.parseToJsonElement(requireNotNull(runBlocking { storage.read("profile") })).jsonObject
            val before=saved()
            val user=before.getValue("user").jsonObject
            val revision=account.state.value.revision
            for((version,id) in listOf("2024" to 2L,"RED" to 4L,"V20" to 3L,"2014" to 1L)){
                open(hasContentDescription("Открыть меню"))
                val active=requireNotNull(account.state.value.edition)
                val title=if(active.sourceName=="DND5e") "D&D 5e" else active.sourceName
                open(hasText(title+" · "+active.version))
                open(hasText(version))
                ui.waitUntil(10000){account.state.value.edition?.sourceVersionId==id}
                val row=saved()
                assertEquals(before["expires"],row["expires"])
                assertEquals(user-"gameContext",row.getValue("user").jsonObject-"gameContext")
                assertEquals(id,row.getValue("user").jsonObject.getValue("gameContext").jsonObject.getValue("sourceVersionId").jsonPrimitive.long)
                assertEquals(revision,account.state.value.revision)
                ui.waitUntil(10000){ ui.onAllNodesWithText("Игровая система").fetchSemanticsNodes().isEmpty() }
                ui.waitForIdle()
            }
            ui.activityRule.scenario.recreate()
            ui.waitUntil(15000){ui.onAllNodesWithText("Аделина").fetchSemanticsNodes().isNotEmpty()}
            assertEquals(1L,account.state.value.edition?.sourceVersionId)
        }
    }
}
