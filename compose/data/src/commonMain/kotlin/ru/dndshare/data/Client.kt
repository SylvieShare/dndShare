package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import ru.dndshare.client.model.*

class Client(
    private val transport: Transport, private val storage: LocalStore, private val events: EventStream? = null,
    private val photos: PhotoUpload? = null, private val prior: PriorStorage? = null,
) {
    private val archive = (prior as? PriorMigrationSource)?.let { source ->
        storage.draftVault?.let { PriorArchive(source,storage,it) }
    }
    val account = Account(transport, storage, archive)
    val publicScreens = PublicScreens(transport,events)
    val mapQuality=MapQuality(storage,(prior as? PriorPreferenceStorage)?.preferences?.forceLod==true)
    fun bindUploads(picker:UploadPicker?,state:AccountState):UploadPicker? {
        if (picker==null || state.user==null || state.offline) return null
        val revision=state.revision
        return UploadPicker { kind ->
            suspend fun active() {
                account.verifyOwner(revision,state.user.id)
                if (account.state.value.revision!=revision) throw CancellationException("Сменился аккаунт")
            }
            active()
            val result=picker.upload(kind)
            active()
            if (result.status==401) account.rejected(revision)
            result
        }
    }

    fun workspace(state: AccountState): Workspace {
        val revision = state.revision
        fun checkActive() {
            if (account.state.value.revision != revision) throw CancellationException("Сменился аккаунт")
        }
        val bound = Transport { path, method, body ->
            checkActive()
            state.user?.let { account.verifyOwner(revision,it.id) }
            // The profile on disk authorizes local reads, not a request under an unverified
            // browser cookie. Only Account.restore uses the unbound transport to reconnect.
            if (state.offline || account.state.value.offline) return@Transport Response(0)
            val response = transport.exchange(path, method, body)
            checkActive()
            state.user?.let { account.verifyOwner(revision,it.id) }
            val panel = path.startsWith("/api/admin-panel/") || path.startsWith("/api/error-report-review/")
            if (state.user != null && panel) {
                val denied = response.status in setOf(401,403)
                val ownRoles = path.startsWith("/api/admin-panel/users/${state.user.id}/roles") &&
                    method in setOf("POST","DELETE") && response.status in 200..299
                if (denied || ownRoles) {
                    account.refreshRoles(revision,denied)
                    checkActive()
                    if (denied) return@Transport Response(403)
                }
            }
            if (response.status == 401 && state.user != null) {
                // Older sheet and session handlers also use 401 for a revoked role.
                // Do not invalidate an authenticated player's local workspace in that case.
                if (path.startsWith("/api/char/") || path.startsWith("/api/sessions/")) {
                    val identity = try { transport.get<AuthReply>("/user/checkAuth") }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { null }
                    checkActive()
                    if (identity?.auth == true && identity.user?.id == state.user.id) return@Transport Response(403)
                }
                account.rejected(revision)
            }
            response
        }
        val accountPrefix = state.user?.let { "account:${it.id}:" } ?: "guest:"
        val local = object : LocalStore {
            override suspend fun read(key: String): String? {
                checkActive()
                val owner=state.user?.id
                val name=accountPrefix+key
                if (owner==null) return storage.read(name).also { checkActive() }
                val record=if (storage is ProfileReader) storage.readWithProfile(name)
                    else ProfileRead(storage.read(name),storage.read("profile"))
                account.verifySnapshot(revision,owner,record.profile)
                return record.value.also { checkActive() }
            }
            override suspend fun replace(key: String, expected: String?, value: String?): Boolean {
                checkActive()
                return account.writeFor(revision) { profile ->
                    val name=accountPrefix+key
                    if (profile==null) storage.replace(name,expected,value)
                    else storage.replacePair(LocalChange(name,expected,value),LocalChange("profile",profile,profile))
                }
            }
            override suspend fun replacePair(first: LocalChange, second: LocalChange, checks: Map<String,String?>): Boolean {
                checkActive()
                fun owned(change: LocalChange) = change.copy(key = accountPrefix + change.key)
                return account.writeFor(revision) { profile ->
                    val guards=checks.mapKeys { accountPrefix+it.key }
                    storage.replacePair(owned(first),owned(second),if (profile==null) guards else guards+("profile" to profile))
                }
            }
            override suspend fun clear(prefix: String, retention: DraftRetention?) {
                require(retention == null)
                checkActive()
                account.writeFor(revision) { storage.clear(accountPrefix + prefix) }
            }
        }
        val upload = if (photos != null && state.user != null && !state.offline) PhotoUpload { png, target ->
            checkActive()
            account.verifyOwner(revision,state.user.id)
            val response = photos.post(png, target)
            account.verifyOwner(revision,state.user.id)
            checkActive()
            if (response.status == 401) account.rejected(revision)
            response
        } else null
        val user = if (state.offline) state.user?.copy(roles=emptyList()) else state.user
        val reader = if (user == null || state.offline || state.checking) null else archive?.Reader(user.id) {
            val current = account.state.value
            if (current.user?.id != user.id || current.offline || current.checking) throw CancellationException("Сменился аккаунт")
            account.verifyOwner(revision,user.id)
        }
        return Workspace(bound, local, account, user, events.takeUnless { state.offline }, upload,prior,mapQuality,reader,
            storage.draftVault,publicScreens)
    }
}

