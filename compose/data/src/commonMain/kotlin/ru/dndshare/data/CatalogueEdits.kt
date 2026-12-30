package ru.dndshare.data

import kotlin.uuid.Uuid
import kotlinx.coroutines.sync.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

@kotlinx.serialization.Serializable
data class ItemForm(
    val name: String = "",val english: String = "",val data: JsonObject = buildJsonObject {},
    val hidden: Boolean = false,val books: List<Long> = emptyList(),
) {
    companion object {
        fun from(item: CatalogueItem?) = if (item == null) ItemForm() else
            ItemForm(item.name,item.nameEn.orEmpty(),item.data,item.hidden,item.contentSources.map { it.id })
    }
}

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@kotlinx.serialization.Serializable
data class WordForm(val value: String,val desc: String = "",val code: String = "",val color: String = "",
                    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
                    val svg:String?=null,
                    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
                    val previousSvgId:Long?=null) {
    internal fun validate(before:Suggest?) {
        require(value.isNotBlank())
        if (svg!=null && previousSvgId!=before?.svgId)
            throw Problem(409,"Значок изменился. Проверьте его и выберите SVG заново.")
        val trimmed=color.trim()
        if (trimmed.isNotEmpty() && trimmed!=before?.color && !trimmed.matches(Regex("#[0-9a-fA-F]{6}")))
            throw Problem(400,"Укажите цвет в виде #8b5cf6.")
    }
}

