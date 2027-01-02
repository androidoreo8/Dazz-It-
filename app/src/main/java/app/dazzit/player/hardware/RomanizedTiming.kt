package app.dazzit.player.hardware

/** Exact tokenizer boundaries only. Never split a reading by estimated character count. */
internal object RomanizedTiming {
    data class Token(val source: String, val range: IntRange)

    private val entries = object : LinkedHashMap<Pair<String, String>, List<Token>>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, List<Token>>?) =
            size > 512
    }

    @Synchronized fun clear() = entries.clear()

    @Synchronized fun remember(source: String, reading: String, tokens: List<Token>) {
        if (source.length + reading.length <= 4096 && tokens.size in 1..256) {
            entries[source to reading] = tokens.toList()
        }
    }

    fun map(line: LyricLine, reading: String): List<LyricWord>? {
        val tokens = synchronized(this) { entries[line.text to reading] } ?: return null
        var index = 0
        var cursor = 0
        val mapped = ArrayList<LyricWord>()
        for (word in line.words) {
            val text = word.text.trim()
            if (text.isEmpty()) continue
            val first = tokens.getOrNull(index) ?: return null
            var offset = 0
            while (offset < text.length) {
                if (text[offset].isWhitespace()) {
                    offset++
                    continue
                }
                val token = tokens.getOrNull(index++) ?: return null
                if (token.source.isEmpty() || !text.startsWith(token.source, offset)) return null
                offset += token.source.length
            }
            val end = tokens[index - 1].range.last + 1
            if (first.range.first < cursor || end > reading.length || end <= first.range.first) return null
            mapped += word.copy(text = reading.substring(first.range.first, end))
            cursor = end
        }
        return mapped.takeIf { index == tokens.size && it.isNotEmpty() }
    }
}
