package app.dazzit.player.ui

// Presentation only. Never use a display label as a discovery key or connection target.
private val endpoint = Regex("""[:/@=\\]|\d+\s*\.\s*\d+\s*\.|\.[a-zA-Z]{2,}\b|\b\d{6,}\b|[\p{Cc}\p{Cf}]""")

internal fun dacLabel(value: String, fallback: String = "Receiver"): String =
    value.trim().takeUnless { it.isBlank() || endpoint.containsMatchIn(it) } ?: fallback

internal fun dacPeerLabels(peers: Map<String, String>): Map<String, String> {
    val labels = peers.mapValues { dacLabel(it.value) }
    val counts = labels.values.groupingBy { it }.eachCount()
    val seen = mutableMapOf<String, Int>()
    return labels.toSortedMap().mapValues { (_, name) ->
        val n = (seen[name] ?: 0) + 1
        seen[name] = n
        if (counts[name] == 1) name else "$name · $n"
    }
}

internal fun dacStatus(label: String): String = when {
    label.startsWith("Waiting for ") -> if (label == "Waiting for host…") label else "Waiting for sender"
    label.startsWith("Visible as ") -> "Visible as " + dacLabel(label.removePrefix("Visible as "), "receiver")
    else -> dacLabel(label, "Sender · " + dacLabel(label.substringAfter(" · ", ""), "Audio link"))
}

// Titles can legitimately contain punctuation, durations and catalog numbers.
private val networkText = Regex("""\d+(?:\s*\.\s*\d+){3}|(?:[a-fA-F0-9]{0,4}:){2,}[a-fA-F0-9:]*:|::|://""")
internal fun dacMetadata(value: String, fallback: String): String =
    if (networkText.containsMatchIn(value)) fallback else value
