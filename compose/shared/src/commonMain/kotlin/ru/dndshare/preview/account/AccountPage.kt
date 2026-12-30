package ru.dndshare.preview.account

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*

@Composable
internal fun Password(value: String, label: String, change: (String) -> Unit) {
    ShareField(value, change, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation())
}

@Composable
internal fun AuthDialog(account: Account, nav: Navigation) {
    var login by remember { mutableStateOf("") }
    var password by remember(nav.register) { mutableStateOf("") }
    var confirm by remember(nav.register) { mutableStateOf("") }
    val action = rememberAction()
    val register = nav.register
    val ready = login.isNotBlank() && password.isNotEmpty() &&
        (!register || login.trim().codePointsCount() in 3..64 && password.codePointsCount() in 4..256 && password == confirm)
    FormDialog(
        onDismissRequest = { if (!action.busy) nav.cancelAuth() },
        title = { ShareHeading(if (register) "Регистрация" else "Вход в аккаунт") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (nav.renewingSession && !register)
                    ShareHint("Срок входа истёк. Войдите в тот же аккаунт, чтобы продолжить работу.")
                ShareField(login, { login = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Логин") })
                Password(password, "Пароль") { password = it }
                if (register) {
                    Password(confirm, "Повторите пароль") { confirm = it }
                    ShareHint(if (password != confirm && confirm.isNotEmpty()) "Пароли не совпадают" else "Логин от 3 до 64 символов, пароль от 4 до 256.")
                }
                Feedback(action)
                ShareTextButton({ action.error = null; nav.register = !register }, enabled = !action.busy) {
                    Text(if (register) "Уже есть аккаунт" else "Создать аккаунт")
                }
            }
        },
        confirmButton = {
            ShareButton({
                action.run {
                    account.authenticate(login, password, register)
                    nav.auth = false
                }
            }, enabled = ready, busy = action.busy) { Text(if (register) "Создать" else "Войти") }
        },
        dismissButton = { ShareTextButton({ nav.cancelAuth() }, enabled = !action.busy) { Text("Отмена") } },
    )
}

@Composable
internal fun EditionDialog(account: Account, sources: Request<List<GameSource>>) {
    val nav = LocalNav.current
    val selected = LocalEdition.current
    val revision = account.state.value.revision
    val action = rememberAction()
    ActionMenu(
        onDismissRequest = { nav.picker = false },
        title = { ShareHeading("Игровая система") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Feedback(action)
                Loaded(sources) { entries ->
                    entries.forEach { source ->
                        Text(source.name)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            source.versions.forEach { version ->
                                ShareChip(selected?.sourceVersionId == version.id, {
                                    action.run {
                                        account.choose(source.context(version), revision)
                                        nav.picker = false
                                        if (nav.current.startsWith("/handbook/")) nav.go("/handbook")
                                    }
                                }, enabled = !action.busy) { Text(version.version) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { ShareTextButton({ nav.picker = false }) { Text("Закрыть") } },
    )
}

@Composable
internal fun AccountPage(account: Account, state: AccountState, sources: List<GameSource>) {
    val nav = LocalNav.current
    val space = LocalSpace.current
    val action = rememberAction()
    var logout by remember { mutableStateOf(false) }
    var recovering by remember(space) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(1) }
    val name = state.user?.login.orEmpty().ifBlank { "Игрок" }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val compact = maxWidth <= 760.dp
        val inset = if (maxWidth <= 460.dp) 10.dp else if (compact) 14.dp else 24.dp
        Column(
            Modifier.widthIn(max = 980.dp).fillMaxHeight().verticalScroll(rememberScrollState()).imePadding()
                .padding(start = inset, end = inset, top = if (compact) 22.dp else 34.dp, bottom = if (compact && (LocalReviewCount.current ?: 0)>0) 100.dp else 42.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 13.dp else 18.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val shape = RoundedCornerShape(if (compact) 15.dp else 18.dp)
                val accent = Share.colors.accent
                Box(Modifier.size(if (compact) 52.dp else 62.dp).background(Share.colors.surface, shape)
                    .background(Brush.radialGradient(listOf(accent.copy(alpha = .38f), Color.Transparent), center = Offset.Zero), shape)
                    .border(1.dp, accent.copy(alpha = .48f), shape), contentAlignment = Alignment.Center) {
                    Display(name.take(1).uppercase(), if (compact) 25f else 30f)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Kicker("Аккаунт игрока")
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.displayLarge,
                        fontSize = if (compact) 27.sp else 38.sp, lineHeight = if (compact) 30.sp else 40.sp)
                    if (!compact) ShareHint("Безопасность, обучение и загруженные материалы.")
                }
                Box {
                    ShareIconButton({ menu = true }) {
                        Icon(painterResource(Res.drawable.lucide_ellipsis), "Действия аккаунта")
                    }
                    val context = LocalEdition.current?.caption() ?: "Выбрать систему"
                    ShareMenu(menu, { menu = false }) {
                        ShareMenuItem({ Text(context) }, { menu = false; nav.picker = true })
                        if (space.recovery.supported) ShareMenuItem({ Text("Перенос правок") }, { menu = false; recovering = true })
                        ShareMenuItem({ Text("Выйти из аккаунта") }, { menu = false; logout = true })
                    }
                }
            }
            Feedback(action)
            ShareTile(Modifier.fillMaxWidth().padding(top = 6.dp), padding = PaddingValues(if (compact) 8.dp else 12.dp)) {
                val icons = listOf(Res.drawable.lucide_book_open, Res.drawable.lucide_lock_keyhole, Res.drawable.lucide_save)
                ShareIconTabs(listOf("Обучение", "Пароль", if (compact) "Хранилище" else "Использование пространства"),
                    tab, { tab = it }, selectedLabelOnly = compact, distribute = compact) { index ->
                    Icon(painterResource(icons[index]), null, Modifier.size(21.dp))
                }
                Column(Modifier.fillMaxWidth().sharePageTransition(tab, tab).heightIn(min = if (compact) 360.dp else 430.dp)
                    .padding(horizontal = if (compact) 6.dp else 30.dp, vertical = if (compact) 22.dp else 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (tab) {
                        0 -> Guides(space.library, sources)
                        1 -> ChangePassword(account)
                        else -> StoragePanel(space.library, compact)
                    }
                }
            }
        }
    }
    if (recovering) RecoveryPanel(space.recovery) { recovering = false }
    if (logout) {
        val check = rememberRequest(account) { account.pendingTableCommands() }
        val pending = check.value.orEmpty()
        ShareDialog(
            onDismissRequest = { logout = false }, title = { ShareHeading("Выйти из аккаунта?") },
            text = { Loaded(check) {
                if (pending.isEmpty()) Text("При выходе удалятся локальные копии и черновики форм. Неотправленные правки листов и карт блокируют выход.")
                else Text("Действий в сессиях без подтверждения · " + pending.size +
                    ". Проверьте обмен и карты. При выходе клиент удалит эти запросы с устройства. Уже выполненные действия на сервере сохранятся.")
            } },
            confirmButton = {
                ShareButton({ action.run {
                    logout = false
                    account.logout(pending)
                } },
                    busy = action.busy,enabled = check.value != null,destructive = pending.isNotEmpty()) {
                    Text(if (pending.isEmpty()) "Выйти" else "Выйти без повтора")
                }
            },
            dismissButton = { ShareTextButton({ logout = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun ChangePassword(account: Account) {
    val action = rememberAction()
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var success by remember { mutableStateOf(false) }
    fun clear() { success = false; action.error = null }
    Column(Modifier.widthIn(max = 540.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            val shape = RoundedCornerShape(12.dp)
            Icon(painterResource(Res.drawable.lucide_shield_check), null, Modifier.size(42.dp)
                .background(Share.colors.selection, shape).border(1.dp, Share.colors.outline, shape).padding(10.dp),
                tint = Share.colors.highlight)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ShareHeading("Изменить пароль")
                ShareHint("На этом устройстве вы останетесь в аккаунте. На остальных потребуется войти заново.")
            }
        }
        AccountPassword(old, "Текущий пароль", !action.busy) { clear(); old = it }
        AccountPassword(new, "Новый пароль", !action.busy, "от 4 до 256 символов") { clear(); new = it }
        AccountPassword(confirmation, "Повторите новый пароль", !action.busy) { clear(); confirmation = it }
        Feedback(action)
        if (success) ShareHint("Пароль изменён")
        ShareButton({
            val invalid = passwordChangeError(old,new)
            when {
                invalid != null -> action.error = invalid
                new != confirmation -> action.error = "Новые пароли не совпадают"
                else -> action.run {
                    account.changePassword(old, new)
                    old = ""; new = ""; confirmation = ""; success = true
                }
            }
        }, enabled = old.isNotEmpty() && new.isNotEmpty() && confirmation.isNotEmpty(), busy = action.busy) {
            Icon(painterResource(Res.drawable.lucide_lock_keyhole), null, Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text("Изменить пароль")
        }
    }
}

@Composable
private fun AccountPassword(value: String, label: String, enabled: Boolean, hint: String? = null, change: (String) -> Unit) =
    ShareLabeledField(value, change, label, Modifier.fillMaxWidth(), hint = hint, enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation())