class CatalogueEdits internal constructor(
    private val http: Transport,private val catalogue: Catalogue,private val user: User?,
    private val photos: Photos = Photos(null),
) {
    private val writer = Mutex()
    val signedIn get() = user != null
    val curator = user?.roles?.contains("HANDBOOK_ADMIN") == true
    private val admin = curator || user?.roles?.contains("ADMIN") == true
    private fun owns(owner: Long?) = owner != null && user?.id == owner
    fun canEdit(item: CatalogueItem) = admin || owns(item.userId)
    fun canDelete(item: CatalogueItem) = curator || owns(item.userId)
    fun canEdit(word: Suggest) = curator || owns(word.userId)
    fun canPublish(owner: Long?) = curator && owner != null
    private fun valid(id: Long) = id.also { require(it > 0) }

    private fun ItemForm.snapshot() = buildJsonObject {
        put("name",name.trim())
        put("nameEn",english.trim())
        put("data",data)
        put("hidden",hidden)
        put("contentSourceIds",JsonArray(books.distinct().sorted().map(::JsonPrimitive)))
    }

    private suspend fun unchanged(before: CatalogueItem, draft:ItemForm?=null):Boolean {
        val current = catalogue.item(valid(before.id))
        if (current.typeId != before.typeId || current.userId != before.userId || current.changedAt != before.changedAt ||
            current.iconImageUrl != before.iconImageUrl || current.coverImageUrl != before.coverImageUrl || current.svg != before.svg ||
            current.data != before.data || current.name != before.name || current.nameEn != before.nameEn ||
            current.hidden != before.hidden || current.contentSources.map { it.id }.toSet() != before.contentSources.map { it.id }.toSet()) {
            val desired=(draft ?: ItemForm.from(before)).snapshot()
            val remote=ItemForm.from(current).snapshot()
            if (draft!=null && desired==remote && current.userId==before.userId && current.typeId==before.typeId &&
                current.iconImageUrl==before.iconImageUrl && current.coverImageUrl==before.coverImageUrl && current.svg==before.svg) return false
            throw EditConflict(desired,remote)
        }
        return true
    }

    suspend fun save(context: GameContext,type: ItemType,before: CatalogueItem?,form: ItemForm,creation:Uuid?=null): Long = writer.withLock {
        require(signedIn && (before == null || before.typeId == type.id && canEdit(before)))
        require(form.name.trim().isNotBlank())
        val common = before != null && before.userId == null && admin
        val payload = buildJsonObject {
            put("name",form.name.trim())
            put("data",form.data)
            if (before == null) {
                put("typeId",valid(type.id))
                put("compatibility",buildJsonArray { add(buildJsonObject {
                    put("sourceVersionId",valid(context.sourceVersionId));put("status","native");put("note","")
                }) })
                val parent = when (type.id) { 16L -> "race"; 17L -> "class"; else -> null }
                if (parent != null) {
                    val parentId = form.data[parent].referenceId()?.takeIf { it > 0 }
                        ?: throw Problem(400,"Выберите родительскую запись.")
                    put("parentId",parentId)
                }
            } else {
                put("nameEn",form.english.trim().ifEmpty { null })
                if (common && form.books.toSet() != before.contentSources.map { it.id }.toSet())
                    put("contentSourceIds",JsonArray(form.books.distinct().map { JsonPrimitive(valid(it)) }))
                if (form.hidden != before.hidden) put("hidden",form.hidden)
            }
        }
        if (before == null) valid(http.json("/handbook/creations/${creation ?: Uuid.random()}/items","PUT",payload).text("id").toLong())
        else {
            if (!unchanged(before,form)) return@withLock before.id
            val path=("/items/" + before.id).guardedBy(before.changedAt)
            compareOnConflict(form.snapshot(),{ItemForm.from(catalogue.item(before.id)).snapshot()}) {
                http.call(path,"PUT",payload)
            }
            before.id
        }
    }

    internal suspend fun imageTarget(id: Long, type: Long, original: CatalogueItem?, cover: Boolean): CatalogueItem {
        val current = catalogue.item(id)
        val sameOwner = if (original == null) owns(current.userId) else original.userId == current.userId
        val sameImage = if (cover) current.coverImageUrl == original?.coverImageUrl
            else current.iconImageUrl == original?.iconImageUrl && current.svg == original?.svg
        val slot=if (cover) ItemImage.Cover else ItemImage.Icon
        if (!sameOwner || current.typeId!=type || !canEdit(current)) throw ItemImageConflict(slot,false)
        if (!sameImage) throw ItemImageConflict(slot,true)
        return current
    }

    suspend fun artwork(item: CatalogueItem, cover: Boolean, png: ByteArray?) = writer.withLock {
        require(canEdit(item))
        unchanged(item)
        if (png == null) {
            val slot = if (cover) "cover" else "icon"
            http.call(("/items/" + valid(item.id) + "/" + slot).guardedBy(item.changedAt),"DELETE")
        } else photos.item(png, item.id, cover, item.changedAt)
        Unit
    }

    suspend fun publish(item: CatalogueItem) = writer.withLock {
        require(canPublish(item.userId))
        unchanged(item)
        http.call(("/items/" + valid(item.id) + "/make-base").guardedBy(item.changedAt),"POST")
    }

    suspend fun delete(item: CatalogueItem) = writer.withLock {
        require(canDelete(item))
        unchanged(item)
        http.call(("/items/" + valid(item.id)).guardedBy(item.changedAt),"DELETE")
    }

    private suspend fun unchanged(word: Suggest) {
        if (catalogue.dictionary(word.typeId).singleOrNull { it.id == word.id } != word)
            throw Problem(409,"Значение словаря изменилось. Обновите список перед сохранением.")
    }

    internal suspend fun uploadWordIcon(word:Suggest,icon:DictionaryGlyph):Long=writer.withLock {
        require(canEdit(word))
        unchanged(word)
        photos.dictionary(word.typeId,word.id,icon)
    }

    suspend fun word(type: Long,before: Suggest?,form: WordForm,creation:Uuid?=null): Suggest =
        writeWord(type,before,form,null,creation)

    internal suspend fun writeWord(type:Long,before:Suggest?,form:WordForm,svgId:Long?,creation:Uuid?=null):Suggest = writer.withLock {
        require(form.svg.isNullOrEmpty() || svgId!=null && svgId>0 && before!=null)
        require(signedIn && (before == null || before.typeId == type && canEdit(before)))
        form.validate(before)
        val color = form.color.trim()
        fun confirmed(row:Suggest):Boolean {
            if (row.id<=0 || row.typeId!=type || !canEdit(row)) return false
            if (before!=null && (row.id!=before.id || row.userId!=before.userId)) return false
            if (row.value!=form.value.trim() || row.desc.orEmpty()!=form.desc ||
                row.code.orEmpty()!=form.code.trim() || row.color.orEmpty()!=color) return false
            return when (form.svg) {
                null -> row.svgId==before?.svgId
                "" -> row.svgId==null && row.svg.isNullOrEmpty()
                else -> row.svgId==svgId
            }
        }
        if (before != null) {
            val current=catalogue.dictionary(type).singleOrNull { it.id==before.id }
            if (current!=before) {
                if (current!=null && confirmed(current)) return@withLock current
                throw Problem(409,"Значение словаря изменилось. Обновите список перед сохранением.")
            }
        }
        val route = if (before==null) "/handbook/creations/${creation ?: Uuid.random()}/suggest/${valid(type)}"
            else "/suggest/${valid(type)}/${valid(before.id)}"
        val reply = http.json(route,"PUT",buildJsonObject {
            put("value",form.value.trim());put("desc",form.desc.ifEmpty { null })
            put("code",form.code.trim().ifEmpty { null });put("color",color.ifEmpty { null })
            if (before != null) {
                put("svgChanged",form.svg!=null)
                if (form.svg!=null) put("svgId",svgId)
            }
        })
        val result=WireJson.decodeFromJsonElement<Suggest>(reply)
        if (confirmed(result)) return@withLock result
        // The server can return the previous DTO if its read after UPDATE failed.
        if (before!=null) {
            val fresh=catalogue.dictionary(type).singleOrNull { it.id==before.id }
            if (fresh!=null && confirmed(fresh)) return@withLock fresh
        }
        throw Problem(502,"Не удалось подтвердить сохранение значения. Обновите словарь.")
    }

    suspend fun publish(word: Suggest) = writer.withLock {
        require(canPublish(word.userId))
        unchanged(word)
        http.call("/suggest/${valid(word.typeId)}/${valid(word.id)}/make-base","POST")
    }

    suspend fun delete(word: Suggest) = writer.withLock {
        require(canEdit(word))
        unchanged(word)
        http.call("/suggest/${valid(word.typeId)}/${valid(word.id)}","DELETE")
    }
}
