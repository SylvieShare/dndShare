package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DisplayPrivacyTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()

    private fun advance(step:String) {
        val connection=URL("http://127.0.0.1:18645/api/test-display/$step").openConnection() as HttpURLConnection
        try {
            connection.requestMethod="POST"
            connection.connectTimeout=3000
            connection.readTimeout=12000
            assertEquals(step,204,connection.responseCode)
        } finally { connection.disconnect() }
    }

    // Sample the central area, excluding system bars and emulator overlays.
    private fun light(paper:Boolean=false):Double {
        val frame=checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            var count=0
            for (i in 1..19) for (j in 2..18) {
                val rgb=frame.getPixel(i*frame.width/20,j*frame.height/20)
                val parchment=(rgb shr 16 and 255)>214 && (rgb shr 8 and 255)>210 && (rgb and 255)>185
                val matches=if(paper)parchment else rgb and 0xffffff != 0
                if(matches)count++
            }
            return count/(19.0*17)
        } finally { frame.recycle() }
    }

    private fun awaitFrame(label:String,paper:Boolean=false,ready:(Double)->Boolean) {
        val until=SystemClock.elapsedRealtime()+20000
        do {
            val value=light(paper)
            if(ready(value))return
            SystemClock.sleep(250)
        } while(SystemClock.elapsedRealtime()<until)
        fail("No expected frame at "+label)
    }

    @Test fun blackoutOvertakesPendingCombat() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="display-privacy")
        val app=instrumentation.targetContext
        check(app.packageName=="ru.dndshare.preview.smoke")
        val launch=Intent(Intent.ACTION_VIEW,Uri.parse("dndshare-preview://open/screen/DEMO"),app,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<MainActivity>(launch).use {
            advance("ready")
            awaitFrame("letter",paper=true) { it>.95 }
            it.moveToState(Lifecycle.State.CREATED)
            advance("hold")
            it.moveToState(Lifecycle.State.RESUMED)
            advance("pending")
            awaitFrame("return without grant",paper=true) { coverage -> coverage<.08 }
            advance("renew")
            awaitFrame("renewed",paper=true) { coverage -> coverage>.95 }
            advance("combat")
            awaitFrame("no letter") { it<.08 }
            advance("blackout")
            awaitFrame("blackout") { it==0.0 }
            advance("release")
            SystemClock.sleep(900)
            assertEquals(0.0,light(),0.0)
            advance("reveal")
            awaitFrame("reveal",paper=true) { it>.95 }
        }
    }
}
