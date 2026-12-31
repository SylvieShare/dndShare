package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import ru.dndshare.client.model.*

@Serializable
data class Invitation(
    val uuid: String, val name: String, val description: String? = null,
    val systemName: String? = null, val sourceVersionId: Long? = null, val rulesVersion: String? = null,
    val arcOrder: Int? = null, val arcName: String? = null, val chapterNumber: String? = null, val chapterName: String? = null,
)

data class Transfer(val hero: Character, val from: CharacterSession, val target: String)

/** A transfer approval belongs to one source, character and destination. Never retry a destructive POST blindly. */
class Invitations internal constructor(private val sessions: Sessions,private val characters: Characters) {
    private val lock = Mutex()

    suspend fun open(code: String): Invitation {
        val invite = try { sessions.byCode(code) } catch (problem: Problem) {
            if (problem.status == 404) throw Problem(404,"Сессия не найдена. Проверьте код приглашения у мастера.")
            throw problem
        }
        segment(invite.uuid)
        return invite
    }

    private suspend fun membership(uuid: String): CharacterSession? {
        val attached = characters.sessions(uuid)
        if (attached.size > 1) throw Problem(409,"У персонажа несколько сессий. Обновите список.")
        return attached.singleOrNull()
    }

    /** Null denotes confirmed membership, including recovery after a lost response. */
    suspend fun join(invite: Invitation, hero: Character, approved: Transfer? = null): Transfer? = lock.withLock {
        require(hero.id > 0 && (approved == null || (approved.hero.uuid == hero.uuid &&
            approved.hero.id == hero.id && approved.target == invite.uuid)))
        attach(invite,hero.uuid,hero.id,approved?.from?.uuid)?.let { Transfer(hero,it,invite.uuid) }
    }

    /** A new sheet may enter the party, but this path can never replace an existing attachment. */
    suspend fun joinCreated(invite: Invitation, created: CreatedCharacter): Boolean = lock.withLock {
        val id = created.id ?: return@withLock false
        attach(invite,created.uuid,id,null) == null
    }

    private suspend fun attach(invite: Invitation, uuid: String, id: Long, approvedSource: String?): CharacterSession? {
        val current = membership(uuid)
        if (current?.uuid == invite.uuid) {
            characters.rememberSession(uuid,current)
            return null
        }
        if (current != null && current.uuid != approvedSource)
            return current
        try {
            sessions.join(invite.uuid,id,expectedSource = current?.uuid)
        } catch (problem: Problem) {
            if (problem.status !in setOf(0,409) && problem.status !in 500..599) throw problem
            val actual = membership(uuid) ?: throw problem
            if (actual.uuid != invite.uuid) {
                if (actual.uuid != current?.uuid) return actual
                // The user already approved this exact source. Reopening the same
                // confirmation cannot resolve a reservation that prevents leaving.
                if (problem.status == 409) throw Problem(409,
                    "Персонаж остался в сессии «"+actual.name+"». Проверьте незавершённые передачи предметов в событиях листа.")
                throw problem
            }
            characters.rememberSession(uuid,actual)
            return null
        }
        characters.rememberSession(uuid,CharacterSession(invite.uuid,invite.name,
            chapterNumber=invite.chapterNumber,chapterName=invite.chapterName,arcName=invite.arcName))
        return null
    }
}
