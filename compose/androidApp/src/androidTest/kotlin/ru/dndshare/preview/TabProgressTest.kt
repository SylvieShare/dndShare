package ru.dndshare.preview

import androidx.activity.compose.setContent
import androidx.compose.material3.Text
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
