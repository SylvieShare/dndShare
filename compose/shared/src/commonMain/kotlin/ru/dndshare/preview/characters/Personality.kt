package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private val origin=listOf("person_origin" to "Происхождение","person_alignment" to "Мировоззрение")
private val appearance=listOf("person_height" to "Рост","person_weight" to "Вес","person_age" to "Возраст",
    "person_eyes" to "Глаза","person_skin" to "Кожа","person_hair" to "Волосы")
private val traits=listOf("person_traits" to "Черты характера","person_ideals" to "Идеалы",
    "person_bonds" to "Привязанности","person_flaws" to "Слабости")
private val story=listOf("person_backstory" to "Предыстория персонажа","person_allies" to "Союзники и организации")

internal val personalityLabels = (origin + appearance + traits + story).toMap()

@Composable
internal fun Personality(editor:SheetEditor) {
    val values=editor.sheet.values
    val portrait=editor.sheet.portrait
    val wide=LocalWindow.current==ShareWindow.Desktop
    fun visible(id:String)=editor.canEdit || values.text(id).isNotBlank()
    fun fields(input:List<Pair<String,String>>) = input.filter { visible(it.first) }
    val main=fields(origin)
    val details=fields(appearance)
    val character=fields(traits)
    val biography=fields(story)
    val showPhoto=editor.owner || portrait!=null
    if (main.isNotEmpty()) ShareTile(Modifier.fillMaxWidth()) { Kicker("Основное"); ShortFields(editor,main) }
    if (showPhoto || visible("person_appearance") || details.isNotEmpty()) ShareTile(Modifier.fillMaxWidth()) {
        Kicker("Облик")
        Row(horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            if (showPhoto) {
                var open by remember { mutableStateOf(false) }
                Box(Modifier.size(if(wide)148.dp else 84.dp,if(wide)174.dp else 96.dp)
                    .background(Share.colors.selection,MaterialTheme.shapes.medium)
                    .clickable(enabled=editor.enabled || portrait!=null,onClickLabel="Портрет персонажа") { open=true },
                    contentAlignment=Alignment.Center) {
                    if (portrait!=null) Artwork(portrait,editor.sheet.name,Modifier.fillMaxSize())
                    else Icon(painterResource(Res.drawable.lucide_image),"Фото",Modifier.size(28.dp),tint=Share.colors.highlight)
                }
                if (open) FormDialog(onDismissRequest={ open=false },title={ ShareHeading("Портрет персонажа") },
                    text={
                        if (editor.owner) PortraitField(values["ava"] as? JsonObject,false,editor.enabled) {
                            editor.set(listOf("ava"),it ?: JsonNull);open=false
                        } else Artwork(portrait,editor.sheet.name,Modifier.fillMaxWidth().height(360.dp),fit=true)
                    },confirmButton={ ShareTextButton({open=false}) { Text("Закрыть") } })
            }
            if (visible("person_appearance")) Column(Modifier.weight(1f)) {
                PersonalValue(editor,"person_appearance","Внешность",true)
            }
        }
        ShortFields(editor,details)
    }
    for ((heading, group) in listOf("Характер" to character, "История" to biography)) {
        if (group.isNotEmpty()) ShareTile(Modifier.fillMaxWidth(),gap=14.dp) {
            Kicker(heading)
            for ((key,label) in group) PersonalValue(editor,key,label,true)
        }
    }
    PersonPhotos(editor)
    if (!showPhoto && !visible("person_appearance") && main.isEmpty() && details.isEmpty() &&
        character.isEmpty() && biography.isEmpty() && values["person_photos"].arrayValue().isEmpty())
        ShareHint("Сведения о личности пока не заполнены.")
}

@Composable
private fun ShortFields(editor:SheetEditor,fields:List<Pair<String,String>>) {
    for (line in fields.chunked(2)) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        for ((field,title) in line) Column(Modifier.weight(1f)) { PersonalValue(editor,field,title,false) }
    }
}

@Composable
internal fun PersonalValue(editor:SheetEditor,field:String,title:String,rich:Boolean) {
    val raw=editor.sheet.values[field]
    val current=editor.sheet.values.text(field)
    val editable=editor.enabled && (raw==null || raw is JsonPrimitive)
    var before by rememberSaveable(editor.id, field, editor.owner) { mutableStateOf<String?>(null) }
    if (rich && before != null && before == current) {
        val original = requireNotNull(before)
        var draft by rememberSaveable(editor.id, field, editor.owner, original) { mutableStateOf(original) }
        DescriptionField(draft, title, enabled = editable) { draft = it }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            ShareTextButton({ before = null }) { Text("Отмена") }
            ShareButton({
                editor.checked({ before = null }) {
                    require(editor.sheet.values.text(field) == original) { "Поле уже изменилось." }
                    listOf(SheetPatch(path = sheetPath("values", field), value = JsonPrimitive(draft)))
                }
            }, enabled = editable && draft != original) { Text("Готово") }
        }
        return
    }
    Column(Modifier.fillMaxWidth().clickable(enabled=editable,onClickLabel="Изменить · $title") { before=current }
        .padding(vertical=4.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(title.uppercase(),Modifier.weight(1f),fontSize=11.sp,lineHeight=14.sp,
                fontWeight=FontWeight.Bold,color=Share.colors.muted)
            if (editable) Icon(painterResource(Res.drawable.lucide_pencil),null,Modifier.size(14.dp),tint=Share.colors.muted)
        }
        if (raw is JsonArray || raw is JsonObject) ShareHint("У этого поля другой формат.")
        else if (current.isBlank()) ShareHint(if(editable)"Указать" else "—")
        else if (rich) CompositionLocalProvider(LocalReadingStyle provides
            MaterialTheme.typography.displayLarge.copy(fontSize=17.sp,lineHeight=22.sp,letterSpacing=0.sp)) {
            RichDescription(current)
        }
        else Text(current,fontSize=15.sp)
        if (!rich) HorizontalDivider(color=Share.colors.border)
    }
    val original=before ?: return
    fun close() { before=null }
    fun save(next:String) {
        if (next==original) { close();return }
        if (editor.enabled && original==current) editor.checked(::close) {
            listOf(SheetPatch(path=sheetPath("values",field),value=JsonPrimitive(next)))
        }
    }
    if (current!=original) {
        ShareDialog(onDismissRequest=::close,title={ ShareHeading(title) },
            text={ ShareHint("Поле уже изменилось. Откройте его заново.") },
            confirmButton={ ShareButton(::close) { Text("Закрыть") } })
    } else if (field=="person_alignment") FormDialog(onDismissRequest=::close,title={ShareHeading(title)},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            AlignmentGrid(current, ::save)
        }
    },confirmButton={ ShareTextButton(::close) { Text("Отмена") } })
    else {
        var next by rememberSaveable(editor.id, field, editor.owner, original) { mutableStateOf(original) }
        FormDialog(onDismissRequest=::close,title={ ShareHeading(title) },
            text={ ShareField(next,{next=it},Modifier.fillMaxWidth(),singleLine=true) },
            confirmButton={ ShareButton({save(next.trim())},enabled=editable && original!=next.trim()) { Text("Сохранить") } },
            dismissButton={ ShareTextButton(::close) { Text("Отмена") } })
    }
}
