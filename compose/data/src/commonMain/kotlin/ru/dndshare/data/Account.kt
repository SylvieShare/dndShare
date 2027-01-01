package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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
    val expired: Boolean = false,
    val edition: GameContext? = user?.gameContext?.takeIf { it.sourceVersionId > 0 },
    val revision: Int = 0,
    val connectionLost: Boolean = false,
    val priorBackupFailed: Boolean = false,
) {
    val admin get() = !offline && user?.roles?.contains("ADMIN") == true
    val reviewer get() = !offline && (admin || user?.roles?.contains("ERROR_REPORT_REVIEWER") == true)
}

class Account internal constructor(
    private val http: Transport,
    private val store: LocalStore,
    private val archive: PriorArchive? = null,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    internal val sheetDeliveries = SheetDeliveries()
    private val gate = Mutex()
    private val roleChecks = Mutex()
    private val editionChanges = Mutex()
    private val mutable = MutableStateFlow(AccountState())
    val state = mutable.asStateFlow()
    private val current get() = mutable.value

    suspend fun restore() = gate.withLock {
        val profile = try { store.record<Profile>("profile") } catch (error: Exception) {
            error.explanation()
            mutable.value = current.copy(checking = false, offline = true, connectionLost = false)
            throw Problem(0, "Не удалось прочитать локальный профиль.")
        }
        val visitor = store.record<GameContext>("guest:edition")
        val usable = profile?.takeIf { it.expires > now() }
        suspend fun detach(includeProfile:Boolean=true,checking:Boolean=false) {
            val old = current.user?.id
            mutable.value = AccountState(checking = checking, edition = visitor,
                revision = current.revision + if (old == null) 0 else 1)
            for (id in listOfNotNull(old,profile?.user?.id?.takeIf { includeProfile }).distinct()) clearProfile(id)
        }
        // Never paint a previous account or start its outbox while checkAuth is unresolved.
        if (profile != usable || current.user?.id != null && current.user?.id != usable?.user?.id) {
            detach(includeProfile=usable==null,checking=true)
        }
        val expected=store.read("profile")
        val beforeCheck=expected?.let { WireJson.decodeFromString<Profile>(it) }
        suspend fun useConcurrentStartup(raw: String?, confirmed: User?): Boolean {
            if (expected != null || raw == null || confirmed == null) return false
            val saved = WireJson.decodeFromString<Profile>(raw)
            return saved.user.id == confirmed.id && saved.expires > now() &&
                saved.user.roles.toSet() == confirmed.roles.toSet() && publishProfile(saved, raw)
        }
        // Another window can sign in or out while the network request is in flight.
        suspend fun superseded(confirmed:User?=null):Boolean {
            val raw = store.read("profile")
            if (useConcurrentStartup(raw, confirmed)) return true
            val latest = raw?.let { WireJson.decodeFromString<Profile>(it) }
            if (latest?.user?.id==beforeCheck?.user?.id) {
                if (latest == null || latest == beforeCheck) return false
                // Another tab changed permissions, edition or session while startup was pending.
                if (confirmed?.id==latest.user.id && latest.expires>now()) {
                    val safe=latest.user.copy(roles=latest.user.roles.intersect(confirmed.roles.toSet()).toList())
                    mutable.value=AccountState(safe,checking=false,revision=current.revision+1)
                    return true
                }
            }
            mutable.value=AccountState(checking=false,edition=visitor,revision=current.revision+1)
            return true
        }
        val reply = try {
            http.get<AuthReply>("/user/checkAuth")
        } catch (error: Exception) {
            error.explanation()
            if (superseded()) return@withLock
            if (error is Problem && error.status in setOf(401,403)) {
                detach()
                return@withLock
            }
            val transient=error is Problem && (error.status in setOf(0,408,429) || error.status in 500..599)
            if (!transient) {
                mutable.value=AccountState(checking=false,edition=visitor,revision=current.revision+1)
                throw error
            }
            val cached = usable?.takeIf { it.expires > now() && store.record<Profile>("profile")==it }
            if (cached == null && current.user != null) detach()
            mutable.value = AccountState(cached?.user, checking = false, offline = true, connectionLost = error.status == 0,
                edition = cached?.user?.gameContext?.takeIf { it.sourceVersionId>0 } ?: visitor,
                revision = current.revision + if (current.user == cached?.user) 0 else 1)
            return@withLock
        }
        val user = reply.user?.takeIf { reply.auth }
        if (superseded(user)) return@withLock
        if (user == null) {
            detach()
        } else {
            val previous=beforeCheck?.user?.takeIf { it.id!=user.id }
            if (previous!=null) {
                // A verified account change must never briefly publish a signed-out UI.
                mutable.value=AccountState(checking=true,edition=visitor,revision=current.revision+1)
            }
            if (beforeCheck?.user?.id==user.id) clearLostForms(beforeCheck.user,user.roles)
            val until=beforeCheck?.takeIf { it.user.id==user.id && it.expires>now() }?.expires
            try {
                try {
                    accept(user,until,expected)
                } catch (conflict: ProfileChanged) {
                    if (expected != null || !useConcurrentStartup(store.read("profile"), user)) throw conflict
                }
            } catch (failure:Exception) {
                mutable.value=AccountState(checking=false,edition=visitor,revision=current.revision+1)
                throw failure
            }
            if (previous!=null) withContext(NonCancellable) { store.expireAccount(previous.id) }
        }
    }

    private suspend fun clearLostForms(user: User, roles: List<String>) {
        if ((user.roles-roles.toSet()).any { it in setOf("ADMIN","HANDBOOK_ADMIN") })
            store.clear("account:"+user.id+":form:admin:")
    }

    private suspend fun applyRoles(user: User, roles: List<String>) {
        if (user.roles.toSet()==roles.toSet()) return
        mutable.value=current.copy(user=user.copy(roles=roles),revision=current.revision+1)
        withContext(NonCancellable) { clearLostForms(user,roles) }
    }

    /** Check the session and roles without holding the local write lock during HTTP.
     * An admin endpoint can return 401 even when the session is still valid. */
    suspend fun refreshRoles(revision: Int, denied: Boolean = false) = roleChecks.withLock {
        val owner=current.user ?: return@withLock
        if (revision!=current.revision) return@withLock
        val before=store.record<Profile>("profile")
        if (before?.user?.id!=owner.id || before.expires<=now()) {
            rejected(revision, expired = before?.user?.id == owner.id)
            return@withLock
        }
        var revoked=false
        val identity=try {
            http.get<AuthReply>("/user/checkAuth")
        } catch (e: Exception) {
            e.explanation()
            revoked=e is Problem && e.status in setOf(401,403)
            if (!denied && !revoked) return@withLock
            null
        }
        gate.withLock commit@{
            if (current.revision!=revision) return@commit
            val user=current.user ?: return@commit
            val raw=store.read("profile") ?: return@commit
            val saved=WireJson.decodeFromString<Profile>(raw)
            // Password rotation replaces the session even when the owner and roles match.
            if (saved.user.id!=user.id || saved.expires!=before.expires) return@commit
            if (saved.user.roles.toSet()!=before.user.roles.toSet()) {
                applyRoles(user,saved.user.roles)
                return@commit
            }
            if (revoked || identity!=null && (!identity.auth || identity.user?.id!=user.id)) {
                invalidate(user)
                return@commit
            }
            val roles=identity?.user?.roles ?: user.roles.filterNot { it in setOf("ADMIN","ERROR_REPORT_REVIEWER") }
            if (saved.user.roles.toSet()!=roles.toSet()) {
                val next=saved.copy(user=saved.user.copy(roles=roles))
                if (!store.replace("profile",raw,WireJson.encodeToString(next))) return@commit
            }
            applyRoles(user,roles)
        }
    }

    // Local writes cannot finish after a logout cleanup in this client.
    internal suspend fun <T> writeFor(revision:Int, write:suspend (String?)->T):T = gate.withLock {
        if (current.revision!=revision) throw CancellationException("Сменился аккаунт")
        val id=current.user?.id
        val raw=if (id!=null) store.read("profile") else null
        if (id!=null) {
            val saved=raw?.let { WireJson.decodeFromString<Profile>(it) }
            if (saved?.user?.id!=id || saved.expires<=now()) throw CancellationException("Сменился аккаунт")
            applyRoles(requireNotNull(current.user),saved.user.roles)
            if (current.revision!=revision) throw CancellationException("Изменились права")
        }
        write(raw)
    }

    /** Browser profile-change notifications contain no account data. Check the actual store. */
    suspend fun checkLocalSession(revision:Int) {
        val user=current.user ?: return
        verifyOwner(revision,user.id)
    }

    internal suspend fun verifyOwner(revision:Int,id:Long) {
        verifySnapshot(revision,id,store.read("profile"))
    }

    internal suspend fun verifySnapshot(revision:Int,id:Long,raw:String?) {
        if (current.revision!=revision) throw CancellationException("Сменился аккаунт")
        val profile=try { raw?.let { WireJson.decodeFromString<Profile>(it) } }
        catch (_:IllegalArgumentException) {
            gate.withLock {
                if (current.revision==revision) mutable.value=AccountState(checking=false,revision=revision+1)
            }
            throw CancellationException("Не удалось подтвердить аккаунт")
        }
        if (profile?.user?.id!=id || profile.expires<=now()) {
            rejected(revision, expired = profile?.user?.id == id)
            throw CancellationException("Сменился аккаунт")
        }
        if (current.user?.roles?.toSet()!=profile.user.roles.toSet()) {
            gate.withLock {
                if (current.revision==revision) {
                    val latest=store.record<Profile>("profile")
                    if (latest?.user?.id==id) applyRoles(requireNotNull(current.user),latest.user.roles)
                }
            }
        }
        if (current.revision!=revision) throw CancellationException("Изменились права")
    }

    private suspend fun accept(user:User,expires:Long?,expected:String?) {
        val profile = Profile(user, expires ?: (now() + 30L * 86400000L))
        val raw = WireJson.encodeToString(profile)
        store.acceptProfile(user.id,expected,raw)
        if (!publishProfile(profile, raw)) throw ProfileChanged()
    }

    private suspend fun publishProfile(profile: Profile, raw: String): Boolean {
        val user = profile.user
        val failed = archive?.capture(user.id,raw) == false
        if (store.read("profile") != raw || profile.expires <= now()) return false
        val same = current.user == user
        mutable.value = AccountState(user, checking = false, revision = if (same) current.revision else current.revision + 1,
            priorBackupFailed = failed)
        return true
    }

    suspend fun receiveWizard(guest: GuestWizard, owner: Long, conflict: WizardConflict? = null): WizardConflict? =
        gate.withLock {
            if (current.user?.id != owner || current.revision != guest.revision + 1)
                throw Problem(409, "Аккаунт изменился. Откройте черновик заново.")
            store.receiveWizard(guest, owner, conflict)
        }

    suspend fun authenticate(login: String, password: String, registration: Boolean) = gate.withLock {
        if (current.user != null) throw Problem(409, "Сначала выйдите из текущего аккаунта.")
        if (registration && (login.trim().codePointsCount() !in 3..64 || password.codePointsCount() !in 4..256))
            throw Problem(400,"Логин должен содержать от 3 до 64 символов, пароль — от 4 до 256.")
        val expected = store.read("profile")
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
        accept(requireNotNull(reply.user),null,expected)
    }

    suspend fun changePassword(old: String, new: String) = gate.withLock {
        val user = current.user ?: throw Problem(401, "Войдите в аккаунт.")
        passwordChangeError(old,new)?.let { throw Problem(400,it) }
        val raw = store.read("profile")
        val profile = raw?.let { WireJson.decodeFromString<Profile>(it) }
        if (profile?.user?.id != user.id || profile.expires <= now())
            throw Problem(401,"Войдите в аккаунт заново.")
        try {
            http.call("/account/password", "PUT", buildJsonObject {
                put("currentPassword", old)
                put("newPassword", new)
            })
        } catch (error: Problem) {
            if (error.status == 400) throw Problem(400,"Текущий пароль указан неверно.")
            if (error.status == 401 && store.read("profile") == raw) invalidate(user)
            throw error
        }
        // Never install the old identity over a newer login from another tab.
        val until = maxOf(now() + 30L * 86400000L, profile.expires + 1)
        accept(profile.user, until, raw)
    }

    suspend fun inheritGuestEdition(context: GameContext, revision: Int) = gate.withLock {
        if (current.revision != revision || current.checking || current.user != null || current.edition != null) return@withLock
        val key = "guest:edition"
        if (store.replace(key,null,WireJson.encodeToString(context))) mutable.value = current.copy(edition = context)
        else mutable.value = current.copy(edition = store.record(key))
    }

    /** Serialize picker requests, but never block logout or revocation on the network.
     * Only the profile that started the request may receive its result. */
    suspend fun choose(context: GameContext, revision: Int = current.revision) = editionChanges.withLock {
        require(context.sourceVersionId > 0)
        val user = gate.withLock {
            if (current.revision != revision || current.checking) throw Problem(409,"Аккаунт изменился.")
            val owner = current.user
            if (owner == null) {
                store.cache("guest:edition", context)
                mutable.value = current.copy(edition = context)
            } else if (current.offline) throw Problem(0,"Сменить редакцию аккаунта можно после подключения к серверу.")
            owner
        } ?: return@withLock
        val expected = store.read("profile")
        verifySnapshot(revision,user.id,expected)
        val profile = WireJson.decodeFromString<Profile>(requireNotNull(expected))
        val reply = try {
            http.json("/account/game-context", "PUT", buildJsonObject {
                put("sourceVersionId", context.sourceVersionId)
            })
        } catch (problem: Problem) {
            if (problem.status == 401) gate.withLock {
                if (current.revision == revision) invalidate(user,expectedProfile=expected)
            }
            throw problem
        }
        val next = WireJson.decodeFromJsonElement<GameContext>(reply.getValue("gameContext"))
        if (next.sourceId != context.sourceId || next.sourceVersionId != context.sourceVersionId)
            throw Problem(409,"Сервер вернул другую редакцию. Обновите список игровых систем.")
        val committed = gate.withLock commit@{
            if (current.revision != revision || current.user?.id != user.id || current.offline ||
                profile.expires <= now()) return@commit false
            val updated = profile.copy(user = profile.user.copy(gameContext = next))
            if (!store.replace("profile",expected,WireJson.encodeToString(updated))) return@commit false
            mutable.update { it.copy(user = it.user?.copy(gameContext = next), edition = next) }
            true
        }
        if (!committed) {
            checkLocalSession(revision)
            gate.withLock {
                val latest = store.record<Profile>("profile")
                if (current.revision == revision && !current.offline &&
                    latest?.user?.id == user.id && latest.expires == profile.expires && latest.expires > now() &&
                    latest.user.roles.toSet() == current.user?.roles?.toSet() &&
                    latest.user.gameContext != profile.user.gameContext) {
                    val selected = latest.user.gameContext
                    mutable.update { it.copy(user = it.user?.copy(gameContext = selected), edition = selected) }
                    throw Problem(409,"В другом окне уже изменили редакцию. Показан сохранённый выбор.")
                }
            }
            throw Problem(409,"Профиль изменился. Обновите страницу или откройте приложение заново.")
        }
    }

    internal fun charactersChanged(present: Boolean) {
        mutable.update { it.copy(user = it.user?.copy(hasCharacters = present)) }
    }

    private suspend fun clearProfile(id: Long, discard: Boolean = false) = withContext(NonCancellable) {
        val saved = store.read("profile")
        if (saved != null && WireJson.decodeFromString<Profile>(saved).user.id == id) {
            store.commit("profile", saved, null)
        }
        if (discard && archive == null) store.clear("account:$id:")
        else store.expireAccount(id,receiptsOnly=discard)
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
                key.startsWith("chronicle:") || key.startsWith("challenge:") || key.startsWith("impact:") || key.startsWith("experience:") -> data.text("id")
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
        invalidate(user, discard = true)
    }

    private suspend fun invalidate(user: User, discard: Boolean = false, expired: Boolean = !discard,
                                   expectedProfile: String? = null) {
        if (expectedProfile != null && !store.replace("profile",expectedProfile,null)) return
        mutable.value = AccountState(checking = false, expired = expired, revision = current.revision + 1)
        if (expectedProfile == null) clearProfile(user.id, discard)
        else withContext(NonCancellable) { store.expireAccount(user.id) }
        mutable.value = current.copy(edition = store.record("guest:edition"))
    }

    internal suspend fun rejected(revision: Int, expired: Boolean = true) = gate.withLock {
        val user = current.user
        if (current.revision == revision && user != null) invalidate(user, expired = expired)
    }
}
