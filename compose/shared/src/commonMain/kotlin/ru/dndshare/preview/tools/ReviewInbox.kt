package ru.dndshare.preview.tools

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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

internal val LocalReviewCount = compositionLocalOf<Int?> { null }

internal fun inboxAvailable(service: Administration,path: String): Boolean =
    service.reviewer && !path.startsWith("/screen/") && !path.startsWith("/map-screen/") &&
        !path.endsWith("/print") && !path.startsWith("/char/preview") && path!="/admin?tab=error-reports"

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
internal fun ReviewPanel(request: Request<List<JsonObject>>,modifier: Modifier) {
    val reports = request.value.orEmpty()
    val nav = LocalNav.current
    val service = LocalSpace.current.administration
    var expanded by remember(request,nav.current) { mutableStateOf(false) }
    var operation by remember(request) { mutableStateOf<AdminOperation?>(null) }
    val action = rememberAction()
    val wide = LocalWindowInfo.current.containerSize.width / androidx.compose.ui.platform.LocalDensity.current.density >= 1050
    if (!expanded && reports.isNotEmpty()) {
        Box(modifier.padding(start=if(wide)236.dp else 10.dp,bottom=58.dp).size(42.dp)
            .shadow(8.dp,CircleShape).clip(CircleShape).background(Share.colors.popup)
            .background(Share.colors.selection).border(1.dp,Share.colors.accent.copy(alpha=.45f),CircleShape)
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
