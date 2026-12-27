package ru.dndshare.preview.tools

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal fun inboxAvailable(service: Administration,path: String): Boolean =
    service.reviewer && !path.startsWith("/screen/") && !path.startsWith("/map-screen/") &&
        !path.endsWith("/print") && !path.startsWith("/char/preview") && !path.startsWith("/chars/new") && path!="/chars/preview" && path!="/admin?tab=error-reports"

@Composable
internal fun reviewInbox(service: Administration,path: String): Request<List<JsonObject>>? {
    if (!inboxAvailable(service,path) || LocalOffline.current) return null
    val focused = LocalWindowInfo.current.isWindowFocused
    val request = rememberRequest(service) { service.review().records("reports") }
    LaunchedEffect(request,focused) {
        while (focused) {
            delay(5000)
            if (!request.loading) request.retry()
        }
    }
    return request
}

@Composable
internal fun ReviewPanel(request: Request<List<JsonObject>>,modifier: Modifier,
    opened:MutableState<Boolean>,floating:Boolean) {
    val reports = request.value.orEmpty()
    val nav = LocalNav.current
    val service = LocalSpace.current.administration
    var expanded by opened
    var operation by remember(request) { mutableStateOf<AdminOperation?>(null) }
    val action = rememberAction()
    var location by remember(request) { mutableStateOf<Offset?>(null) }
    if (floating && !expanded && reports.isNotEmpty()) BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val edge = with(density) { 42.dp.roundToPx() }
        val dx = (constraints.maxWidth-edge).coerceAtLeast(1)
        val dy = (constraints.maxHeight-edge).coerceAtLeast(1)
        val start = with(density) { (if (maxWidth>=1200.dp) 236.dp else 10.dp).toPx() }
        val bottom = with(density) { 58.dp.toPx() }
        val initial = Offset((start/dx).coerceIn(0f,1f),(1f-bottom/dy).coerceIn(0f,1f))
        Box(Modifier.offset {
            val pos = location ?: initial
            IntOffset((pos.x*dx).roundToInt(),(pos.y*dy).roundToInt())
        }.size(42.dp)
            .shadow(8.dp,CircleShape).clip(CircleShape).background(Share.colors.popup)
            .background(Share.colors.selection).border(1.dp,Share.colors.accent.copy(alpha=.45f),CircleShape)
            .pointerInput(dx,dy,initial) {
                detectDragGestures { pointer,drag ->
                    pointer.consume()
                    val pos = location ?: initial
                    location = Offset((pos.x+drag.x/dx).coerceIn(0f,1f),(pos.y+drag.y/dy).coerceIn(0f,1f))
                }
            }
            .clickable(onClickLabel="Открыть список заявок") { expanded=true }
            .semantics { contentDescription = "Заявки · " + reports.size },contentAlignment=Alignment.Center) {
            Text(reports.size.toString(),fontWeight=FontWeight.Bold,color=Share.colors.highlight)
        }
    }
    if (!expanded) return
    ShareDialog(onDismissRequest={ if (!action.busy) expanded=false },
        title={ ShareHeading("Ошибки на страницах") },
        text={
            Column(Modifier.fillMaxWidth()) {
                ShareHint("В обзоре · " + reports.size)
                request.failure?.let { Text(it,color=Share.colors.danger) }
                LazyColumn(Modifier.heightIn(max=530.dp).imePadding(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    items(reports,key={ it.numberId() }) { row ->
                        ReportCard(row,service,{ operation=it },request::retry)
                    }
                }
            }
        },
        confirmButton={ ShareTextButton({ expanded=false },enabled=!action.busy) { Text("Свернуть") } },
        dismissButton={ ShareTextButton({
            expanded=false
            nav.go("/admin?tab=error-reports")
        },enabled=!action.busy) { Text("Все заявки") } })
    operation?.let { job ->
        AdminConfirmation(job,action,{ operation=null },request::retry)
    }
}
