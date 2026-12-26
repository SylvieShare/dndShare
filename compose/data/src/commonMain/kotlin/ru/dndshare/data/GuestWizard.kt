package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/** Short-lived receipt for the exact document saved before the wizard opened login. */
class GuestWizard internal constructor(
    val edition: Long, val name: String, internal val red: Boolean,
    internal val document: String, internal val revision: Int,
) {
    internal val key = (if (red) "red-wizard:" else "wizard:") + edition
}

class WizardConflict internal constructor(
    internal val receipt: GuestWizard,
    internal val owner: Long,
    internal val previous: String,
) {
    val name get() = runCatching { WireJson.parseToJsonElement(previous).jsonObject.text("name") }.getOrNull().orEmpty()
}

/** Called under the account lock. Never re-read a changed target as consent to overwrite it. */
internal suspend fun LocalStore.receiveWizard(
    guest: GuestWizard, owner: Long, conflict: WizardConflict?,
): WizardConflict? {
    val from = "guest:" + guest.key
    val to = "account:$owner:" + guest.key
    val changed = "Черновик изменился в другом окне. Откройте его заново."
    val source = read(from)
    val existing = read(to)
    if (source == null && existing == guest.document) return null
    if (source != guest.document) throw Problem(409, changed)
    if (conflict != null) {
        if (conflict.receipt !== guest || conflict.owner != owner || conflict.previous != existing)
            throw Problem(409, changed)
    } else if (existing != null && existing != source) {
        return WizardConflict(guest, owner, existing)
    }
    if (!replacePair(LocalChange(to, existing, source), LocalChange(from, source, null)))
        throw Problem(409, changed)
    return null
}
