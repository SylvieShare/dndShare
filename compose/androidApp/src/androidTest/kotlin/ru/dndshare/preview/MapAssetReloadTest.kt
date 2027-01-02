package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MapAssetReloadTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun reloadKeepsTheBrushAndShowsThePublishedModel() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="map-asset-reload")
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        fun show(label:String):SemanticsNodeInteraction {
            val node=ui.onAllNodesWithText(label).onFirst()
            ui.waitUntil(20000) { node.isDisplayed() }
            return node
        }
        fun reference() {
            ui.onNode(hasContentDescription("Справочник моделей") and hasClickAction()).performClick()
        }
        show("Аделина")
        ui.runOnUiThread {
            val activity=ui.activity
            val path=Uri.parse("dndshare-preview://open/maps/editor/library")
            activity.startActivity(Intent(Intent.ACTION_VIEW,path,activity,MainActivity::class.java))
        }
        show("Затопленный зал")
        reference()
        show("Каменный куб").performClick()
        show("Каменный куб").assertIsDisplayed()

        val publish=URL("http://127.0.0.1:18645/api/map-fixture/publish").openConnection() as HttpURLConnection
        try {
            publish.connectTimeout=5000
            publish.readTimeout=5000
            check(publish.responseCode==200)
        } finally { publish.disconnect() }

        reference()
        show("Обновить модели").performClick()
        show("Куб с мозаикой").assertIsDisplayed()
        show("Закрыть").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("Справочник моделей").fetchSemanticsNodes().isEmpty() }
        show("Куб с мозаикой").assertIsDisplayed()
        show("Затопленный зал").assertIsDisplayed()
    }
}
