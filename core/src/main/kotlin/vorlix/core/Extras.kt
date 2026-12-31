package vorlix.core

class Theme(val name: String, val background: Long, val primary: Long, val light: Boolean = false)

val themes = listOf(
    Theme("Dark", 0xFF101014, 0xFF8B7CF6), Theme("Light", 0xFFF7F7FA, 0xFF5B48D6, true),
    Theme("Midnight", 0xFF0B1426, 0xFF6EA8FE), Theme("Emerald", 0xFF071A14, 0xFF34D399),
    Theme("Purple", 0xFF1A0F2B, 0xFFC084FC),
)

fun isWeak(p: String): Boolean {
    if (p.length < 12) return true
    var score = 0
    if (p.any { it.isLowerCase() }) score++
    if (p.any { it.isUpperCase() }) score++
    if (p.any { it.isDigit() }) score++
    if (p.any { !it.isLetterOrDigit() }) score++
    return score < 3
}

/** Локальная проверка: замечания по id записи. */
fun issues(entries: List<Entry>): Map<String, String> {
    val live = entries.filter { !it.deleted }
    val count = live.groupingBy { it.password }.eachCount()
    return live.associate { e ->
        e.id to listOfNotNull("слабый".takeIf { isWeak(e.password) },
            "повторяется".takeIf { count.getValue(e.password) > 1 }).joinToString(", ")
    }.filterValues { it.isNotEmpty() }
}
