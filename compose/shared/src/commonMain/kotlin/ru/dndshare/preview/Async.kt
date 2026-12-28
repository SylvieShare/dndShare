package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.*
import ru.dndshare.data.explanation
import ru.dndshare.data.EditConflict
import ru.sylvieshare.ui.*

internal val LocalOffline = staticCompositionLocalOf { false }

internal class Request<T> {
    var value by mutableStateOf<T?>(null)
    var loading by mutableStateOf(true)
    var failure by mutableStateOf<String?>(null)
    var failureStatus by mutableStateOf<Int?>(null)
    var revision by mutableIntStateOf(0)
    fun retry() { revision++ }
}

@Composable
internal fun <T> rememberRequest(
    vararg keys: Any?,
    cache: (suspend () -> T?)? = null,
    retainOnFailure:Boolean=true,
    load: suspend () -> T,
): Request<T> {
    val result = remember(*keys) { Request<T>() }
    val issues=LocalIssues.current
    val offline = LocalOffline.current
    LaunchedEffect(result, result.revision, offline) {
        result.loading = true
        result.failure = null
        result.failureStatus = null
        try {
            if (result.value == null && cache != null) {
                try { result.value = withContext(Dispatchers.Default) { cache() } }
                catch (e: Exception) { e.explanation() }
            }
            result.value = withContext(Dispatchers.Default) { load() }
        } catch (e: Exception) {
            if (!retainOnFailure || e is ru.dndshare.data.Problem && e.status in setOf(401, 403, 404)) result.value = null
            issues?.error("Загрузка",e)
            result.failure = e.explanation()
            result.failureStatus = (e as? ru.dndshare.data.Problem)?.status
        } finally { result.loading = false }
    }
    return result
}

internal class Action(private val scope: CoroutineScope,private val issues:ClientIssues?=null) {
    var busy by mutableStateOf(false)
        private set
    var conflict by mutableStateOf<EditConflict?>(null)
    var error by mutableStateOf<String?>(null)
    fun run(job: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        conflict = null
        scope.launch {
            try { job() }
            catch (e: EditConflict) { conflict=e;error=e.message }
            catch (e: Exception) { issues?.error("Действие",e);error = e.explanation() }
            finally { busy = false }
        }
    }
}

@Composable
internal fun rememberAction(): Action {
    val scope = rememberCoroutineScope()
    val issues=LocalIssues.current
    return remember(scope,issues) { Action(scope,issues) }
}

@Composable
internal fun Feedback(action: Action) {
    action.error?.let {
        Text(it, color = Share.colors.danger)
        action.conflict?.let { conflict -> ConflictReview(conflict) }
    }
}

@Composable
internal fun <T> Loaded(request: Request<T>, content: @Composable (T) -> Unit) {
    val data = request.value
    val offline = LocalOffline.current
    request.failure?.takeUnless { offline && it == "Нет связи с сервером." }?.let {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(it, Modifier.weight(1f), color = Share.colors.muted)
            ShareTextButton(request::retry) { Text("Повторить") }
        }
    }
    if (data != null) content(data)
    else if (offline && request.failure == "Нет связи с сервером.") {
        ShareHint("Эти данные пока не сохранены на устройстве.", Modifier.padding(16.dp))
    }
    else if (request.loading) Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(4) { ShareSkeleton(Modifier.height(64.dp)) }
    }
}

@Composable
internal fun PageNotice(title:String,detail:String,button:String,click:()->Unit,enabled:Boolean=true,
                                 secondary:(@Composable ()->Unit)?=null) {
    Box(Modifier.fillMaxWidth().padding(top=24.dp),contentAlignment=Alignment.TopCenter) {
        ShareTile(Modifier.widthIn(max=460.dp).fillMaxWidth(),padding=PaddingValues(20.dp)) {
            ShareTitle(title,fontWeight=FontWeight.Bold,fontSize=18.sp)
            ShareHint(detail)
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.End)) {
                secondary?.invoke()
                ShareButton(click,enabled=enabled) { Text(button) }
            }
        }
    }
}

@Composable
internal fun Page(horizontal: Dp = 16.dp, vertical: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 1320.dp).fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = horizontal, vertical = vertical),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}
