package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Explicit intents only. Does not rely on a domain association or real credentials. */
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

    @Test fun missingSheetAndWarmSectionLinks() {
        waitFor("Аделина")
        open("https://dndshare.ru/char/missing")
        waitFor("Персонаж не найден")
        ui.onNodeWithText("К персонажам").performClick()
        waitFor("Аделина")
        open("https://new.dndshare.ru/char/runner?tab=cyberware")
        waitFor("Установить имплант")
        ui.activityRule.scenario.recreate()
        waitFor("Установить имплант")
        open("dndshare-preview://open/char/night?tab=advantages")
        waitFor("Дисциплины")
        open("https://dndshare.ru/char/hero?tab=spells")
        waitFor("Ячейки заклинаний")
        open("https://dndshare.ru/char/hero?tab=personality")
        waitFor("Происхождение")
    }
}
