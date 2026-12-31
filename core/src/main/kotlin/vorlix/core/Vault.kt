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
    /** Новая правка побеждает, другой пароль уходит в историю. */
    fun merge(other: Vault): Vault {
        val map = entries.associateBy { it.id }.toMutableMap()
        for (e in other.entries) {
            val mine = map[e.id]
            if (mine == null) { map[e.id] = e; continue }
            val (win, lose) = if (e.updated > mine.updated) e to mine else mine to e
            val extra = if (!lose.deleted && lose.password != win.password)
                listOf(Version(lose.password, lose.updated)) else emptyList()
            map[e.id] = if (win.deleted) win else
                win.copy(history = (win.history + lose.history + extra).distinct().sortedBy { it.changedAt })
        }
        return Vault(map.values.toList(), (events + other.events).distinct().sortedBy { it.at })
    }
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
