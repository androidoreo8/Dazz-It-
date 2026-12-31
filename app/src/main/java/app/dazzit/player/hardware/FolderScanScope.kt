package app.dazzit.player.hardware

/** A folder addition is additive. A filtered query cannot prove another record is gone. */
internal object FolderScanScope {
    fun like(root: String): String = buildString {
        for (c in root.trimEnd('/')) {
            if (c == '%' || c == '_' || c == '\\') append('\\')
            append(c)
        }
        append("/%")
    }

    fun contains(root: String, path: String?): Boolean {
        val prefix = root.trimEnd('/')
        if (path == null || prefix.isEmpty() || path.length <= prefix.length + 1 ||
            !path.startsWith(prefix) || path[prefix.length] != '/') return false
        return path.indexOf("/../") < 0 && !path.endsWith("/..") &&
            path.indexOf("/./") < 0 && !path.endsWith("/.") && !path.contains("//")
    }

    fun document(tree: String, selected: String?, external: Boolean): String? {
        val id = selected ?: tree
        if (id.isBlank() || tree.isBlank()) return null
        if (!external) return id
        val rel = id.substringAfter(':', "")
        if (rel.split('/').any { it == "." || it == ".." }) return null
        if (tree.endsWith(':')) return id.takeIf { it.startsWith(tree) }
        return id.takeIf { it == tree || contains(tree, it) }
    }
}
