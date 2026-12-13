package ru.dndshare.preview.account

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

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
        (!register || login.trim().length in 3..64 && password.length in 4..256 && password == confirm)
    ShareDialog(
        onDismissRequest = { if (!action.busy) nav.auth = false },
        title = { ShareHeading(if (register) "Регистрация" else "Вход в аккаунт") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ShareField(login, { login = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Логин") })
                Password(password, "Пароль") { password = it }
                if (register) {
                    Password(confirm, "Повторите пароль") { confirm = it }
                    ShareHint(if (password != confirm && confirm.isNotEmpty()) "Пароли не совпадают" else "Логин от 3 символов, пароль от 4.")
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
        dismissButton = { ShareTextButton({ nav.auth = false }, enabled = !action.busy) { Text("Отмена") } },
    )
}

@Composable
internal fun EditionDialog(account: Account, sources: Request<List<GameSource>>) {
    val nav = LocalNav.current
    val selected = LocalEdition.current
    val action = rememberAction()
    ShareDialog(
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
                                        account.choose(source.context(version))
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
internal fun AccountPage(account: Account, state: AccountState) {
    val nav = LocalNav.current
    val space = LocalSpace.current
    val storage = rememberRequest(space) { space.services.storage() }
    val action = rememberAction()
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var logout by remember { mutableStateOf(false) }
    Page {
        ShareHeading(state.user?.login.orEmpty())
        ShareValueRow("Система", LocalEdition.current?.caption().orEmpty(), filled = true, onClick = { nav.picker = true })
        Loaded(storage) { data ->
            ShareTile(Modifier.fillMaxWidth()) {
                Text("Хранилище")
                ShareHint(data.text("fileCount") + " файлов · " + ((data.text("usedBytes").toLongOrNull() ?: 0) / 1024) + " КБ")
            }
        }
        ShareTile(Modifier.fillMaxWidth()) {
            Text("Сменить пароль")
            Password(old, "Текущий пароль") { old = it }
            Password(new, "Новый пароль") { new = it }
            Password(repeat, "Повторите новый пароль") { repeat = it }
            ShareButton({
                action.run {
                    account.changePassword(old, new)
                    old = ""; new = ""; repeat = ""; notice = "Пароль изменён."
                }
            }, enabled = old.isNotBlank() && new.length >= 4 && new == repeat, busy = action.busy) { Text("Сохранить") }
        }
        if (notice.isNotEmpty()) Text(notice)
        Feedback(action)
        ShareSecondaryButton({ logout = true }) { Text("Выйти из аккаунта") }
    }
    if (logout) ShareDialog(
        onDismissRequest = { logout = false }, title = { ShareHeading("Выйти из аккаунта?") },
        text = { Text("Локальная копия данных будет очищена. При наличии неотправленных правок выход будет остановлен.") },
        confirmButton = {
            ShareButton({ action.run { logout = false; account.logout(); nav.go("/") } }, busy = action.busy) { Text("Выйти") }
        },
        dismissButton = { ShareTextButton({ logout = false }) { Text("Отмена") } },
    )
}
