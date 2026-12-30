package ru.dndshare.preview.creation

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal val LocalWizardScroll = staticCompositionLocalOf<ScrollState> { error("WizardFrame") }

internal typealias WizardStage = ShareWizardStep

internal fun wizardStages(ctx: CreationContext) = buildList {
    val draft = ctx.draft
    if (draft.template == "DND5") {
        add(WizardStage(0, "Версия", "D&D 5e · " + draft.version))
        add(WizardStage(1, if (draft.version == "2024") "Вид" else "Раса", ctx.item("race")?.name.orEmpty()))
        add(WizardStage(2, "Класс", listOfNotNull(ctx.item("charClass")?.name,
            ctx.item("subclass")?.name).joinToString(" · ")))
        add(WizardStage(3, "Предыстория", ctx.item("background")?.name.orEmpty()))
        add(WizardStage(4, "Характеристики", when (draft.method) {
            "point" -> "Покупка за очки"
            "roll" -> "Броски кубиков"
            else -> "Стандартный набор"
        }))
        if (draft.buyEquipment) add(WizardStage(6, "Магазин", "Позиций · " + draft.cart.size))
    }
    add(WizardStage(5, "Личность", draft.name))
}

@Composable
internal fun CreationBar(
    busy: Boolean, partial: (() -> Unit)? = null, reset: (() -> Unit)? = null, partialEnabled:Boolean=true,
) {
    val nav = LocalNav.current
    Row(Modifier.fillMaxWidth().background(Share.colors.header).heightIn(min = 72.dp)
        .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ShareIconButton(nav::back, enabled = !busy) {
            Icon(painterResource(Res.drawable.lucide_x), "Закрыть")
        }
        if (LocalWindow.current == ShareWindow.Desktop) {
            Icon(painterResource(Res.drawable.lucide_wand_sparkles), null)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text("Создание персонажа", fontWeight = FontWeight.Bold,
                fontSize = if (LocalWindow.current == ShareWindow.Phone) 14.sp else 19.sp, lineHeight = 19.sp)
            LocalCreationInvitation.current?.let {
                Text("Вступит в «"+it.name+"»",color=Share.colors.highlight,fontSize=11.sp,lineHeight=14.sp,maxLines=2,
                    overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        if (partial != null) WizardAction("Неполный\nлист", Res.drawable.lucide_user_round, busy || !partialEnabled, partial)
        if (reset != null) WizardAction("Сбросить", Res.drawable.lucide_undo_2, busy, reset)
    }
    HorizontalDivider(color = Share.colors.border)
}

@Composable
private fun WizardAction(label: String, icon: DrawableResource, busy: Boolean, onClick: () -> Unit) {
    val tint=if (busy) Share.colors.muted else Share.colors.secondary
    Column(Modifier.widthIn(min = 56.dp).heightIn(min = 52.dp)
        .clickable(!busy, role = Role.Button, onClick = onClick).padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(painterResource(icon), null, Modifier.size(18.dp), tint = tint)
        Text(label, fontSize = 10.sp, lineHeight = 12.sp, color = tint,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
internal fun ColumnScope.WizardFrame(
    stages:List<WizardStage>,position:Int,busy:Boolean,issue:String?,open:(Int)->Unit,
    back:()->Unit,finish:()->Unit,signedIn:Boolean,preview:(()->Unit)?,
    cartCount:Int?,showCart:()->Unit,recover:(()->Unit)?,reachable:Int?=null,previewEnabled:Boolean=true,
    content:@Composable ColumnScope.()->Unit,
) {
    val last=position==stages.lastIndex
    val allowed=reachable ?: if (issue==null) position+1 else position
    ShareWizardFrame(stages,position,allowed,busy || recover!=null,open,footer={
        if (recover!=null) WizardRecovery(busy,recover)
        else ShareWizardActions(
            if (position==0) "Отмена" else "Назад",
            if (!last) "Далее" else if (signedIn) "Создать" else "Войти",
            busy,back,{ if (last) finish() else open(position+1) },issue,
            middle=when {
                cartCount!=null -> ({ CartButton(cartCount,showCart) })
                last && preview!=null -> ({
                    Spacer(Modifier.weight(1f))
                    ShareTextButton(preview,enabled=!busy && previewEnabled) { Text("Предпросмотр") }
                })
                else -> null
            },
        )
    }) { scroll ->
        CompositionLocalProvider(LocalWizardScroll provides scroll) {
            content()
            if (issue!=null && (cartCount!=null || last)) ShareHint(issue)
        }
    }
}
