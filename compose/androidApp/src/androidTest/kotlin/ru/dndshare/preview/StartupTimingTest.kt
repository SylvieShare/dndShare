package ru.dndshare.preview

import android.os.Build
import android.os.Bundle
import android.view.Choreographer
import android.view.inspector.WindowInspector
import androidx.annotation.RequiresApi
import java.util.concurrent.atomic.AtomicLong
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

/** Observe Android's separate focusable popup without waiting for Compose test idleness. */
@RequiresApi(29)
private class PopupProbe : Choreographer.FrameCallback {
    private val windows = WindowInspector.getGlobalWindowViews().toSet()
    private val frames = Choreographer.getInstance()
    private val ready = AtomicLong()
    val focusedAt get() = ready.get()

    fun start() = frames.postFrameCallback(this)
    fun stop() = frames.removeFrameCallback(this)
    override fun doFrame(frameTimeNanos: Long) {
        val popup = WindowInspector.getGlobalWindowViews().any {
            it !in windows && it.isShown && it.hasWindowFocus() && it.width > 0 && it.height > 0
        }
        if (popup) ready.set(SystemClock.elapsedRealtime()) else start()
    }
}

private class SwipeFrames : Choreographer.FrameCallback {
    private val frames=Choreographer.getInstance()
    private var last=0L
    var count=0
        private set
    var longest=0L
        private set
    fun start() { last=SystemClock.elapsedRealtime(); frames.postFrameCallback(this) }
    fun stop() = frames.removeFrameCallback(this)
    override fun doFrame(frameTimeNanos:Long) {
        val now=SystemClock.elapsedRealtime()
        longest=maxOf(longest,now-last)
        last=now
        count++
        frames.postFrameCallback(this)
    }
}

/** Fresh instrumentation process per sample. Times start at Activity launch, after runner initialization. */
@RunWith(AndroidJUnit4::class)
class StartupTimingTest {
    @get:Rule val ui=createEmptyComposeRule()

    private val strengthSave=hasContentDescription("Спасбросок · Сила", substring = true) and hasClickAction()
    private fun displayed(text:String) = displayed(hasText(text))

    private fun displayed(matcher:SemanticsMatcher):SemanticsNodeInteraction {
        val node=ui.onAllNodes(matcher,useUnmergedTree=true).onFirst()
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
            val cancelled="Преимущество и помеха взаимно отменяются"
            val longMenu=args.getString("longMenu")=="true"
            val saveMatcher=if (longMenu) {
                strengthSave and hasContentDescription(cancelled,substring = true,ignoreCase = true)
            } else strengthSave
            val save=displayed(saveMatcher)
            val sheet=SystemClock.elapsedRealtime()
            val probe=if (Build.VERSION.SDK_INT>=29) ui.runOnUiThread { PopupProbe().apply { start() } } else null
            var tap=0L
            val menu=try {
                save.performTouchInput {
                    click()
                    // Touch events are batched until the end of this block.
                    tap=SystemClock.elapsedRealtime()
                }
                displayed("Бросить")
                ui.onNode(hasText("Бросить") and hasClickAction()).assertIsEnabled()
                SystemClock.elapsedRealtime()
            } finally {
                if (Build.VERSION.SDK_INT>=29 && probe!=null) ui.runOnUiThread { probe.stop() }
            }
            if (Build.VERSION.SDK_INT>=29 && probe!=null) {
                val focus=probe.focusedAt
                inst.sendStatus(2,Bundle().apply {
                    putString("menuMetrics",listOf(tap-sheet,if (focus>=tap) focus-tap else -1,menu-tap).joinToString(","))
                })
            }
            if (longMenu) {
                val roll=ui.onNode(hasText("Бросить") and hasClickAction())
                val first=ui.onNodeWithText("Поправка 1",useUnmergedTree=true)
                val last=ui.onNodeWithText("Поправка 24",useUnmergedTree=true)
                first.assertIsDisplayed()
                last.assertIsNotDisplayed()
                val original=roll.assertIsDisplayed().fetchSemanticsNode().boundsInWindow
                last.performScrollTo().assertIsDisplayed()
                first.assertIsNotDisplayed()
                assertEquals(original,roll.assertIsDisplayed().assertIsEnabled().fetchSemanticsNode().boundsInWindow)
                assertTrue(last.fetchSemanticsNode().boundsInWindow.bottom<=original.top)
                ui.onNodeWithText(cancelled,useUnmergedTree=true).performScrollTo().assertIsDisplayed()
                ui.onNode(hasText("Преимущество",substring=true) and hasClickAction()).performScrollTo().performClick()
                ui.onNodeWithText(cancelled,useUnmergedTree=true).assertDoesNotExist()
                roll.assertIsDisplayed().assertIsEnabled()
            }
            if (args.getString("weapons")=="true") {
                androidx.test.espresso.Espresso.pressBack()
                ui.waitUntil(5000) { !ui.onAllNodesWithText("Бросить").onFirst().isDisplayed() }
                val stat=displayed(strengthSave)
                val distance=stat.fetchSemanticsNode().boundsInWindow.center.x*.8f
                val frames=ui.runOnUiThread { SwipeFrames().apply { start() } }
                val swipeStart=SystemClock.elapsedRealtime()
                val swipeEnd=try {
                    stat.performTouchInput {
                        swipe(center,center.copy(x=center.x-distance),durationMillis=220)
                    }
                    displayed("БАЗОВЫЕ АТАКИ")
                    ui.onAllNodes(strengthSave,useUnmergedTree=true).onFirst().assertIsNotDisplayed()
                    SystemClock.elapsedRealtime()
                } finally { ui.runOnUiThread { frames.stop() } }
                inst.sendStatus(2,Bundle().apply {
                    putString("weaponMetrics",listOf(swipeEnd-swipeStart,frames.longest,frames.count).joinToString(","))
                })
            }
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
