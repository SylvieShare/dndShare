package ru.dndshare.preview

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
    private var startCount by androidx.compose.runtime.mutableIntStateOf(0)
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
        // Start profile I/O during window setup. The composition awaits this exact check.
        val initialSession=lifecycleScope.async(Dispatchers.IO) { app.client.account.restore() }
        gallery=AndroidGalleryDisplay(this,app.covers.player)
        val links=if (Build.VERSION.SDK_INT>=31) ::openLinkSettings else null
        setContent {
            BackHandler(navigation.canGoBack || navigation.report) { navigation.back() }
            androidx.compose.runtime.CompositionLocalProvider(LocalGalleryDisplay provides gallery, LocalLinkSettings provides links) {
                DndApp(app.client, app.platform, navigation, engine = SheetEngine, versionName = BuildConfig.VERSION_NAME, photos = photos, printer = printer, uploads = uploads, foreground = foreground, initialSession=initialSession, foregroundStart=startCount)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as PreviewApplication).platform.windowStarted()
        // The stopped window may render no frame before the next start.
        startCount++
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
        (application as PreviewApplication).platform.windowStopped()
        super.onStop()
    }

    override fun onDestroy() {
        gallery.dispose()
        printer.close()
        super.onDestroy()
    }

    @androidx.annotation.RequiresApi(31)
    private fun openLinkSettings():Boolean {
        val target=Uri.fromParts("package",packageName,null)
        for (action in listOf(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,Settings.ACTION_APPLICATION_DETAILS_SETTINGS)) {
            try {
                startActivity(Intent(action,target))
                return true
            } catch (_:android.content.ActivityNotFoundException) {
                continue
            } catch (_:SecurityException) {
                continue
            }
        }
        return false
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
