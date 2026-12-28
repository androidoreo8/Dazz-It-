package app.dazzit.player.hardware

private val genreSeparator = Regex("""[;|,\u0000]+|\s+/\s+""")

internal fun splitGenres(raw: String?): List<String> = raw.orEmpty().split(genreSeparator)
    .map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase() }
