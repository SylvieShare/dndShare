package ru.dndshare.preview

import android.graphics.*
import android.view.View.MeasureSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import android.widget.ImageView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.dndshare.data.*

@RunWith(AndroidJUnit4::class)
class CoverDisplayTest {
    @Test fun orientedDecodeIsBoundedAndNativeLayersReleaseBothPhotos() {
        val instrument=InstrumentationRegistry.getInstrumentation()
        val source=Bitmap.createBitmap(3200,1200,Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.BLUE)
        val raw=ByteArrayOutputStream().use { source.compress(Bitmap.CompressFormat.PNG,100,it);it.toByteArray() }
        source.recycle()
        val decoded=decodeOriented(raw,2560)
        assertTrue(decoded.width in 1..2560)
        assertEquals(1600,decoded.width)
        val next=Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888)
        next.eraseColor(Color.RED)
        instrument.runOnMainSync {
            val dimensions=mutableListOf<CoverSize>()
            val view=CoverPhotoView(instrument.targetContext) { dimensions+=it }
            fun layout(w:Int,h:Int) {
                view.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY))
                view.layout(0,0,w,h)
            }
            view.show(decoded)
            layout(180,360)
            assertEquals(2,view.childCount)
            assertEquals(ImageView.ScaleType.CENTER_CROP,(view.getChildAt(1) as ImageView).scaleType)
            val output=Bitmap.createBitmap(180,360,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(output))
            assertEquals(Color.BLUE,output.getPixel(90,180))
            layout(360,180)
            view.show(next)
            assertEquals(listOf(CoverSize(180,360),CoverSize(360,180)),dimensions)
            view.clear()
            for(i in 0..1) assertNull((view.getChildAt(i) as ImageView).drawable)
            output.recycle()
        }
        next.recycle()
        decoded.recycle()
    }

    @Test fun activityRecreationKeepsPhotoAndLogoutClearsIt() {
        val app=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as PreviewApplication
        val player=app.covers.player
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val photo=CoverPhoto("harbour",listOf("/api/storage/images/9001"),emptyList())
            fun loaded():Bitmap=runBlocking { withTimeout(12000) {
                player.image.filterNotNull().first()
            } }
            runBlocking { withTimeout(12000) { app.client.account.state.first { !it.checking && it.user?.id==7L } } }
            scenario.onActivity { player.show("portrait",listOf(photo),photo.uid) }
            val image=loaded()
            scenario.recreate()
            scenario.onActivity {
                assertSame(player,(it.application as PreviewApplication).covers.player)
                assertSame(image,player.image.value)
            }
            runBlocking { withTimeout(12000) {
                app.client.account.state.first { !it.checking && it.user?.id==7L }
                app.client.account.logout()
                player.status.first { it.owner.isEmpty() }
                val cache=app.cacheDir.resolve("display-images")
                while (!cache.listFiles().isNullOrEmpty()) delay(50)
            } }
            assertNull(player.image.value)
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertNull(player.image.value)
        assertEquals(CoverStatus(),player.status.value)
    }
}
