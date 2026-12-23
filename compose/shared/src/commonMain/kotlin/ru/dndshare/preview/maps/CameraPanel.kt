package ru.dndshare.preview.maps

import ru.dndshare.preview.FormDialog
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.SheetPatch
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

internal class CameraControls(
    val ready: Boolean,
    val write: (SheetPatch) -> Unit,
    val broadcast: ((SceneView,String?) -> Unit)? = null,
    val liveId: String? = null,
)

@Composable
internal fun CameraPanel(
    doc: JsonObject, current: SceneView?, controls: CameraControls, close: () -> Unit, show: (SceneView) -> Unit,
    marker:(String)->Unit, settings:(String)->Unit,
) {
    var name by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<JsonObject?>(null) }
    var removing by remember { mutableStateOf<JsonObject?>(null) }
    val rows = doc.rows("cameras")
    val send = controls.broadcast
    val change = editing
    val live = controls.liveId
    FormDialog(onDismissRequest=close,title={ ShareHeading("Камеры") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if (current != null) {
                ShareLabeledField(name,{ name=it.take(100) },"Название ракурса")
                if (change == null) {
                    ShareButton({
                        controls.write(doc.saveCamera(name,current.editorCamera()))
                        close()
                    },enabled=controls.ready && name.isNotBlank() && rows.size<64) { Text("Сохранить ракурс") }
                    if (send != null) ShareSecondaryButton({
                        send(current,null)
                        close()
                    },enabled=controls.ready) { Text("Показать этот вид игрокам") }
                } else {
                    ShareHint("Заменить «" + change.text("name") + "» текущим видом?")
                    ShareButton({
                        controls.write(doc.saveCamera(name,current.editorCamera(),change.text("id")))
                        close()
                    },enabled=controls.ready && name.isNotBlank()) { Text("Заменить") }
                    ShareTextButton({ editing=null;name="" }) { Text("Отмена") }
                }
            } else ShareHint("Впишите карту в окно перед сохранением вида.")
            if (rows.isEmpty()) ShareHint("Поверните или приблизьте карту и сохраните ракурс. В сессии его можно отправить на экран игроков.")
            for (row in rows) {
                val id = row.text("id")
                val pose = SceneView.read(row["view"])
                HorizontalDivider(color=Share.colors.border)
                ShareTitle(row.text("name"),style=MaterialTheme.typography.titleMedium)
                if (live == id) ShareHint("Этот ракурс видят игроки.")
                if (pose == null) ShareHint("Проверьте параметры этой камеры.")
                else FlowRow {
                    ShareTextButton({ show(pose);close() }) { Text("Перейти") }
                    if (send != null) ShareTextButton({
                        send(pose,id)
                        close()
                    },enabled=controls.ready) { Text("Игрокам") }
                    ShareTextButton({ marker(id);close() },enabled=controls.ready) { Text("На карте") }
                    ShareTextButton({ settings(id);close() },enabled=controls.ready) { Text("Настроить") }
                    ShareTextButton({ name=row.text("name");editing=row },
                        enabled=controls.ready && current!=null) { Text("Изменить") }
                    ShareTextButton({ removing=row },enabled=controls.ready && live!=id) {
                        Text("Удалить",color=Share.colors.danger)
                    }
                }
            }
        }
    },confirmButton={ ShareTextButton(close) { Text("Закрыть") } })
    removing?.let { row ->
        ShareDialog(onDismissRequest={ removing=null },title={ ShareHeading("Удалить камеру?") },
            text={ Text(row.text("name")) },
            confirmButton={ ShareButton({
                controls.write(doc.deleteCamera(row.text("id")))
                close()
            },enabled=controls.ready && live!=row.text("id"),destructive=true) { Text("Удалить") } },
            dismissButton={ ShareTextButton({ removing=null }) { Text("Отмена") } })
    }
}
