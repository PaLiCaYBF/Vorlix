package vorlix.core

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable data class Version(val password: String, val changedAt: Long)

@Serializable data class Entry(
    val id: String = UUID.randomUUID().toString(),
    val title: String, val url: String = "", val login: String = "", val password: String,
    val notes: String = "", val category: String = "Другие", val favorite: Boolean = false,
    val created: Long = 0, val updated: Long = 0,
    val history: List<Version> = emptyList(), val deleted: Boolean = false,
)

@Serializable data class Vault(val entries: List<Entry> = emptyList()) {
    fun upsert(e: Entry, now: Long): Vault {
        val old = entries.find { it.id == e.id }
            ?: return Vault(entries + e.copy(created = now, updated = now))
        val history = if (old.password != e.password)
            old.history + Version(old.password, old.updated) else old.history
        val new = e.copy(created = old.created, updated = now, history = history)
        return Vault(entries.map { if (it.id == e.id) new else it })
    }
    /** Оставляет пустую метку удаления для будущей синхронизации. */
    fun delete(id: String, now: Long) = Vault(entries.map {
        if (it.id == id) Entry(id = id, title = "", password = "", updated = now, deleted = true) else it
    })
}
