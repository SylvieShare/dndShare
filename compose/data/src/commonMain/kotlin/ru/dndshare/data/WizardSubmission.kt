package ru.dndshare.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.model.WireJson

@Serializable
class CreationAttempt internal constructor(
    internal val action:String, internal val submitted:String, internal val body:JsonObject,
    val invitation:Invitation?,
) {
    val iconId:Long? get()=body["iconImageUploadId"]?.jsonPrimitive?.longOrNull
}

/** Protected by the wizard gate. The original document contains generated item
 * IDs, so a retry must not run the assembler or the character engine again. */
internal class WizardSubmission(private val store:LocalStore,private val slot:String,initial:String?) {
    private val key="$slot:creation"
    private val state=MutableStateFlow(initial?.let { WireJson.decodeFromString<CreationAttempt>(it) })
    val pending=state.asStateFlow()

    suspend fun reserve(
        submitted:String,template:Long,edition:Long,document:JsonObject,icon:Long?,invitation:Invitation?,
    ):CreationAttempt? {
        if(state.value!=null)return null
        val body=buildJsonObject {
            put("templateId",template)
            put("sourceVersionId",edition)
            if(icon!=null) { require(icon>0);put("iconImageUploadId",icon) }
            put("data",document)
        }
        val attempt=CreationAttempt(Uuid.random().toString(),submitted,body,invitation)
        if (!store.replacePair(LocalChange(key,null,WireJson.encodeToString(attempt)),
                LocalChange(slot,submitted,submitted))) return null
        state.value=attempt
        return attempt
    }

    suspend fun current(attempt:CreationAttempt)=
        state.value===attempt && store.read(key)==WireJson.encodeToString(attempt)

    suspend fun release(attempt:CreationAttempt):Boolean {
        if (state.value!==attempt || !store.replace(key,WireJson.encodeToString(attempt),null)) return false
        state.value=null
        return true
    }

    suspend fun finish(attempt:CreationAttempt) {
        val marker=LocalChange(key,WireJson.encodeToString(attempt),null)
        // Another window or catalogue refresh may have edited the draft during the request.
        if (!store.replacePair(LocalChange(slot,attempt.submitted,null),marker)) {
            store.replace(key,marker.expected,null)
        }
        state.value=null
    }
}
