package io.github.openschedule.ui

/** 语义化版本号比较工具（用于 GitHub Releases 检查更新） */
internal object VersionComparator {

    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val remoteParts = parseParts(remoteTag)
        val localParts = parseParts(currentVersion)
        if (remoteParts.isEmpty() || localParts.isEmpty()) return false
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    private fun parseParts(raw: String): List<Int> = raw
        .trim()
        .trimStart('v', 'V')
        .substringBefore('-')
        .substringBefore('+')
        .split('.')
        .mapNotNull { it.toIntOrNull() }
}