class Workspace internal constructor(
    private val network: Transport,
    private val local: LocalStore,
    private val account: Account,
    val user: User?, events: EventStream?, upload: PhotoUpload?, prior: PriorStorage? = null,
    val mapQuality:MapQuality=MapQuality(local),
    archived: PriorArchive.Reader? = null, recoveryVault: DraftVault? = null,
    screens: PublicScreens = PublicScreens(network,events),
) {
    val priorPreferences = (prior as? PriorPreferenceStorage)?.preferences
    val formDrafts = FormDrafts(local,user?.id)
    val recovery = Recovery(archived ?: prior,user?.id,network,local,recoveryVault)
    val priorWizards = PriorWizards(archived ?: (prior as? PriorWizardStorage),user?.id)
    val artwork = ArtworkCache(if (user == null) null else local)
    val photos = Photos(upload)
    val catalogue = Catalogue(network, local)
    val sheetLibraries=SheetLibraries(catalogue,local,user)
    val catalogueEdits = CatalogueEdits(network,catalogue,user,photos)
    private val reconnect=ReconnectSchedule()
    val characters = Characters(network, local, account, photos, onQueued=reconnect::queued)
    val snapshots = SheetSnapshots(network, local, user?.id, characters, prior as? PriorSheetStorage)
    val applications = SheetApplications(network,local,characters)
    val redRolls = RemoteRolls(network,local,characters,red = true)
    val formulaEvents=FormulaEvents(network,local)
    val d20Rolls = RemoteRolls(network,local,characters,red = false)
    val sessions = Sessions(network, events, formDrafts, screens)
    val invitations = Invitations(sessions,characters)
    private val priorSession = if (prior is PriorSessionStorage && user!=null) PriorSession(prior,user.id) else null
    val worldPositions = WorldPositions(local,priorSession)
    val storyBoards = StoryBoards(local,priorSession)
    val timerPositions = TimerPositions(local,priorSession)
    val encounters = Encounters(network, local)
    val experience = RosterExperience(network, local, user)
    val impacts = EncounterImpacts(network, local, user, encounters)
    val challenges = EncounterChallenges(network, local, user, encounters)
    val sequences = SequenceCommands(network,local,user,encounters)
    val chronicle = ChronicleCommands(network,local,user,encounters,catalogue)
    val exchange = SessionExchange(network, local, characters)
    val maps = Maps(network, local, onQueued=reconnect::queued)
    val modelEditor = ModelCatalogue(network,local,user)
    val campaignMaps = CampaignMaps(network, local)
    val journal = Journal(network)
    val schedule = Schedule(network,local,priorSession)
    val library = AccountLibrary(network)
    val administration = Administration(network,user)
    val reporter = IssueReporter(network)
    val music = Music(network,screens)
    /** The caller owns the foreground lifetime. Only revalidate the session, never send a draft here. */
    suspend fun offlineChecks(state:AccountState,check:()->Unit) {
        if (!state.offline || state.checking) return
        val fast=state.connectionLost && user!=null && user.id==state.user?.id
        reconnect.run(fast,{ characters.hasIndexedDrafts() || maps.hasIndexedDrafts() },check)
    }

    suspend fun cachedSources(): List<GameSource> = local.record<SourcesReply>("sources")?.sources.orEmpty()
    suspend fun sources(): List<GameSource> {
        val result = network.get<SourcesReply>("/sources")
        local.cacheResponse("sources", result)
        return result.sources
    }
}
