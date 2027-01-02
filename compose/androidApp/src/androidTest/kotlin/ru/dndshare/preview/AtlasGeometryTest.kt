package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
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
class AtlasGeometryTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun draggingAStaleStopCanKeepOnlyItsCoordinates() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture") == "atlas-geometry")
        check(ui.activity.packageName == "ru.dndshare.preview.smoke")
        fun show(label: String): SemanticsNodeInteraction {
            val node=ui.onAllNodesWithText(label).onFirst()
            ui.waitUntil(20000) { node.isDisplayed() }
            return node
        }
        show("Аделина")
        ui.runOnUiThread {
            val activity=ui.activity
            val path=Uri.parse("dndshare-preview://open/sessions/table?view=globalMaps")
            activity.startActivity(Intent(Intent.ACTION_VIEW,path,activity,MainActivity::class.java))
        }
        show("Тропа")
        val root=ui.onRoot()
        var stop: Offset? = null
        ui.waitUntil(20000) {
            val image=root.captureToImage().asAndroidBitmap()
            val pixels=IntArray(image.width*image.height)
            image.getPixels(pixels,0,image.width,0,0,image.width,image.height)
            var left=image.width
            var top=image.height
            var right=0
            var bottom=0
            for (y in 0 until image.height step 3) for (x in 0 until image.width step 3) {
                if (pixels[y*image.width+x]!=0xff29517d.toInt()) continue
                left=minOf(left,x)
                top=minOf(top,y)
                right=maxOf(right,x)
                bottom=maxOf(bottom,y)
            }
            if (right-left<150 || bottom-top<100) false else {
                stop=Offset(left+(right-left)*.24f,top+(bottom-top)*.32f)
                true
            }
        }
        val update=URL("http://127.0.0.1:18645/api/atlas-geometry-peer").openConnection() as HttpURLConnection
        try {
            update.connectTimeout=5000
            update.readTimeout=5000
            check(update.responseCode==200)
        } finally { update.disconnect() }

        val start=requireNotNull(stop)
        root.performTouchInput {
            down(start)
            moveTo(start+Offset(54f,39f),delayMillis=150)
            up()
        }
        show("Положение · Порт").assertIsDisplayed()
        show("Применить мою правку").performClick()
        show("Применить").performClick()
        show("Тропа").assertIsDisplayed()
    }
}
