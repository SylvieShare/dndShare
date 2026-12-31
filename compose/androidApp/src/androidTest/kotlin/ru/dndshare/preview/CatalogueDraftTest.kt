package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CatalogueDraftTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun recoverAndDiscardUnsubmittedItem() {
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("fixture")=="catalogue-draft")
        val phase=args.getString("phase")
        require(phase in listOf("write","restore","empty"))
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        ui.waitUntil(20000) { ui.onAllNodesWithText("Аделина").onFirst().isDisplayed() }
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("dndshare-preview://open/handbook/objects/8?sourceVersionId=1"),current,MainActivity::class.java))
        }
        val add=ui.onNodeWithContentDescription("Добавить запись")
        ui.waitUntil(15000) { add.isDisplayed() }
        add.performClick()
        ui.waitUntil(15000) { ui.onNodeWithText("Новая запись").isDisplayed() }
        val field=ui.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()),useUnmergedTree=true).onFirst()
        val title="Плащ последнего рассвета"
        AndroidStorage(ui.activity.applicationContext).use { store ->
            fun saved()=runBlocking { store.read("account:7:form:item:1:8:new") }
            when(phase){
                "write" -> {
                    check(saved()==null)
                    field.performTextReplacement(title)
                    ui.waitUntil(10000) { saved()?.contains(title)==true }
                }
                "restore" -> {
                    field.assertTextContains(title)
                    ui.onNodeWithText("Восстановлен черновик с устройства.").assertIsDisplayed()
                    ui.onNodeWithText("Отмена").performClick()
                    ui.onNodeWithText("Подтвердить").performClick()
                    ui.waitUntil(10000) { saved()==null && add.isDisplayed() }
                }
                "empty" -> {
                    check(saved()==null)
                    ui.onNodeWithText("Восстановлен черновик с устройства.").assertDoesNotExist()
                    ui.onNodeWithText("Сохранить").assertIsNotEnabled()
                }
            }
        }
        println("Catalogue draft $phase pid="+android.os.Process.myPid())
    }
}
