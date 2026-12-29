package ru.dndshare.preview

import android.os.Bundle
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Fresh instrumentation process per sample. Times start at Activity launch, after runner initialization. */
@RunWith(AndroidJUnit4::class)
class StartupTimingTest {
    @get:Rule val ui=createEmptyComposeRule()

    private fun displayed(text:String):SemanticsNodeInteraction {
        val node=ui.onAllNodesWithText(text,useUnmergedTree=true).onFirst()
        ui.waitUntil(30000) { node.isDisplayed() }
        return node
    }

    @Test fun listToUsableSave() {
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("measure")=="startup")
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        check(context.packageName=="ru.dndshare.preview.smoke")
        val phase=requireNotNull(args.getString("phase"))
        require(phase in setOf("empty","cached","offline"))
        val start=SystemClock.elapsedRealtime()
        ActivityScenario.launch(MainActivity::class.java).use {
            val hero=displayed("Аделина")
            val list=SystemClock.elapsedRealtime()
            hero.performTouchInput { click() }
            val save=displayed("СПАС")
            val sheet=SystemClock.elapsedRealtime()
            save.performTouchInput { click() }
            displayed("Бросить")
            ui.onNode(hasText("Бросить") and hasClickAction()).assertIsEnabled()
            val menu=SystemClock.elapsedRealtime()
            val account=(context.applicationContext as PreviewApplication).client.account.state.value
            assertEquals(7L,account.user?.id)
            assertEquals(phase=="offline",account.offline)
            // Exclude the storage probe and any unfinished dictionary download from UI timings.
            AndroidStorage(context).use { db ->
                fun read(key:String)=runBlocking { db.read("account:7:"+key) }
                ui.waitUntil(45000) { read("library:1")!=null && read("sheet:hero")!=null }
                val blocks=Json.parseToJsonElement(requireNotNull(read("library:1"))).jsonObject.getValue("blocks").jsonArray
                val count=blocks.sumOf { key ->
                    Json.parseToJsonElement(requireNotNull(read(key.jsonPrimitive.content))).jsonArray.size
                }
                assertEquals(args.getString("records")!!.toInt(),count)
                inst.sendStatus(2,Bundle().apply {
                    putString("startupMetrics",listOf(phase,list-start,sheet-list,menu-sheet,count).joinToString(","))
                })
            }
        }
    }
}
