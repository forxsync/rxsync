package org.rxsync.ops

import java.security.SecureRandom
import org.rxsync.app.R
import org.rxsync.ui.Str

/** Замена существующего объекта: скрытые временные и резервные имена и уборка остатков прошлых
 * замен. */
internal object OpsReplace {

    private const val PART = ".rxsync-part-"
    private const val OLD = ".rxsync-old-"
    private const val CHARS = "0123456789abcdef"
    private val random = SecureRandom()

    private val STALE = Regex("""\.rxsync-(part|old)-[0-9a-f]{6}$""")

    fun partName(ops: FileOps, dir: String, name: String): String {
        // Длинное имя не влезает в предел файловой системы — берём короткое без имени.
        val full = ".$name$PART"
        val prefix = if (full.toByteArray().size + SUFFIX > NAME_MAX) PART else full
        return freeName(ops, dir, prefix)
    }

    /** Резервное имя для старого объекта [name] (скрытое: «.rxsync-old-xxxxxx»). */
    fun oldName(ops: FileOps, dir: String): String = freeName(ops, dir, OLD)

    private fun freeName(ops: FileOps, dir: String, prefix: String): String {
        for (i in 0 until TRIES) {
            val name = prefix + suffix()
            val path = OpsPath.join(dir, name)
            // Ошибку проверки считаем занятым именем: поверх неизвестного не пишем.
            val busy = try {
                ops.stat(path) != null
            } catch (e: Exception) {
                true
            }
            if (!busy) return name
        }
        throw OpsException(Str.get(R.string.ops_err_rename, prefix))
    }

    private fun suffix(): String = buildString(SUFFIX) { repeat(SUFFIX) { append(CHARS[random.nextInt(CHARS.length)]) } }

    /** Наше ли это имя (остаток прошлой замены или прерванного задания). */
    fun isOurs(name: String): Boolean = STALE.containsMatchIn(name)

    /** Убирает из папки [dir] остатки замен, оставшиеся от прошлых заданий (сбой, закрытое
     * приложение, отключённая батарея). Ошибки уборки не важны и в итог не идут. */
    fun sweep(ops: FileOps, dir: String) {
        val entries = try {
            ops.list(dir)
        } catch (e: Exception) {
            return
        }
        for (e in entries) {
            if (!isOurs(e.name)) continue
            OpsRemove.tree(ops, OpsPath.join(dir, e.name), e.dir && !e.link, { false }) { _, _ -> }
        }
    }

    private const val TRIES = 5
    private const val SUFFIX = 6
    private const val NAME_MAX = 255
}
