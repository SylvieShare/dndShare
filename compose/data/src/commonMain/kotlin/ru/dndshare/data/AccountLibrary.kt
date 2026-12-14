package ru.dndshare.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

@Serializable
data class StorageBreakdown(val kind: String, val label: String, val bytes: Long, val count: Int)

@Serializable
data class StoredFile(
    val id: Long, val source: String, val kind: String, val name: String,
    val fileSize: Long? = null, val url: String? = null, val createdAt: String = "",
)

@Serializable
data class FileUsage(
    val fileCount: Int, val usedBytes: Long, val unknownFileCount: Int = 0,
    val breakdown: List<StorageBreakdown>? = null, val files: List<StoredFile>? = null,
)

@Serializable
data class GuideResult(
    val flowId: String, val sourceKey: String, val device: String,
    val status: String, val revision: Int,
) {
    fun sameProfile(other: GuideResult) =
        other.flowId == flowId && other.sourceKey == sourceKey && other.device == device

    fun identity() = buildJsonObject {
        require(flowId in setOf("character", "session-player", "session-dm"))
        require(device in setOf("mobile", "desktop"))
        val prefix = if (flowId == "character") "edition:" else "source:"
        require((sourceKey == "unassigned" && flowId != "character") ||
            (sourceKey.startsWith(prefix) && sourceKey.removePrefix(prefix).matches(Regex("[1-9][0-9]{0,17}"))))
        put("flowId", flowId)
        put("sourceKey", sourceKey)
        put("device", device)
    }
}

@Serializable
private data class Results(val tutorials: List<GuideResult>? = null)

class AccountLibrary internal constructor(private val http: Transport) {
    suspend fun storage() = http.get<FileUsage>("/account/storage")
    suspend fun tutorials() = http.get<Results>("/account/tutorials").tutorials.orEmpty()
    suspend fun finish(guide: GuideResult) {
        require(guide.status in setOf("completed","dismissed") && guide.revision in 1..10000)
        http.call("/account/tutorials","PUT",buildJsonObject {
            guide.identity().forEach { (k,v) -> put(k,v) }
            put("status",guide.status)
            put("revision",guide.revision)
        })
    }

    suspend fun reset(guide: GuideResult) {
        http.call("/account/tutorials/reset", "POST", guide.identity())
    }
}
