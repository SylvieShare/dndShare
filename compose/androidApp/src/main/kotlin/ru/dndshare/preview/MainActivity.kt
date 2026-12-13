package ru.dndshare.preview

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import ru.dndshare.data.Client
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.sylvieshare.ui.*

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
            DndApp(app.client, app.platform, navigation) { UpdatePanel() }
        }
    }

    private var route: () -> String = { "/" }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("route", route())
        super.onSaveInstanceState(outState)
    }
}

@Composable
private fun UpdatePanel() {
    val context = LocalContext.current
    val updater = remember(context) { ApkUpdater(context) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var release by remember { mutableStateOf<Release?>(null) }
    var ready by remember { mutableStateOf<ReadyApk?>(null) }

    fun runCheck(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (problem: UpdateProblem) {
                message = problem.message.orEmpty()
            } catch (_: Exception) {
                message = "Не удалось получить или проверить обновление. Повторите попытку."
            } finally {
                busy = false
            }
        }
    }

    fun checkFeed() = runCheck {
        release = withContext(Dispatchers.IO) { updater.check() }
        if (release == null) message = "Установлена последняя версия."
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCheck {
            ready = withContext(Dispatchers.IO) { updater.readLocal(uri) }
        }
    }
    LaunchedEffect(Unit) { if (BuildConfig.UPDATE_FEED.isNotEmpty()) checkFeed() }
    ShareHint("Установлена версия " + BuildConfig.VERSION_NAME)
    if (busy) ShareSkeleton()
    if (message.isNotBlank()) Text(message)
    val apk = ready
    val available = release
    when {
        apk != null -> ShareButton({
            try {
                if (!updater.install(apk)) {
                    message = "Разрешите установку из этого приложения и нажмите «Установить» ещё раз."
                }
            } catch (_: Exception) {
                ready = null
                message = "Не удалось открыть установщик. Проверьте APK ещё раз."
            }
        }, Modifier.fillMaxWidth()) { Text("Установить " + apk.version) }
        available != null -> ShareButton({
            runCheck { ready = withContext(Dispatchers.IO) { updater.download(available) } }
        }, Modifier.fillMaxWidth(), busy = busy) { Text("Скачать " + available.version) }
        BuildConfig.UPDATE_FEED.isNotEmpty() -> ShareButton({ checkFeed() }, busy = busy) { Text("Проверить обновления") }
        else -> ShareHint("Для обновления выберите APK новой версии на устройстве.")
    }
    ShareSecondaryButton({ pick.launch(arrayOf(APK_MIME)) }, Modifier.fillMaxWidth(), enabled = !busy) {
        Text("Выбрать APK")
    }
}
