package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.data.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun Sidebar(state: AccountState, expanded: Boolean, overlay: Boolean, toggle: () -> Unit,count: Int?,web:Boolean) {
    val nav = LocalNav.current
    val edition = LocalEdition.current
    val user = state.user
    val inbox = "Заявки"+(count?.let { " · $it" } ?: "")
    Column(
        Modifier.fillMaxSize().background(Share.colors.background).padding(horizontal=8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (expanded) {
            Row(Modifier.fillMaxWidth().heightIn(min=64.dp), verticalAlignment = Alignment.CenterVertically) {
                ShareIconButton({ if (overlay) toggle(); nav.go("/") }) {
                    Image(painterResource(Res.drawable.brand_mark), if (user == null) "Справочник" else "Персонажи",
                        Modifier.size(38.dp))
                }
                Text("DnD Share", Modifier.weight(1f).clickable { if(overlay)toggle();nav.go("/") }.padding(8.dp),
                    fontWeight=FontWeight.Bold,color=Share.colors.highlight,fontSize=15.sp)
                if (overlay) ShareIconButton(toggle,Modifier.shareDrawerToggle()) {
                    Icon(painterResource(Res.drawable.lucide_x),"Закрыть меню")
                }
            }
        } else ShareIconButton(toggle) {
            Icon(painterResource(Res.drawable.lucide_panel_left_open), "Раскрыть панель")
        }
        HorizontalDivider(color=Share.colors.border)
        @Composable fun entry(title: String, icon: org.jetbrains.compose.resources.DrawableResource, path: String, run: () -> Unit = { nav.go(path) }) {
            val action = { if (overlay) toggle(); run() }
            val active = when (path) {
                "" -> false
                "/chars" -> nav.current.startsWith("/char/") || nav.current.startsWith("/chars")
                "/admin" -> nav.current.startsWith("/admin") && !nav.current.contains("error-reports")
                else -> nav.current.startsWith(path)
            }
            val tint = if (active) Share.colors.highlight else Share.colors.secondary
            if (expanded) {
                ShareMenuItem(modifier=Modifier.fillMaxWidth().background(
                    if(active) Share.colors.selection else Color.Transparent,MaterialTheme.shapes.medium),
                    text={ Text(title,color=if(active)Share.colors.text else tint,fontSize=14.sp,
                        fontWeight=if(active)FontWeight.Bold else FontWeight.Normal) },
                    leadingIcon={ Icon(painterResource(icon),null,Modifier.size(20.dp),tint=tint) },onClick=action)
            } else ShareIconButton(action) { Icon(painterResource(icon), title, tint = tint) }
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            if (expanded) Row(Modifier.fillMaxWidth().padding(vertical=10.dp).heightIn(min=38.dp)
                .background(Share.colors.raised,MaterialTheme.shapes.small)
                .clickable(onClickLabel="Поиск по справочнику") { if (overlay) toggle();nav.search=true }
                .padding(horizontal=9.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Icon(painterResource(Res.drawable.lucide_search),null,Modifier.size(15.dp),tint=Share.colors.secondary)
                Text("Поиск по справочнику",fontSize=12.sp,color=Share.colors.secondary)
            } else entry("Поиск",Res.drawable.lucide_search,"/search") { nav.search=true }
            entry(edition?.caption() ?: "Выбрать систему", Res.drawable.lucide_dices, "") { nav.picker = true }
            HorizontalDivider(color = Share.colors.border)
            entry("Справочник", Res.drawable.lucide_book_open, "/handbook")
            if (expanded) SidebarLabel("Для игрока")
            entry("Правила игрока", Res.drawable.lucide_book_open_check, "/rules")
            if (user != null) entry("Персонажи", Res.drawable.lucide_users, "/chars")
            else entry("Создать персонажа", Res.drawable.lucide_wand_sparkles, "/chars/new")
            if (user != null) {
                if (expanded) SidebarLabel("Для мастера")
                entry("Сессии", Res.drawable.lucide_scroll_text, "/sessions")
                entry("Карты", Res.drawable.lucide_map, "/maps")
                entry("Музыка", Res.drawable.lucide_list, "/music")
                if (state.reviewer) {
                    if (expanded) SidebarLabel("Служебное")
                    if (state.admin) entry("Админка", Res.drawable.lucide_shield_check, "/admin")
                    if (!state.admin) {
                        entry(inbox, Res.drawable.lucide_list_filter,
                            "/admin?tab=error-reports")
                    }
                }
            }
            val legacy = if (web) nav.legacyPage?.invoke(legacyRoute(nav.current,nav.collectionTitle?.id)) else null
            if (!legacy.isNullOrEmpty()) {
                val browser=androidx.compose.ui.platform.LocalUriHandler.current
                entry("Старая версия",Res.drawable.lucide_globe,"") { browser.openUri(legacy) }
            }
            entry("Сообщить об ошибке", Res.drawable.lucide_info, "") { nav.report = true }
        }
        if (expanded && !overlay) {
            HorizontalDivider(color=Share.colors.border)
            entry("Свернуть панель",Res.drawable.lucide_panel_left_close,"",toggle)
        }
        HorizontalDivider(color = Share.colors.border)
        if (user != null && expanded) {
            var menu by remember { mutableStateOf(false) }
            Box {
                Row(Modifier.fillMaxWidth().heightIn(min=58.dp).clickable { menu=true }.padding(horizontal=6.dp),
                    horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).background(Share.colors.accent,CircleShape),contentAlignment=Alignment.Center) {
                        Text(user.login.take(1).uppercase(),fontWeight=FontWeight.Bold)
                    }
                    Text(user.login,Modifier.weight(1f),maxLines=1)
                    Icon(painterResource(Res.drawable.lucide_chevron_right),null,Modifier.size(18.dp))
                }
                ShareMenu(menu,{menu=false}) {
                    ShareMenuItem({ Text("Аккаунт") },{menu=false;if(overlay)toggle();nav.go("/account")})
                    if (state.admin) ShareMenuItem({ Text(inbox) },{
                        menu=false;if(overlay)toggle();nav.go("/admin?tab=error-reports")
                    })
                    ShareMenuItem({ Text("О приложении") },{menu=false;if(overlay)toggle();nav.settings=true})
                }
            }
        } else if (user != null) entry(user.login, Res.drawable.lucide_user_round, "/account")
        else {
            entry("О приложении", Res.drawable.lucide_settings, "") { nav.settings = true }
            entry("Войти", Res.drawable.lucide_user_round, "") { nav.login() }
            if (expanded) entry("Регистрация", Res.drawable.lucide_plus, "") { nav.login(true) }
        }
    }
}

@Composable
private fun SidebarLabel(label: String) {
    Text(label.uppercase(), Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelSmall, color = Share.colors.muted, fontWeight = FontWeight.Bold)
}
