package ru.dndshare.data

import kotlinx.coroutines.sync.*
import ru.dndshare.client.model.*

enum class ItemImage { Icon, Cover }

/** A null value removes the image. An absent key leaves it untouched.
 * Keep this submission for retries until the editor is dismissed. */
class CatalogueSubmission(
    private val context: GameContext,
    private val type: ItemType,
    private val original: CatalogueItem?,
    private val form: ItemForm,
    images: Map<ItemImage, ByteArray?>,
) {
    private val imagesCount = images.size
    private val remaining = images.toMutableMap()
    private val lock = Mutex()
    var savedId: Long? = null
        private set
    val pending get() = ItemImage.entries.filterTo(linkedSetOf()) { it in remaining }
    private val fieldsChanged = original == null || form != ItemForm.from(original)
    val partiallySaved get() = savedId != null && (fieldsChanged || remaining.size < imagesCount)

    suspend fun submit(edits: CatalogueEdits): Long = lock.withLock {
        remaining.values.filterNotNull().forEach(::validateItemImage)
        val id = savedId ?: (if (fieldsChanged) edits.save(context,type,original,form)
            else requireNotNull(original).id).also { savedId = it }
        for (slot in pending) {
            val cover = slot == ItemImage.Cover
            // The previous successful write changes the revision, including icon uploads.
            val target = if (!fieldsChanged && remaining.size == imagesCount) requireNotNull(original)
                else edits.imageTarget(id,type.id,original,cover)
            edits.artwork(target,cover,remaining[slot])
            remaining.remove(slot)
        }
        id
    }
}
