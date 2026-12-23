package org.rxsync.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * Манифест (индекс) шифрованного архива: какие файлы есть, их размеры, время
 * изменения, SHA-256 и в каком объекте лежит содержимое. Хранится зашифрованным
 * в файле .rxsync-index в папке Encrypted на назначении.
 */
class ArchiveManifest(val entries: List<Entry> = emptyList()) {

    data class Entry(
        /** Путь внутри архива: «имя папки источника/путь/файл». */
        val path: String,
        val size: Long,
        /** Время изменения, мс от эпохи. */
        val mtime: Long,
        /** SHA-256 открытого текста, hex. */
        val sha256: String,
        /** Имя объекта в папке o/. */
        val obj: String
    )

    fun byPath(): Map<String, Entry> = entries.associateBy { it.path }

    fun toJson(): String {
        val o = JSONObject()
        o.put("v", 1)
        val arr = JSONArray()
        for (e in entries) {
            val f = JSONObject()
            f.put("p", e.path)
            f.put("s", e.size)
            f.put("m", e.mtime)
            f.put("h", e.sha256)
            f.put("o", e.obj)
            arr.put(f)
        }
        o.put("files", arr)
        return o.toString()
    }

    override fun equals(other: Any?): Boolean = other is ArchiveManifest && other.entries == entries

    override fun hashCode(): Int = entries.hashCode()

    companion object {
        fun empty() = ArchiveManifest(emptyList())

        fun fromJson(text: String): ArchiveManifest? {
            return try {
                val o = JSONObject(text)
                val arr = o.optJSONArray("files") ?: return null
                val out = ArrayList<Entry>(arr.length())
                for (i in 0 until arr.length()) {
                    val f = arr.optJSONObject(i) ?: continue
                    val p = f.optString("p")
                    val obj = f.optString("o")
                    if (p.isEmpty() || obj.isEmpty()) continue
                    out.add(
                        Entry(
                            path = p,
                            size = f.optLong("s", 0),
                            mtime = f.optLong("m", 0),
                            sha256 = f.optString("h", ""),
                            obj = obj
                        )
                    )
                }
                ArchiveManifest(out)
            } catch (e: Exception) {
                null
            }
        }
    }
}
