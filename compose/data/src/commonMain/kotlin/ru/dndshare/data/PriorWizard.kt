package ru.dndshare.data

import kotlinx.serialization.Serializable

enum class PriorWizardKind(val storageKey:String) {
    Red("dndshare.red-create.v1"),
    CompactDnd("dnd-create-compact-v1"),
    ClassicDnd("dnd-create-wizard-v2"),
}

interface PriorWizardStorage {
    suspend fun wizard(owner:Long?,kind:PriorWizardKind):PriorRecord?
}

class PriorWizards internal constructor(private val storage:PriorWizardStorage?,private val owner:Long?) {
    internal suspend fun read(kind:PriorWizardKind)=storage?.wizard(owner,kind)
}

@Serializable
internal data class WizardShelf(
    val imported:String, val previous:String?=null, val older:List<String> = emptyList(),
) {
    val backups get()=listOfNotNull(previous)+older
}

class WizardOffers<T> internal constructor(
    val rows:List<WizardOffer<T>>,val sourceUnavailable:Boolean,
)

class WizardOffer<T> internal constructor(
    val value:T, internal val backup:String?, internal val oldShelf:String?, internal val source:PriorRecord?,
    internal val kind:PriorWizardKind, internal val checkpoint:WizardCheckpoint<T>,
) {
    val fromBackup get()=backup!=null
}
