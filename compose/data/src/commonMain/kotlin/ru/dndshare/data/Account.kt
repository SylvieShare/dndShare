package ru.dndshare.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import kotlin.time.Clock

@Serializable
data class Profile(val user: User, val expires: Long)

data class AccountState(
    val user: User? = null,
    val checking: Boolean = true,
    val offline: Boolean = false,
    val edition: GameContext? = user?.gameContext?.takeIf { it.sourceVersionId > 0 },
    val revision: Int = 0,
) {
    val admin get() = user?.roles?.contains("ADMIN") == true
}

class Account internal constructor(
    private val http: Transport,
    private val store: LocalStore,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val gate = Mutex()
    private val mutable = MutableStateFlow(AccountState())
    val state = mutable.asStateFlow()
    private val current get() = mutable.value

    suspend fun restore() = gate.withLock {
        val profile = try { store.record<Profile>("profile") } catch (error: Exception) {
            error.explanation()
            mutable.value = current.copy(checking = false, offline = true)
            throw Problem(0, "Не удалось прочитать локальный профиль.")
        }
        val visitor = store.record<GameContext>("guest:edition")
        if (profile != null && profile.expires > now()) {
            if (current.user?.id != profile.user.id) {
                mutable.value = AccountState(profile.user, checking = true, offline = true, revision = current.revision + 1)
            }
        } else if (profile != null || current.user != null) {
            mutable.value = AccountState(checking = true, edition = visitor, revision = current.revision + 1)
            if (profile != null) clearProfile(profile.user.id)
        }
        try {
            val reply = http.get<AuthReply>("/user/checkAuth")
            if (reply.auth && reply.user != null) {
                val user = requireNotNull(reply.user)
                if (profile != null && user.id != profile.user.id) clearProfile(profile.user.id)
                accept(user, profile?.takeIf { it.user.id == user.id && it.expires > now() }?.expires)
            } else {
                if (profile != null) clearProfile(profile.user.id)
                val switched = current.user != null
                mutable.value = AccountState(checking = false, edition = visitor,
                    revision = if (switched) current.revision + 1 else current.revision)
            }
        } catch (error: Exception) {
            error.explanation()
            mutable.value = current.copy(checking = false, offline = true, edition = current.edition ?: visitor)
        }
    }

    private suspend fun accept(user: User, expires: Long? = null) {
        val until = expires ?: (now() + 30L * 86400000L)
        store.cache("profile", Profile(user, until))
        val same = current.user == user
        mutable.value = AccountState(user, checking = false, revision = if (same) current.revision else current.revision + 1)
    }

    suspend fun receiveWizard(guest: GuestWizard, owner: Long, conflict: WizardConflict? = null): WizardConflict? =
        gate.withLock {
            if (current.user?.id != owner || current.revision != guest.revision + 1)
                throw Problem(409, "Аккаунт изменился. Откройте черновик заново.")
            store.receiveWizard(guest, owner, conflict)
        }

    suspend fun authenticate(login: String, password: String, registration: Boolean) = gate.withLock {
        if (current.user != null) throw Problem(409, "Сначала выйдите из текущего аккаунта.")
        val body = buildJsonObject { put("login", login.trim()); put("password", password) }
        val reply = if (registration) {
            try {
                http.call("/user/registration", "POST", body)
            } catch (error: Problem) {
                if (error.status == 409) throw Problem(409, "Этот логин уже занят.")
                throw error
            }
            http.get<AuthReply>("/user/checkAuth")
        } else WireJson.decodeFromString<AuthReply>(http.call("/user/auth", "POST", body))
        if (!reply.auth) throw Problem(401, "Неверный логин или пароль.")
        accept(requireNotNull(reply.user))
    }

    suspend fun changePassword(old: String, new: String) = gate.withLock {
        val user = current.user ?: throw Problem(401, "Войдите в аккаунт.")
        http.call("/account/password", "PUT", buildJsonObject {
            put("currentPassword", old)
            put("newPassword", new)
        })
        accept(user)
    }

    suspend fun choose(context: GameContext) = gate.withLock {
        val user = current.user
        if (user == null) {
            store.cache("guest:edition", context)
            mutable.value = current.copy(edition = context)
        } else {
            val reply = http.json("/account/game-context", "PUT", buildJsonObject {
                put("sourceVersionId", context.sourceVersionId)
            })
            val next = WireJson.decodeFromJsonElement<GameContext>(reply.getValue("gameContext"))
            val updated = user.copy(gameContext = next)
            store.record<Profile>("profile")?.takeIf { it.user.id == user.id }?.let {
                store.cache("profile", it.copy(user = updated))
            }
            mutable.value = current.copy(user = updated, edition = next, offline = false)
        }
    }

    internal fun charactersChanged(present: Boolean) {
        mutable.update { it.copy(user = it.user?.copy(hasCharacters = present)) }
    }

    private suspend fun clearProfile(id: Long) {
        store.clear("account:$id:")
        val saved = store.read("profile")
        if (saved != null && WireJson.decodeFromString<Profile>(saved).user.id == id) {
            store.commit("profile", saved, null)
        }
    }

    /** The warning is invalidated if a new unconfirmed command arrives before logout. */
    suspend fun pendingTableCommands(): Set<String> {
        val user = current.user ?: return emptySet()
        val prefix = "account:${user.id}:"
        val keys = store.record<Set<String>>(prefix + "table-requests").orEmpty()
        return keys.mapNotNullTo(mutableSetOf()) { key ->
            val raw = store.read(prefix + key) ?: return@mapNotNullTo null
            val data = WireJson.parseToJsonElement(raw).jsonObject
            when {
                key.startsWith("chronicle:") -> data.text("id")
                key.startsWith("table-maps:") -> data.getValue("packet").jsonObject.text("mutationId")
                key.startsWith("exchange:") || key.startsWith("formula:") || key.startsWith("sequence:") -> data.getValue("body").jsonObject.text("clientActionId")
                else -> null
            }
        }
    }

    suspend fun logout(discardCommands: Set<String> = emptySet()) = gate.withLock {
        val user = current.user ?: return@withLock
        val prefix = "account:${user.id}:"
        val pending = store.record<Set<String>>(prefix + "pending").orEmpty()
        if (pending.any { store.record<SavedSheet>(prefix + "sheet:$it")?.pending == true }) {
            throw Problem(409, "Есть неотправленные правки. Синхронизируйте листы перед выходом.")
        }
        val maps = store.record<Set<String>>(prefix + "map-drafts").orEmpty()
        if (maps.any { store.record<SavedMap>(prefix + "map:$it")?.dirty == true }) {
            throw Problem(409, "На устройстве есть черновики карт. Сохраните их или отмените изменения перед выходом.")
        }
        val scenes = store.record<Set<String>>(prefix + "combat-requests").orEmpty()
        if (scenes.any { store.read(prefix + "encounter:$it") != null }) {
            throw Problem(409, "Не подтверждено изменение боя. Проверьте сессию перед выходом.")
        }
        val rolls = store.record<Set<String>>(prefix + "red-requests").orEmpty()
        if (rolls.any { store.read(prefix + "red-roll:$it") != null }) {
            throw Problem(409, "Откройте лист RED и получите результат неподтверждённого броска перед выходом.")
        }
        val d20 = store.record<Set<String>>(prefix + "d20-requests").orEmpty()
        if (d20.any { store.read(prefix + "d20-roll:$it") != null }) {
            throw Problem(409, "Откройте лист D&D и получите результат неподтверждённого броска перед выходом.")
        }
        val casting = store.record<Set<String>>(prefix + "spell-requests").orEmpty()
        if (casting.any { store.read(prefix + "spell-action:$it") != null }) {
            throw Problem(409, "Откройте лист D&D и получите результат применения предмета или заклинания перед выходом.")
        }
        if (!discardCommands.containsAll(pendingTableCommands()))
            throw Problem(409,"Не подтверждены действия в сессии. Проверьте отправку перед выходом.")
        http.call("/user/logout", "POST")
        invalidate(user)
    }

    private suspend fun invalidate(user: User) {
        mutable.value = AccountState(checking = false, revision = current.revision + 1)
        clearProfile(user.id)
        mutable.value = current.copy(edition = store.record("guest:edition"))
    }

    internal suspend fun rejected(revision: Int) = gate.withLock {
        val user = current.user
        if (current.revision == revision && user != null) invalidate(user)
    }
}
