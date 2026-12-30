package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class WizardImeTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    // Read the existing tree at the frame, without waiting for Compose idle.
    private fun SemanticsNode.inPreview():Boolean =
        config.getOrNull(SemanticsProperties.PaneTitle)=="Предпросмотр персонажа" || children.any { it.inPreview() }

    private fun SemanticsNode.onSheet(red:Boolean):Boolean {
        val matched=if(red) config.getOrNull(SemanticsProperties.Text)?.any { it.text=="К созданию" }
            else config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("Хиты ") }
        return matched==true || children.any { it.onSheet(red) }
    }

    @Test fun systemBackDuringImeMotion(){
        val inst=InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="wizard-ime")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke" && Build.VERSION.SDK_INT>=30)
        val app=ui.activity.application as PreviewApplication
        val edition=requireNotNull(InstrumentationRegistry.getArguments().getString("edition")).toLong()
        require(edition in listOf(1L,2L,4L))
        ui.waitUntil(20000){
            val account=app.client.account.state.value
            !account.checking && account.user?.id==7L && account.edition?.sourceVersionId==edition
        }
        val key=if(edition==4L)"account:7:red-wizard:4" else "account:7:wizard:$edition"
        AndroidStorage(app).use { storage ->
            val seed=if(edition==4L)
                """{"step":6,"name":"Мира","role":"rockerboy","method":"streetrat","rolls":[4]}"""
            else """{"editionId":$edition,"version":"${if(edition==1L)"2014" else "2024"}","name":"Мира","step":5,
                "backgroundAsi":{"STR":2,"DEX":1},
                "selected":{"race":50,"charClass":51,"background":52},
                "assignments":{"STR":0,"DEX":1,"CON":2,"INT":3,"WIS":4,"CHA":5},
                "buyEquipment":true,"wealth":{"classKey":"bard","gold":125,"multiplier":10,"rolls":[]},
                "cart":[{"item_id":9805,"count":1,"params":{}}]}"""
            fun saved()=runBlocking { storage.read(key) }?.let { Json.parseToJsonElement(it).jsonObject }
            assertTrue(runBlocking { storage.replace(key,null,seed) })
            ui.runOnUiThread {
                val activity=ui.activity
                activity.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("dndshare-preview://open/chars/new"),
                    activity,MainActivity::class.java))
            }
            val root=ui.activity.findViewById<View>(android.R.id.content)
            val ime=WindowInsets.Type.ime()
            fun visible()=ui.runOnUiThread { root.rootWindowInsets.isVisible(ime) }
            // isVisible changes at animation start, even while the old IME
            // still owns the input connection. Observe a stable state before a new action.
            fun settled(expected:Boolean) {
                var since=SystemClock.uptimeMillis()
                ui.waitUntil(8000){
                    val now=SystemClock.uptimeMillis()
                    if(visible()!=expected) since=now
                    now-since>=850L
                }
            }
            fun field(value:String)=ui.onNode(hasSetTextAction() and hasText(value))
            fun wizard(value:String){
                ui.waitUntil(15000){ field(value).isDisplayed() && ui.onNodeWithText("Создать").isDisplayed() }
                assertEquals(JsonPrimitive(value),saved()?.get("name"))
                assertNull(runBlocking { storage.read(key+":creation") })
            }
            val automation=inst.uiAutomation
            fun during(label:String, action:()->Unit){
                val owner=checkNotNull(ui.onRoot(useUnmergedTree=true).fetchSemanticsNode().root).semanticsOwner
                val moving=CountDownLatch(1)
                val sent=CountDownLatch(1)
                val end=CountDownLatch(1)
                var accepted=false
                var progress=0f
                var injected=0L
                var ended=0L
                val callback=object:WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE){
                    override fun onProgress(insets:WindowInsets, running:MutableList<WindowInsetsAnimation>):WindowInsets {
                        val frame=running.firstOrNull { it.typeMask and ime!=0 }
                        if(frame!=null && moving.count>0 && frame.fraction>0f && frame.fraction<1f){
                            if(label=="preview" && !owner.unmergedRootSemanticsNode.inPreview())return insets
                            progress=frame.fraction
                            moving.countDown()
                        }
                        return insets
                    }
                    override fun onEnd(animation:WindowInsetsAnimation){
                        if(animation.typeMask and ime!=0 && moving.count==0L && end.count>0){
                            ended=SystemClock.uptimeMillis()
                            end.countDown()
                        }
                    }
                }
                ui.runOnUiThread { root.setWindowInsetsAnimationCallback(callback) }
                val worker=Thread {
                    try {
                        if(moving.await(6,TimeUnit.SECONDS)){
                            injected=SystemClock.uptimeMillis()
                            fun send(type:Int)=automation.injectInputEvent(
                                KeyEvent(injected,SystemClock.uptimeMillis(),type,KeyEvent.KEYCODE_BACK,0),false)
                            accepted=send(KeyEvent.ACTION_DOWN) && send(KeyEvent.ACTION_UP)
                        }
                    } finally { sent.countDown() }
                }
                worker.start()
                try {
                    action()
                    // Let the Compose test clock render asynchronous route changes.
                    ui.waitUntil(9000){ sent.count==0L }
                    if(!accepted) Log.e("WizardIme","$label: IME visible="+visible()+
                        ", preview="+ui.onAllNodesWithContentDescription("Хиты 10 из 10",useUnmergedTree=true).fetchSemanticsNodes().size+
                        ", wizard="+ui.onAllNodesWithText("Предпросмотр").fetchSemanticsNodes().size)
                    assertTrue("No $label IME frame",accepted)
                    assertTrue("No end for $label",end.await(5,TimeUnit.SECONDS))
                    assertTrue("Late Back for $label",injected<ended)
                    Log.i("WizardIme","$edition $label Back at $progress, ${ended-injected}ms before end")
                } finally {
                    worker.interrupt()
                    worker.join()
                    ui.runOnUiThread { root.setWindowInsetsAnimationCallback(null) }
                }
            }

            wizard("Мира")
            // Confirm the same sheet independently, including a normal system Back.
            val owner=checkNotNull(ui.onRoot(useUnmergedTree=true).fetchSemanticsNode().root).semanticsOwner
            ui.waitUntil(15000){ ui.onAllNodes(hasText("Предпросмотр") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Предпросмотр").assertIsEnabled().performTouchInput { click() }
            ui.waitUntil(15000){ ui.runOnUiThread {
                val tree=owner.unmergedRootSemanticsNode
                tree.inPreview() && tree.onSheet(edition==4L)
            } }
            ui.waitForIdle()
            androidx.test.espresso.Espresso.pressBack()
            wizard("Мира")
            during("opening"){field("Мира").performTouchInput { click() }}
            settled(false)
            wizard("Мира")
            field("Мира").performTouchInput { click() }
            settled(true)
            field("Мира").performTextReplacement("Рун")
            ui.waitUntil(5000){ saved()?.get("name")==JsonPrimitive("Рун") }
            val snapshot=JsonObject(requireNotNull(saved())+("name" to JsonPrimitive("Руна")))
            field("Рун").performTextReplacement("Руна")
            during("preview"){ui.onNodeWithText("Предпросмотр").assertIsDisplayed().performTouchInput { click() }}
            settled(false)
            wizard("Руна")
            assertEquals(snapshot,saved())
            ui.activityRule.scenario.recreate()
            wizard("Руна")
            assertEquals(snapshot,saved())
        }
    }
}
