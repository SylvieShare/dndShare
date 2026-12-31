package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun WorldDetail(
    view:SessionView,record:WorldRow,all:WorldCatalogue,repo:Story,modifier:Modifier,position:WorldBookmark,
    show:(WorldBookmark)->Unit,scene:(Long)->Unit,edit:(Editing)->Unit,refresh:()->Unit,disabled:Boolean,guard:WorldGuard,
) {
    val ref=record.ref
    val item=record.value
    val kind=ref.kind
    val accent=record.accent()
    val follow=LocalReferenceLink.current
    val preview=LocalReferenceRow.current
    val back=position.back(all.index.keys)
    val returnTo=back.focus?.takeIf { it!=ref }?.let { all.index[it] }
    val children=if (kind==StoryKind.Location) all.children(ref.id) else emptyList()
    val action=rememberAction()
    var active by remember { mutableStateOf<String?>(null) }
    var relation by remember { mutableStateOf<WorldRef?>(null) }
    val busy=disabled || action.busy
    var childHint by remember { mutableStateOf(false) }
    DisposableEffect(guard,active,action.busy) {
        guard.editing=active!=null
        guard.saving=action.busy
        onDispose { guard.editing=false;guard.saving=false }
    }
    fun save(before:WorldRow,changes:JsonObject,recovery:DraftRecovery?=null) {
        if (busy) return
        action.run {
            repo.save(kind,null,before.value,changes)
            recovery?.finish()
            active=null
            refresh()
        }
    }
    fun open(field:String) {
        if (!busy && active==null) {
            action.error=null
            action.conflict=null
            active=field
        }
    }
    @Composable fun field(key:String,title:String,max:Int=160,options:Map<String,String>?=null,card:Boolean=false) {
        val spec=kind.textField(key)
        val raw=item.text(key)
        val primary=key=="name"
        val body:@Composable ()->Unit=body@{
            if (active==key) {
                val before=remember { record }
                var text by remember { mutableStateOf(raw) }
                val drafts=LocalSpace.current.formDrafts
                val slot=remember(drafts,repo.session.uuid,ref,key) {
                    drafts.world(repo.session.uuid,kind,ref.id,field=key)
                }
                val recovery=rememberRecovery(slot,buildJsonObject { put(key,raw) },
                    { buildJsonObject { put(key,text) } },{ active=null }) { text=it.text(key) }
                if (!recovery.ready) return@body
                if (options!=null) ChooseRow(title,options.toList(),listOf(text)) { text=it }
                else if (primary && kind==StoryKind.Npc) DndNameField(text,item.text("raceName"),"Имя",!busy) { text=it.take(max) }
                else ShareField(text,{ text=it.take(max) },Modifier.fillMaxWidth(),enabled=!busy,
                    label={ Text(title) },placeholder=spec?.let { { Text(it.hint) } },singleLine=max<=160,minLines=if (max<=160) 1 else 3)
                if (key=="color") Tint(text) { text=it }
                Feedback(action)
                Row {
                    ShareIconButton({ action.run { recovery.finish();active=null } },enabled=!busy) {
                        Icon(painterResource(Res.drawable.lucide_x),"Отменить")
                    }
                    ShareIconButton({ save(before,buildJsonObject { put(key,text.trim()) },recovery) },
                        enabled=!busy && text.trim()!=raw && (!primary || text.isNotBlank()) && (key!="content" || text.isNotBlank()) &&
                            (key!="color" || Regex("#[a-fA-F0-9]{6}").matches(text))) {
                        Icon(painterResource(Res.drawable.lucide_circle_check),"Сохранить",tint=Share.colors.success)
                    }
                }
                recovery.Notice()
            } else {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    if (card && spec!=null) {
                        Icon(painterResource(spec.icon),null,Modifier.size(17.dp),tint=accent)
                        Spacer(Modifier.width(7.dp))
                    }
                    when {
                        card -> Text(title.uppercase(),Modifier.weight(1f),fontSize=11.sp,fontWeight=FontWeight.Bold,
                            color=accent,letterSpacing=.75.sp)
                        key=="color" -> Box(Modifier.size(24.dp).background(accent,MaterialTheme.shapes.small))
                        else -> Text(options?.get(raw) ?: raw.ifBlank { title },Modifier.weight(1f),
                            fontSize=if (primary) 25.sp else 15.sp,lineHeight=if (primary) 29.sp else 20.sp,
                            fontWeight=if (primary) FontWeight.Bold else FontWeight.Normal)
                    }
                    ShareIconButton({ open(key) },Modifier.size(36.dp),enabled=!busy && active==null) {
                        Icon(painterResource(Res.drawable.lucide_pencil),"Изменить · "+title,Modifier.size(15.dp),Share.colors.muted)
                    }
                }
                if (card) {
                    if (raw.isBlank()) ShareHint("Не заполнено") else RichDescription(raw)
                }
            }
        }
        if (card) ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,padding=PaddingValues(14.dp)) { body() }
        else body()
    }
    fun link(target:WorldRef)=show(position.follow(target))
    @Composable fun handbook(key:String,label:String) {
        val race=key=="raceItemId"
        val id=item[key].referenceId()
        val name=item.text(if (race) "raceName" else "bestiaryItemName")
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            val enabled=!busy && active==null
            val fallback=name.ifBlank { if(id!=null) "Запись №$id" else if(race)"Раса не выбрана" else "Не привязан" }
            if (!race && id!=null && preview!=null) Box(Modifier.weight(1f)) {
                preview(id,fallback,enabled)
            } else Text(fallback,
                Modifier.weight(1f).clickable(enabled=enabled && id!=null && follow!=null) { follow?.invoke("/handbook/item/"+id) },
                color=if (id==null) Share.colors.secondary else Share.colors.highlight)
            ShareIconButton({ open(key) },Modifier.size(36.dp),enabled=!busy && active==null) {
                Icon(painterResource(Res.drawable.lucide_pencil),label,Modifier.size(15.dp),Share.colors.muted)
            }
        }
        if (active==key) {
            val before=remember { record }
            WorldItemPicker(repo.session,race,action,{ active=null }) { value ->
                save(before,buildJsonObject { put(key,value?.let { JsonPrimitive(it.id) } ?: JsonNull) })
            }
        }
    }

    @Composable fun actions() {
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            @Composable fun command(icon:org.jetbrains.compose.resources.DrawableResource,label:String,
                                    destructive:Boolean=false,run:()->Unit) {
                ShareIconButton(run,Modifier.size(38.dp).background(Share.colors.raised,MaterialTheme.shapes.small),
                    enabled=!busy && active==null) {
                    Icon(painterResource(icon),label,Modifier.size(17.dp),
                        if (destructive) Share.colors.danger else Share.colors.text)
                }
            }
            if (kind==StoryKind.Material) BroadcastMaterial(view,item,!busy && active==null)
            if (kind==StoryKind.Location) {
                command(Res.drawable.lucide_folder_plus,"Вложить место") { edit(Editing(kind,parent=ref.id)) }
                command(Res.drawable.lucide_user_round_plus,"Добавить NPC") { edit(Editing(StoryKind.Npc,relation=ref)) }
            }
            command(Res.drawable.lucide_trash,"Удалить запись",true) {
                if (children.isNotEmpty()) childHint=true else edit(Editing(kind,item,delete=true))
            }
        }
    }

    BoxWithConstraints(modifier.clip(MaterialTheme.shapes.medium).background(Share.colors.surface)) {
        val compact=maxWidth<480.dp
        val stackButtons=maxWidth<380.dp || active in setOf("name","status","kind","noteStyle") || kind==StoryKind.Material && maxWidth<570.dp
        val detailScroll=rememberScrollState()
        val scrolling=if (constraints.hasBoundedHeight) Modifier.verticalScroll(detailScroll) else Modifier
        val inset=if (compact) 16.dp else 24.dp
        Column(Modifier.fillMaxWidth().then(scrolling).imePadding()) {
            if (returnTo!=null) ShareTextButton({ show(back) },enabled=active==null && !busy) {
                Icon(painterResource(Res.drawable.lucide_arrow_left),null,Modifier.size(16.dp))
                Text("Назад к «"+returnTo.name+"»")
            }
            Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(accent.copy(alpha=.21f),
                Color.Transparent,Color.Transparent))).padding(inset),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if (kind==StoryKind.Location) FlowRow {
                    all.ancestors(ref.id).forEach { parent ->
                        ShareTextButton({ link(parent.ref) },enabled=active==null && !busy) { Text(parent.name+"  ›") }
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    val icon=Modifier.size(if (compact) 68.dp else 96.dp)
                    if (kind==StoryKind.Npc || kind==StoryKind.Location) {
                        WorldImage(record,icon,repo,action,active==null && !busy,active=="imageId",
                            { open("imageId") },{ active=null },{ edit(Editing(kind,item)) },refresh)
                    } else RecordIcon(record,icon.clickable(enabled=active==null && !busy) {
                        edit(Editing(kind,item))
                    },large=true)
                    Column(Modifier.weight(1f)) {
                        if (kind==StoryKind.Location) field("kind","Тип",options=locationKinds)
                        if (kind==StoryKind.Quest) field("status","Статус",options=questLabels)
                        field("name","Название")
                        if (kind==StoryKind.Npc) {
                            handbook("raceItemId","Выбрать расу")
                            field("role","Роль")
                            field("color","Цвет #RRGGBB",7)
                        }
                        if (kind==StoryKind.Material) {
                            ShareTextButton({ edit(Editing(kind,item)) },enabled=!busy && active==null) {
                                Text(materialTypes[item.text("kind")] ?: "Тип материала")
                            }
                            if (item.text("kind")=="note") field("noteStyle","Оформление",options=noteTypes)
                        }
                        ShareHint(if (children.isEmpty()) "Связей · "+record.links.size
                            else "Внутри · "+children.size+"    Связей · "+record.links.size)
                    }
                    if (!stackButtons) Box(Modifier.align(Alignment.Top)) { actions() }
                }
                if (stackButtons) actions()
                if (childHint && children.isNotEmpty()) ShareHint("Перед удалением перенесите вложенные места.")
            }
            HorizontalDivider(color=accent)
            Column(Modifier.fillMaxWidth().padding(inset),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                when (kind) {
                    StoryKind.Location -> {
                        field("description",requireNotNull(kind.textField("description")).label,5000,card=true)
                        if (children.isNotEmpty()) SectionHeading("Внутри",children.size)
                        for (child in children) LinkedRow(child,!busy && active==null) { link(child.ref) }
                    }
                    StoryKind.Npc -> {
                        field("description",requireNotNull(kind.textField("description")).label,5000,card=true)
                        ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised) {
                            Kicker("Бестиарий")
                            handbook("bestiaryItemId","Выбрать существо")
                        }
                    }
                    StoryKind.Quest -> questFields.forEach { (key,spec) -> field(key,spec.label,5000,card=true) }
                    StoryKind.Material -> {
                        if (item.text("kind")=="video") VideoPreview(item,!busy && active==null)
                        else Box(Modifier.fillMaxWidth().height(if (compact) 205.dp else 310.dp).clip(MaterialTheme.shapes.medium)) {
                            PresentationMaterial(item,.8f,0.dp,false)
                        }
                        if (item.text("kind") in setOf("note","text")) field("content","Содержание",20000,card=true)
                        if (item.text("kind") !in setOf("text","note") || item.text("caption").isNotBlank())
                            field("caption","Подпись",2000,card=true)
                    }
                    else -> Unit
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Связи  "+record.links.size,style=MaterialTheme.typography.titleSmall)
                    ShareIconButton({ relation=null;open("relations") },enabled=!busy && active==null) {
                        Icon(painterResource(Res.drawable.lucide_plus),"Добавить связь",tint=Share.colors.highlight)
                    }
                }
                for (type in worldKinds) {
                    val links=record.links.filter { it.first.kind==type }.sortedBy { all.index[it.first]?.name }
                    if (links.isEmpty()) continue
                    SectionHeading(worldTabs.getValue(type),links.size)
                    for ((target,note) in links) {
                        val row=all.index[target]
                        ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,padding=PaddingValues(10.dp)) {
                            if (row!=null) LinkedRow(row,!busy && active==null) { link(target) }
                            else ShareHint("Запись недоступна")
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(note.ifBlank { "Заметка к связи" },Modifier.weight(1f),fontSize=14.sp)
                                ShareIconButton({ relation=target;open("relations") },enabled=!busy && active==null) {
                                    Icon(painterResource(Res.drawable.lucide_pencil),"Изменить заметку",Modifier.size(16.dp))
                                }
                                ShareIconButton({ relation=target;open("unlink") },enabled=!busy && active==null) {
                                    Icon(painterResource(Res.drawable.lucide_trash),"Убрать связь",Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
                val usages=remember(all,record) { all.usages(record) }
                SectionHeading("На холстах сценариев",usages.size)
                if (usages.isEmpty()) ShareHint("Объект ещё не добавлен на холст сценария.")
                for (usage in usages) {
                    ShareTile(Modifier.fillMaxWidth(),onClick={ scene(usage.id) },enabled=active==null && !busy,
                        color=Share.colors.raised) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            val image=usage.scene.text("imageUrl")
                            if (image.isNotBlank()) Artwork(image,usage.scene.recordTitle(),Modifier.size(44.dp).clip(MaterialTheme.shapes.small))
                            else Icon(painterResource(Res.drawable.lucide_scroll_text),null,Modifier.size(24.dp),tint=accent)
                            Column(Modifier.weight(1f)) {
                                Text(usage.scene.recordTitle(),fontWeight=FontWeight.SemiBold)
                                if (usage.context.isNotEmpty()) ShareHint(usage.context)
                            }
                            ShareHint("Блоков · "+usage.blocks)
                            Icon(painterResource(Res.drawable.lucide_chevron_right),null,Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
    if (active in setOf("relations","unlink")) {
        var before by remember { mutableStateOf(record) }
        WorldRelationDialog(before.ref,before.value,all,relation,active=="unlink",action,
            review={ conflict -> before=before.copy(value=conflict.reviewedBase(before.value)) },
            close={ active=null }) { links ->
            save(before,buildJsonObject { put("relations",JsonArray(links)) })
        }
    }
}

@Composable
private fun LinkedRow(row:WorldRow,enabled:Boolean,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled=enabled,onClick=onClick).padding(5.dp),
        horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
        WorldRowLabel(row)
        Icon(painterResource(Res.drawable.lucide_chevron_right),null,Modifier.size(18.dp))
    }
}

@Composable
internal fun RowScope.WorldRowLabel(row:WorldRow,includeKind:Boolean=false) {
    RecordIcon(row,Modifier.size(40.dp))
    Column(Modifier.weight(1f)) {
        Text(row.name,fontWeight=FontWeight.Bold)
        val details=listOfNotNull(if (includeKind) worldTabs[row.ref.kind] else null,row.subtitle().takeIf(String::isNotBlank))
        if (details.isNotEmpty()) ShareHint(details.joinToString(" · "))
    }
}
