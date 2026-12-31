package ru.dndshare.preview

import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import java.util.concurrent.atomic.AtomicIntegerArray
import ru.sylvieshare.ui.LocalSharePageVisible
import ru.sylvieshare.ui.ShareTabMotion
import ru.sylvieshare.ui.ShareTabPager
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.sylvieshare.ui.LocalShareTabProgress
import ru.sylvieshare.ui.ShareIconTabs
import ru.sylvieshare.ui.ShareTheme

@RunWith(AndroidJUnit4::class)
class TabProgressTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun preparedNeighbourDoesNotAnimateUntilItEntersTheViewport() {
        val pages = AtomicIntegerArray(3) // 0 absent, 1 mounted but hidden, 2 visible
        val selected = mutableIntStateOf(0)
        ui.runOnUiThread {
            ui.activity.setContent {
                ShareTheme {
                    ShareTabPager(listOf(0,1,2), selected.intValue, { selected.intValue = it },
                        modifier = Modifier.testTag("pager"), warmFirstNeighbor = true,
                        tabMotion = remember { ShareTabMotion() }) { page ->
                        val visible = LocalSharePageVisible.current
                        DisposableEffect(page, visible) {
                            pages.set(page, if (visible) 2 else 1)
                            onDispose { pages.set(page, 0) }
                        }
                        Box(Modifier.fillMaxSize()) { Text("Page $page") }
                    }
                }
            }
        }
        ui.waitUntil(10000) { pages.get(0)==2 && pages.get(1)==1 }
        val pager = ui.onNodeWithTag("pager")
        pager.performTouchInput {
            down(center)
            moveBy(center.copy(x = -width*.22f, y = 0f), delayMillis = 80)
            moveBy(center.copy(x = -width*.12f, y = 0f), delayMillis = 80)
        }
        ui.waitUntil(5000) { pages.get(0)==2 && pages.get(1)==2 }
        assertEquals(0, selected.intValue)
        pager.performTouchInput {
            moveBy(center.copy(x = -width*.35f, y = 0f), delayMillis = 80)
            up()
        }
        ui.waitUntil(5000) { selected.intValue==1 && pages.get(1)==2 && pages.get(0)!=2 }
        assertTrue(pages.get(2)!=2)
    }

    @Test fun enlargedSelectedLabelFitsThroughoutSwipe() {
        val position = mutableFloatStateOf(0f)
        val scale = mutableFloatStateOf(1f)
        var minimum = 0f
        ui.runOnUiThread {
            ui.activity.setContent {
                val density = Density(LocalDensity.current.density, scale.floatValue)
                CompositionLocalProvider(LocalDensity provides density) {
                    ShareTheme {
                        SideEffect { minimum = with(density) { 26.dp.toPx() + 14.sp.toPx() + 8.dp.toPx() } }
                        ShareIconTabs(listOf("Статы", "Магия"), 0, {}, Modifier.testTag("tabs"),
                            position = { position.floatValue }) { Box(Modifier.size(26.dp)) }
                    }
                }
            }
        }
        fun height() = ui.onNodeWithTag("tabs").fetchSemanticsNode().boundsInWindow.height
        val initial = height()
        ui.runOnIdle { scale.floatValue = 1.65f }
        val larger = height()
        assertTrue("scaled height=$larger minimum=$minimum",larger > initial && larger >= minimum - 2f)
        for(step in 1..4){
            ui.runOnIdle { position.floatValue = step/4f }
            assertEquals(larger,height(),1f)
        }
    }

    @Test fun onlyMovingIconsRecompose() {
        val labels = List(8) { "Вкладка $it" }
        val position = mutableFloatStateOf(0f)
        val updates = IntArray(labels.size)
        val weights = FloatArray(labels.size)
        ui.runOnUiThread {
            ui.activity.setContent {
                ShareTheme {
                    ShareIconTabs(labels, 0, {}, position = { position.floatValue }) { index ->
                        val fraction = LocalShareTabProgress.current
                        SideEffect {
                            updates[index]++
                            weights[index] = fraction
                        }
                        Text(index.toString())
                    }
                }
            }
        }
        val before = ui.runOnIdle { updates.copyOf() }
        val counts = mutableListOf(before.toList())
        for (step in 1..4) {
            ui.runOnIdle { position.floatValue = step / 4f }
            ui.runOnIdle {
                assertEquals(1f - step / 4f, weights[0], 0f)
                assertEquals(step / 4f, weights[1], 0f)
                counts += updates.toList()
                for (i in 2 until labels.size) {
                    assertTrue(before[i] > 0)
                    assertEquals(0f, weights[i], 0f)
                }
            }
        }
        for (i in 2 until labels.size) assertEquals("Static tab $i: $counts", before[i], counts.last()[i])
    }
}
