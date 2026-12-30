package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

/** Only the Vue browser bridge opts into preservation before a possible rollback.
 * A legacy identity is a hint, never permission to access another workspace. */
interface PriorMigrationSource : PriorStorage, PriorWizardStorage {
    suspend fun confirmedWizard(owner: Long, kind: PriorWizardKind): PriorRecord?
}

internal class PriorArchive(
    private val source: PriorMigrationSource,
    private val storage: LocalStore,
    private val vault: DraftVault,
) {
    private fun label(owner: Long) = "sealed-vue:v1:$owner"

    // A copy is only an offer. It does not enter the outbox or replace a wizard.
    // Couple publication to the exact authenticated profile, also across tabs.
    suspend fun capture(owner: Long, profile: String): Boolean = try {
        withTimeoutOrNull(5000) {
            val key = label(owner)
            repeat(3) {
                if (storage.read("profile") != profile) return@withTimeoutOrNull false
                if (save(owner,profile,key)) return@withTimeoutOrNull true
            }
            false
        } == true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private suspend fun save(owner:Long,profile:String,key:String):Boolean {
        val previous = storage.read(key)
        val drafts = PriorWizardKind.entries.mapNotNull { kind ->
            source.confirmedWizard(owner,kind)?.also { require(it.key == kind.storageKey) }
        }
        val queues = source.read(owner).filter { priorTarget(it.key,owner)?.type == PriorType.Character }
        // Locks belong to the running Vue tab, not to the archived bytes.
        // Recovery always acquires the original editor lock before sending.
        val fresh = (drafts + queues).associate { it.key to it.copy(active=false) }
        if (previous == null && fresh.isEmpty()) return true
        val old = decode(key,previous)
        val journals = queues.mapTo(mutableSetOf()) { priorJournalKey(it.key) }
        val candidates = old.filterKeys { priorJournalKey(it) !in journals } + fresh
        // Discard protected bytes once their exact import receipt is durable.
        // Never discard a later edit to the same slot.
        val root = "account:$owner:"
        val merged = candidates.filterValues { row ->
            if (priorTarget(row.key,owner)?.type == PriorType.Character) {
                storage.read(root+"recovery:completed:"+row.key) != "sha256:"+row.fingerprint
            } else {
                require(PriorWizardKind.entries.any { it.storageKey == row.key })
                vault.keys(root+"wizard-alternate:"+row.key+":").none {
                    storage.record<WizardShelf>(it)?.imported == row.fingerprint
                }
            }
        }
        if (old == merged) return storage.read(key) == previous
        require(merged.size <= 103 && merged.values.sumOf { it.value.encodeToByteArray().size.toLong() } <= 38L*1024*1024)
        val encrypted = if (merged.isEmpty()) null else vault.protect(key,Json.encodeToString(merged))
        return storage.replacePair(LocalChange(key,previous,encrypted),LocalChange("profile",profile,profile))
    }

    private suspend fun decode(label: String, raw: String?): Map<String,PriorRecord> =
        if (raw == null) emptyMap() else Json.decodeFromString(vault.recover(label,raw))

    /** Scope the fallback to one verified login. A stale UI and an offline
     * account cannot unlock it using only an old local profile. */
    inner class Reader(private val owner: Long, private val check: suspend () -> Unit) :
        PriorStorage, PriorWizardStorage {
        // A disappearing live record invalidates an open confirmation. The
        // archive can be offered again in a newly verified workspace.
        private val seenLive = mutableSetOf<String>()

        private suspend fun saved(): Map<String,PriorRecord> {
            check()
            val key = label(owner)
            return decode(key,storage.read(key)).also { check() }
        }

        override suspend fun wizard(owner: Long?, kind: PriorWizardKind): PriorRecord? {
            require(owner == this.owner)
            check()
            val live = source.confirmedWizard(this.owner,kind)
            if (live != null) seenLive += kind.storageKey
            val row = live ?: if (kind.storageKey in seenLive) null else saved()[kind.storageKey]
            check()
            return row
        }

        override suspend fun read(account: Long): List<PriorRecord> {
            require(account == owner)
            check()
            val live = source.read(account)
            live.mapTo(seenLive) { priorJournalKey(it.key) }
            val backup = saved().values.filter {
                priorTarget(it.key,owner)?.type == PriorType.Character && priorJournalKey(it.key) !in seenLive
            }
            check()
            return live + backup
        }

        override suspend fun reserve(key: String) = source.reserve(key)

        override suspend fun selected(account: Long, key: String): PriorRecord? {
            require(account == owner)
            check()
            val live = source.selected(account,key)
            if (live != null) seenLive += priorJournalKey(key)
            if (live != null || priorTarget(key,owner)?.type != PriorType.Character) {
                check()
                return live
            }
            // Do not resurrect the other representation when IDB and localStorage diverge.
            return read(account).singleOrNull { it.key == key }
        }
    }
}
