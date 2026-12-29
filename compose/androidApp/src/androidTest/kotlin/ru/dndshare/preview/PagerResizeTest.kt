package ru.dndshare.preview

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.sylvieshare.ui.*

@RunWith(AndroidJUnit4::class)
class PagerResizeTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun changingWidthDuringAnimationSettlesOnTheRequestedPageAndKeepsSwipes() {
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        val tabs=listOf("Первая","Вторая","Третья","Четвёртая")
        val motion=ShareTabMotion()
        var width by mutableStateOf(350.dp)
        var selected by mutableStateOf(tabs.first())
        ui.runOnUiThread {
            ui.activity.setContent {
                ShareTheme {
                    Box(Modifier.width(width).testTag("pages")) {
                        ShareTabPager(tabs,selected,{selected=it},tabMotion=motion) {
                            Text(it,Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        ui.onNodeWithText(tabs[0]).assertIsDisplayed()
        ui.mainClock.autoAdvance=false
        try {
            ui.runOnUiThread { selected=tabs[1] }
            ui.mainClock.advanceTimeUntil(2000) {
                val position=motion.position ?: return@advanceTimeUntil false
                position>0.02f && position<0.98f
            }
            ui.runOnUiThread { width=235.dp }
            ui.mainClock.advanceTimeBy(800)
        } finally { ui.mainClock.autoAdvance=true }
        ui.runOnIdle {
            assertEquals(tabs[1],selected)
            assertEquals(1f,requireNotNull(motion.position),0.001f)
        }
        ui.onNodeWithTag("pages").performTouchInput { swipeLeft() }
        ui.runOnIdle { assertEquals(tabs[2],selected) }
        ui.runOnUiThread { selected=tabs[0] }
        ui.runOnIdle { assertEquals(0f,requireNotNull(motion.position),0.001f) }
    }
}
