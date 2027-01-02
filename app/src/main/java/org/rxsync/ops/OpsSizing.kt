package org.rxsync.ops

/** Подсчёт объёма задания перед началом: общий размер объектов с учётом вложенных папок. */
internal object OpsSizing {

    /** Задать общий объём задания: для копирования и перемещения он считается заранее. */
    fun begin(e: OpsEngine, items: List<OpsItem>, estimate: Boolean) {
        var total = 0L
        if (estimate) for (it in items) {
            if (e.cancelled()) break
            total += sizeOf(e, it.path, it.dir, it.size, 0)
        }
        e.rep.begin(total)
    }

    fun sizeOf(e: OpsEngine, path: String, dir: Boolean, size: Long, depth: Int): Long {
        if (e.cancelled()) return 0L
        if (!dir) return if (size > 0) size else 0L
        if (depth > OpsEngine.MAX_DEPTH) return 0L
        return try {
            var sum = 0L
            for (item in e.src.list(path)) {
                if (!item.link) sum += sizeOf(e, OpsPath.join(path, item.name), item.dir, item.size, depth + 1)
            }
            sum
        } catch (ex: Exception) {
            0L
        }
    }
}
