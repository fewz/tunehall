package app.musicplayer.core.library

/**
 * Matching for the search-or-add pickers (artist, album, album artist) and the genre/tag filter lists.
 * Case-insensitive "contains"; names that start with the query come first, otherwise the given order is kept.
 */
object NameMatch {
    const val DEFAULT_LIMIT = 50

    fun <T> rank(query: String, items: List<T>, limit: Int = DEFAULT_LIMIT, name: (T) -> String): List<T> {
        val q = query.trim()
        val named = items.filter { name(it).isNotBlank() }
        if (q.isEmpty()) return named.take(limit)
        val (starts, contains) = named
            .filter { name(it).contains(q, ignoreCase = true) }
            .partition { name(it).startsWith(q, ignoreCase = true) }
        return (starts + contains).take(limit)
    }

    /** True when [query] is already one of [names], ignoring case and surrounding spaces. */
    fun isExact(query: String, names: Iterable<String>): Boolean {
        val q = query.trim()
        return q.isNotEmpty() && names.any { it.trim().equals(q, ignoreCase = true) }
    }
}
