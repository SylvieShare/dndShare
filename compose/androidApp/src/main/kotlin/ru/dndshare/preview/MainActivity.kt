package ru.dndshare.preview

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import ru.dndshare.data.Client

class PreviewApplication : Application() {
    internal val platform by lazy { AndroidServices(this) }
    internal val client by lazy { Client(platform, AndroidStorage(this), platform) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        val app = application as PreviewApplication
        setContent {
            val navigation = remember { Navigation(savedInstanceState?.getString("route").orEmpty()) }
            route = { navigation.current }
            BackHandler(navigation.canGoBack) { navigation.back() }
            DndApp(app.client, app.platform, navigation, versionName = BuildConfig.VERSION_NAME)
        }
    }

    private var route: () -> String = { "/" }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("route", route())
        super.onSaveInstanceState(outState)
    }
}
