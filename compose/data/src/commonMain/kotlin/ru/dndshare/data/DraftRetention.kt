package ru.dndshare.data

import kotlinx.serialization.json.Json
import ru.dndshare.client.model.WireJson

/** Only a platform store can enumerate and protect records. Workspaces do not expose this port. */
interface DraftVault {
    suspend fun keys(prefix: String): List<String>
    suspend fun protect(label: String, data: String): String
    suspend fun recover(label: String, data: String): String
}

class DraftRetention internal constructor(val profile: String?)

private fun archive(owner: Long) = "sealed-work:v1:$owner"

private val queues = mapOf(
    "pending" to "sheet:", "map-drafts" to "map:", "combat-requests" to "encounter:",
    "red-requests" to "red-roll:", "d20-requests" to "d20-roll:", "spell-requests" to "spell-action:",
    "table-requests" to "",
)
private val tableKeys = listOf("chronicle:", "challenge:", "impact:", "experience:", "table-maps:", "exchange:", "formula:", "sequence:")

/** Archive only unconfirmed work after authorization ends. Restore original receipts on verified login.
 * Never retain role-bound forms, clean documents, lists, or a master sheet cache. */
internal suspend fun LocalStore.expireAccount(owner: Long, receiptsOnly: Boolean = false) {
    val profile = read("profile")
    if (profile != null && WireJson.decodeFromString<Profile>(profile).user.id == owner) return
    val root = "account:$owner:"
    val keep = mutableSetOf<String>()
    if (!receiptsOnly) for ((index, prefix) in queues) {
        val members = record<Set<String>>(root + index).orEmpty()
        for (id in members) {
            if (index == "table-requests" && tableKeys.none { id.startsWith(it) }) continue
            val key = root + prefix + id
            val active = when (index) {
                "pending" -> record<SavedSheet>(key)?.let { it.sheet.userId == owner && it.pending } == true
                "map-drafts" -> record<SavedMap>(key)?.let { it.editable && it.dirty && it.id == id } == true
                else -> read(key) != null
            }
            if (active) {
                keep += root + index
                keep += key
            }
        }
    }
    val drafts = setOf("wizard:", "red-wizard:", "wizard-alternate:", "form:item:", "form:word:", "form:personal:")
    val vault = draftVault
    if (vault != null) {
        val shelves = root+"wizard-alternate:"
        if (receiptsOnly) keep += vault.keys(shelves)
        else for (prefix in drafts) keep += vault.keys(root + prefix)
        // Preserve the receipt and the original mutation id across a profile
        // switch. A role-bound checkpoint must stay sealed until rights are verified.
        val attempt = root+"recovery:attempt:"
        val completed = root+"recovery:completed:"
        for (prefix in listOf(attempt,completed)) keep += vault.keys(prefix)
        val copies=root+"snapshot-copy:"
        if (!receiptsOnly) keep += vault.keys(copies)
        val rows = buildMap {
            for (key in keep) if (key.startsWith(root)) read(key)?.let {
                if (key.startsWith(attempt) || key.startsWith(completed)) {
                    val pending = key.startsWith(attempt)
                    val target = priorTarget(key.removePrefix(if (pending) attempt else completed),owner) ?: return@let
                    val protected = if (pending) it.startsWith(sealedPriorAttempt) else it.matches(Regex("sha256:[a-f0-9]{64}"))
                    if (target.personal || protected) put(key,it)
                } else if (receiptsOnly && key.startsWith(shelves)) {
                    // Explicit logout discards draft content, but not the import receipt.
                    val shelf = WireJson.decodeFromString<WizardShelf>(it)
                    put(key,WireJson.encodeToString(WizardShelf(shelf.imported)))
                } else if (!key.startsWith(copies) || it.startsWith("sending:")) put(key,it)
            }
        }
        if (rows.isNotEmpty()) {
            val label = archive(owner)
            val previous = read(label)
            val saved = previous?.let { Json.decodeFromString<Map<String,String>>(vault.recover(label,it)) }.orEmpty()
            if (saved.any { (key,value) -> rows[key]?.let { it != value } == true })
                throw Problem(409,"Найдены разные версии сохранённой работы.")
            val encrypted = vault.protect(label,Json.encodeToString(saved + rows))
            if (!replacePair(LocalChange(label,previous,encrypted),LocalChange("profile",profile,profile))) return
        }
    }
    clear(root, DraftRetention(profile))
}

internal class ProfileChanged : Problem(409, "Аккаунт изменился в другом окне. Откройте приложение заново.")

/** Authentication already succeeded. Publish the new profile only after restoring
 * the complete owner partition. Retrying an interrupted import is safe. */
internal suspend fun LocalStore.acceptProfile(owner: Long, expected: String?, next: String) {
    val label = archive(owner)
    val raw = read(label)
    if (raw == null) {
        if (!replace("profile",expected,next)) throw ProfileChanged()
        return
    }
    val vault = requireNotNull(draftVault)
    val records = Json.decodeFromString<Map<String,String>>(vault.recover(label,raw))
    val guard = LocalChange("profile",expected,expected)
    for ((key,value) in records) {
        require(key.startsWith("account:$owner:"))
        val before = read(key)
        if (before == value) continue
        if (before != null || !replacePair(LocalChange(key,null,value),guard,mapOf(label to raw))) {
            if (read("profile") != expected) throw ProfileChanged()
            throw Problem(409,"Черновик изменился в другом окне. Откройте приложение заново.")
        }
    }
    if (!replacePair(LocalChange("profile",expected,next),LocalChange(label,raw,null)))
        throw ProfileChanged()
}
