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

@Serializable data class Event(val type: String, val at: Long)

@Serializable data class Vault(val entries: List<Entry> = emptyList(), val events: List<Event> = emptyList()) {
    /** Журнал хранится 30 дней внутри зашифрованного файла. */
    fun log(type: String, now: Long = System.currentTimeMillis()) =
        copy(events = events.filter { now - it.at < 30L * 86_400_000 } + Event(type, now))

    fun upsert(e: Entry, now: Long): Vault {
        val old = entries.find { it.id == e.id }
            ?: return copy(entries = entries + e.copy(created = now, updated = now))
        val history = if (old.password != e.password)
            old.history + Version(old.password, old.updated) else old.history
        val new = e.copy(created = old.created, updated = now, history = history)
        return copy(entries = entries.map { if (it.id == e.id) new else it })
    }
    /** Оставляет пустую метку удаления для будущей синхронизации. */
    fun delete(id: String, now: Long) = copy(entries = entries.map {
        if (it.id == id) Entry(id = id, title = "", password = "", updated = now, deleted = true) else it
    })
}
