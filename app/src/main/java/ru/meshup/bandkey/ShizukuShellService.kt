package ru.meshup.bandkey

import java.io.File

/**
 * Shizuku user service: runs as shell (ADB) and can read the Mi Fitness folder
 * under /sdcard/Android/data, which a normal app cannot. Only small text windows
 * around the auth key leave this process.
 */
class ShizukuShellService : IMeshupShell.Stub() {
    private val markers = listOf("encryptKey", "encrypt_key", "authKey", "auth_key")
    private val maxFileBytes = 64L * 1024 * 1024

    override fun scanFiles(): Array<String> {
        val candidates = ArrayList<File>()
        runCatching {
            File(LOG_DIR).listFiles()?.filter { it.isFile }?.let { candidates.addAll(it) }
        }
        runCatching {
            File(FILES_DIR).listFiles()?.filter { it.isFile && it.name.endsWith(".log") }?.let { candidates.addAll(it) }
        }
        val found = ArrayList<String>()
        for (file in candidates.sortedByDescending { it.lastModified() }.take(24)) {
            if (file.length() <= 1 || file.length() > maxFileBytes) continue
            val text = runCatching { file.readText(Charsets.ISO_8859_1) }.getOrNull() ?: continue
            if (markers.any { text.contains(it) }) {
                found.add(file.absolutePath)
                if (found.size >= 8) break
            }
        }
        return found.toTypedArray()
    }

    override fun authKeyContexts(path: String, radius: Int): Array<String> {
        val limit = radius.coerceIn(512, 32 * 1024)
        val text = runCatching { File(path).readText(Charsets.ISO_8859_1) }.getOrNull()
            ?: return emptyArray()
        val indexes = ArrayList<Int>()
        for (marker in markers) {
            var at = text.indexOf(marker)
            while (at >= 0 && indexes.size < 20) {
                if (indexes.none { kotlin.math.abs(it - at) < limit }) indexes.add(at)
                at = text.indexOf(marker, at + marker.length)
            }
        }
        return indexes.sorted().take(20).map { index ->
            text.substring(maxOf(0, index - limit), minOf(text.length, index + limit))
        }.toTypedArray()
    }

    private companion object {
        const val FILES_DIR = "/sdcard/Android/data/com.xiaomi.wearable/files"
        const val LOG_DIR = "$FILES_DIR/log"
    }
}