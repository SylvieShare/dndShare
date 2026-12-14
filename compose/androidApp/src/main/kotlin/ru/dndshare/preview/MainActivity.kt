package ru.dndshare.preview

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import ru.dndshare.data.Client

class PreviewApplication : Application() {
    internal val platform by lazy { AndroidServices(this) }
    internal val client by lazy { Client(platform, AndroidStorage(this), platform, platform, AndroidPriorStorage(this)) }
}

class MainActivity : ComponentActivity() {
    private val navigation = Navigation()
    private val photos = AndroidPhotos(this)
    private val tracks = AndroidTracks(this)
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
        setContent {
            BackHandler(navigation.canGoBack || navigation.report) { navigation.back() }
            DndApp(app.client, app.platform, navigation, versionName = BuildConfig.VERSION_NAME, photos = photos, printer = printer, tracks = tracks)
        }
    }

    override fun onDestroy() {
        printer.close()
        super.onDestroy()
    }

    private fun openLink(link: Intent) {
        val uri = link.data ?: return
        if (link.action == Intent.ACTION_VIEW && uri.scheme == "https" && uri.host == "dndshare.ru" &&
            uri.userInfo == null && uri.port == -1) navigation.restore(uri.toString())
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
