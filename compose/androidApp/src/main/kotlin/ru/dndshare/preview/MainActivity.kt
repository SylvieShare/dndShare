package ru.dndshare.preview

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ru.dndshare.data.Client

class PreviewApplication : Application() {
    internal val covers by lazy { CoverRuntime(this) }
    internal val platform by lazy { AndroidServices(this) }
    internal val client by lazy { Client(platform, AndroidStorage(this), platform, platform, AndroidPriorStorage(this)) }
}

class MainActivity : ComponentActivity() {
    private lateinit var gallery:AndroidGalleryDisplay
    private val navigation = Navigation()
    private var foreground by mutableStateOf(false)
    internal val photos = AndroidPhotos(this)
    private val uploads = AndroidUploads(this)
    private val printer = AndroidPrinter(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.BLACK), SystemBarStyle.dark(android.graphics.Color.BLACK))
        val history = savedInstanceState?.getStringArrayList("history")
        when {
            history != null -> navigation.restoreHistory(history)
            savedInstanceState?.getString("route") != null -> navigation.restore(savedInstanceState.getString("route").orEmpty())
            else -> openLink(intent)
        }
        val app = application as PreviewApplication
        gallery=AndroidGalleryDisplay(this,app.covers.player)
        setContent {
            BackHandler(navigation.canGoBack || navigation.report) { navigation.back() }
            androidx.compose.runtime.CompositionLocalProvider(LocalGalleryDisplay provides gallery) {
                DndApp(app.client, app.platform, navigation, engine = SheetEngine, versionName = BuildConfig.VERSION_NAME, photos = photos, printer = printer, uploads = uploads, foreground = foreground)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        foreground = true
    }

    override fun onResume() {
        super.onResume()
        gallery.resume()
    }

    override fun onPause() {
        gallery.pauseActivity()
        super.onPause()
    }

    override fun onStop() {
        gallery.background()
        foreground = false
        super.onStop()
    }

    override fun onDestroy() {
        gallery.dispose()
        printer.close()
        super.onDestroy()
    }

    private fun openLink(link: Intent) {
        val uri = link.data ?: return
        if (link.action==Intent.ACTION_VIEW && uri.userInfo==null && uri.port==-1) navigation.openLink(uri.toString())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openLink(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("history", ArrayList(navigation.history()))
        super.onSaveInstanceState(outState)
    }
}
