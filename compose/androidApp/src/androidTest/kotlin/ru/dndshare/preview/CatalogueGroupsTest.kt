package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Use --handbook-groups on the local fixture. Grouping by CR is independent of filtering. */
@RunWith(AndroidJUnit4::class)
class CatalogueGroupsTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun waitFor(text:String) {
        ui.waitUntil(15000) { ui.onAllNodesWithText(text,substring=true,ignoreCase=true,useUnmergedTree=true)
            .fetchSemanticsNodes().isNotEmpty() }
    }

    private fun open(path:String) {
        ui.runOnUiThread {
            val current=ui.activity
            current.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(path),current,MainActivity::class.java))
        }
    }

    /** Two separate runner processes. Stop the loopback API between online and offline. */
    @Test fun handbookSurvivesOfflineRestart() {
        val args=androidx.test.platform.app.InstrumentationRegistry.getArguments()
        org.junit.Assume.assumeTrue(args.getString("fixture")=="offline-handbook")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        val phase=args.getString("phase")
        require(phase=="online" || phase=="offline")
        waitFor("Аделина")
        if (phase=="offline") waitFor("Нет связи с сервером")
        open("dndshare-preview://open/handbook/item/190?sourceVersionId=1")
        waitFor("Несколько экземпляров")
        waitFor("Защита действует до первой атаки")
        waitFor("2014")
        open("dndshare-preview://open/handbook/dictionary/1/24?sourceVersionId=1")
        waitFor("Общий")
        waitFor("Описание действия")
        open("dndshare-preview://open/handbook/objects/15?sourceVersionId=1")
        waitFor("Покров")
        waitFor("След")
        val filters=android.net.Uri.encode("""{"stacking":"multiple"}""")
        open("dndshare-preview://open/handbook/objects?type=15&sourceVersionId=1&filters=$filters")
        waitFor("Наложение")
        waitFor("Покров")
        ui.onNodeWithText("След").assertDoesNotExist()
        open("dndshare-preview://open/handbook")
        waitFor("Основные разделы")
        ui.onNodeWithContentDescription("Открыть меню").performClick()
        waitFor("Поиск по справочнику")
        ui.onNodeWithText("Поиск по справочнику").performClick()
        waitFor("От двух символов")
        val field=ui.onNode(hasSetTextAction())
        field.performTextReplacement("BARD")
        waitFor("Бард")
        field.performTextReplacement("COMMON")
        waitFor("Общий")
        ui.onNodeWithText("Общий").performClick()
        waitFor("Описание действия")
        println("Offline handbook $phase pid="+android.os.Process.myPid())
    }

    @Test fun directCollectionKeepsEditionBooksUntilExplicitReset() {
        val args=androidx.test.platform.app.InstrumentationRegistry.getArguments()
        org.junit.Assume.assumeTrue(args.getString("fixture")=="saved-books")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        val key="account:7:handbook:books:1"
        AndroidStorage(ui.activity.applicationContext).use { db ->
            fun saved()=kotlinx.coroutines.runBlocking { db.read(key) }
            check(kotlinx.coroutines.runBlocking { db.replace(key,null,"[1]") })
            val route="dndshare-preview://open/handbook/objects/8?sourceVersionId=1"
            open("$route&contentSourceIds=9")
            waitFor("Книга №9")
            check(saved()=="[1]")
            open(route)
            waitFor("PHB  ×")
            ui.onNodeWithText("PHB  ×").performClick()
            ui.waitUntil(10000) { saved()=="[]" }
            ui.activityRule.scenario.recreate()
            waitFor("Полуэльф")
            ui.onNodeWithText("PHB  ×").assertDoesNotExist()
            check(saved()=="[]")
        }
    }

    @Test fun groupedCollectionSurvivesRecreation() {
        waitFor("Аделина")
        open("dndshare-preview://open/handbook/objects/5?sourceVersionId=1&group=combat.cr")
        waitFor("1/8")
        ui.onNodeWithText("Сияние 3").assertDoesNotExist()
        ui.onNodeWithText("1/8").performClick()
        waitFor("Сияние 3")
        ui.onNodeWithText("1/4").performClick()
        waitFor("Сияние 4")
        waitFor("Сияние 5")
        ui.activityRule.scenario.recreate()
        waitFor("1/8")
        waitFor("Сияние 3")
        waitFor("Сияние 4")
        ui.onNodeWithText("1/8").performClick()
        ui.onNodeWithText("Сияние 3").assertDoesNotExist()
        ui.onNodeWithText("Сияние 4").assertIsDisplayed()
        ui.onNodeWithContentDescription("Фильтры и книги").performClick()
        waitFor("Группировать")
        waitFor("Опасность")
        ui.onNodeWithText("Опасность").assertIsDisplayed()
    }
}
