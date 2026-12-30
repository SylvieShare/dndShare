package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs against a synthetic account. Host verification is checked separately on a signed build. */
@RunWith(AndroidJUnit4::class)
class SheetLinksTest {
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

    @Test fun slowDirectLinkShowsNoUnverifiedGameControls() {
        org.junit.Assume.assumeTrue(androidx.test.platform.app.InstrumentationRegistry.getArguments()
            .getString("fixture")=="slow-sheet")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        waitFor("Аделина")
        // The implicit link case may already have cached runner in the same process.
        open("dndshare-preview://open/char/cold-runner?tab=cyberware")
        waitFor("Открываем лист")
        for (text in listOf("КД","Инициатива","Кубики","Статы","Магия")) {
            ui.onAllNodesWithText(text,useUnmergedTree=true).assertCountEquals(0)
        }
        waitFor("Установить имплант")
        ui.onAllNodesWithText("Открываем лист",substring=true,useUnmergedTree=true).assertCountEquals(0)
    }

    @Test fun implicitCustomLinkReachesTheAppWithoutAnExplicitComponent() {
        waitFor("Аделина")
        val link=Intent(Intent.ACTION_VIEW,Uri.parse("dndshare-preview://open/char/runner?tab=cyberware"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        assertNull(link.component)
        assertNull(link.getPackage())
        val info=ui.activity.packageManager.resolveActivity(link,android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        assertEquals(ui.activity.packageName,info?.activityInfo?.packageName)
        ui.runOnUiThread { ui.activity.startActivity(link) }
        waitFor("Установить имплант")
    }

    @Test fun webFiltersMatchBothSchemesButNeverApiOrLookalikePaths() {
        val activity=ui.activity
        val filter=activity.packageManager.getPackageInfo(activity.packageName,android.content.pm.PackageManager.GET_ACTIVITIES)
        assertTrue(filter.activities.orEmpty().any { it.name==MainActivity::class.java.name })
        for (scheme in listOf("http","https")) for (host in listOf("dndshare.ru","www.dndshare.ru","new.dndshare.ru")) {
            for (path in listOf("/char/hero","/sessions/table","/handbook","/join/demo","/maps/editor?id=m")) {
                val intent=Intent(Intent.ACTION_VIEW,Uri.parse("$scheme://$host$path")).addCategory(Intent.CATEGORY_BROWSABLE)
                    .setPackage(activity.packageName)
                assertEquals(MainActivity::class.java.name,intent.resolveActivity(activity.packageManager)?.className)
            }
        }
        for (path in listOf("/api/user/logout","/accounting","/chars/preview","/maps-other","/administer","/downloads/a.apk")) {
            val intent=Intent(Intent.ACTION_VIEW,Uri.parse("https://dndshare.ru$path")).setPackage(activity.packageName)
            assertNull(intent.resolveActivity(activity.packageManager))
        }
    }

    @Test fun missingSheetAndWarmSectionLinks() {
        waitFor("Аделина")
        open("https://new.dndshare.ru/handbook?type=6#/char/missing")
        waitFor("Персонаж не найден")
        ui.onNodeWithText("К персонажам").performClick()
        waitFor("Аделина")
        open("https://new.dndshare.ru/char/runner?tab=cyber%77are")
        waitFor("Установить имплант")
        ui.activityRule.scenario.recreate()
        waitFor("Установить имплант")
        open("dndshare-preview://open/index.html#/char/night?tab=advantages")
        waitFor("Дисциплины")
        open("https://dndshare.ru/char/hero?tab=spells")
        waitFor("Ячейки заклинаний")
        open("https://dndshare.ru/char/hero?tab=personality")
        waitFor("Происхождение")
    }
}
