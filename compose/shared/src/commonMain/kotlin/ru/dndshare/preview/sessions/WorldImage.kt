package ru.dndshare.preview.sessions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.text
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

/** Only the header image is edited here. The full form stages its own fields. */
@Composable
internal fun WorldImage(
    row:WorldRow,modifier:Modifier,story:Story,action:Action,enabled:Boolean,choosing:Boolean,
    open:()->Unit,close:()->Unit,edit:()->Unit,refresh:()->Unit,
) {
    val npc=row.ref.kind==StoryKind.Npc
    val current=row.value["imageId"].referenceId()?.takeIf { it>0 }
    val label=if(npc)"портрет" else "изображение"
    var menu by remember(row.ref) { mutableStateOf(false) }
    var clearing by remember(row.ref) { mutableStateOf(false) }
    Box {
        RecordIcon(row,modifier.clickable(enabled=enabled,onClickLabel="Изменить "+label) { menu=true },large=true)
        if (menu && enabled) ShareActionMenu({menu=false}) {
            ShareActionItem((if(current==null)"Добавить " else "Заменить ")+label,
                icon={Icon(painterResource(Res.drawable.lucide_image),null)}) { menu=false;clearing=false;open() }
            if (current!=null) ShareActionItem("Убрать "+label,danger=true,
                icon={Icon(painterResource(Res.drawable.lucide_trash),null)}) {
                menu=false
                open()
                clearing=true
            }
            ShareMenuDivider()
            ShareActionItem("Все поля",icon={Icon(painterResource(Res.drawable.lucide_pencil),null)}) {
                menu=false
                edit()
            }
        }
    }
    if (!choosing) return
    val before=remember { row }
    val picker=LocalUploads.current
    suspend fun saveImage(id:Long?) {
        if(id!=before.value["imageId"].referenceId()){
            story.save(before.ref.kind,null,before.value,worldImageChange(before.ref.kind,id))
            refresh()
        }
        close()
    }
    if (clearing) {
        ShareDialog(onDismissRequest={if(!action.busy)close()},
            title={ ShareHeading("Убрать "+label+"?") },
            text={
                ShareHint(if(before.value.text("imageCatalogKey").isNotBlank())
                    "Уберём изображение из карточки. Оно останется в каталоге."
                else "Если личный файл больше нигде не используется, он удалится из хранилища.")
                Feedback(action)
            },
            confirmButton={ ShareButton({ action.run { saveImage(null) } },busy=action.busy,destructive=true) {
                Text("Убрать")
            } },
            dismissButton={ ShareTextButton(close,enabled=!action.busy) { Text("Отмена") } })
    } else ImageCatalogue(story,npc,current,close,action,upload=if(picker==null)null else ({
        action.run { picker.attachment(UploadKind.Image)?.let { saveImage(it.id) } }
    })) { id,_ -> action.run { saveImage(id) } }
}
