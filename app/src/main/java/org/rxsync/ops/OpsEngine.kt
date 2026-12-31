package org.rxsync.ops

import java.io.File
import org.rxsync.app.R
import org.rxsync.ui.Str
import org.rxsync.util.Io

/**
 * Копирование, перемещение, удаление и переименование: обход папок, вопросы о
 * существующем назначении, продолжение после сбоя и итог. Драйверы [src] и [dst] —
 * [FileOps]. Методы синхронные; ход и вопросы — через [events], остановка — [cancelled].
 */
class OpsEngine(
    internal val src: FileOps,
    internal val dst: FileOps = src,
    events: OpsEvents,
    internal val cancelled: () -> Boolean = { false },
    sameSpace: Boolean = false,
    /** Каталог для временных файлов копии; null — системный. */
    internal val tmpDir: File? = null
) {
    internal val rep = OpsReport(events)

    /**
     * Стороны смотрят в одно место (один диск или один сервер): пути сопоставимы, и
     * копирование папки внутрь себя видно, даже если это два разных соединения.
     */
    private val oneSpace = sameSpace || src === dst

    /** Копирует объекты [items] в папку [destDir]; папки — целиком, с содержимым. */
    fun copy(items: List<OpsItem>, destDir: String): OpsSummary {
        begin(items, true)
        for (it in items) {
            if (cancelled()) break
            if (copyOne(it.path, it.name, it.dir, destDir, isLink(src, it.path), 0)) rep.done++
        }
        return end()
    }

    /** Перемещает объекты [items] в папку [destDir]. */
    fun move(items: List<OpsItem>, destDir: String): OpsSummary {
        begin(items, true)
        for (it in items) {
            if (cancelled()) break
            if (moveOne(it, destDir)) rep.done++
        }
        return end()
    }

    /** Символическая ли ссылка объект [path] (по данным драйвера без перехода по ней). */
    private fun isLink(ops: FileOps, path: String): Boolean = try {
        ops.stat(path)?.link == true
    } catch (e: Exception) {
        false
    }

    /** Текст сбоя для символической ссылки: копировать её не умеем. */
    private fun linkText(path: String): String = Str.get(R.string.ops_err_link, OpsPath.name(path))

    /** Удаляет объекты [items] на стороне [src]; папки — целиком, с содержимым. */
    fun delete(items: List<OpsItem>): OpsSummary {
        begin(items, false)
        for (it in items) {
            if (cancelled()) break
            rep.note(it.name)
            if (OpsRemove.tree(src, it.path, it.dir, cancelled, rep::fail)) rep.done++
        }
        return end()
    }

    // ---------- копирование ----------

    /**
     * Копирует один объект в папку [destParent]. true — объект скопирован целиком и без
     * сбоев и пропусков; иначе он уже учтён в итоге.
     */
    private fun copyOne(
        srcPath: String,
        name: String,
        dir: Boolean,
        destParent: String,
        link: Boolean,
        depth: Int
    ): Boolean {
        // Символическую ссылку не раскрываем: копировать её не умеем, цель не трогаем.
        if (link) {
            rep.fail(srcPath, linkText(srcPath))
            return false
        }
        val dest = OpsPath.join(destParent, name)
        if (oneSpace) {
            if (OpsPath.trim(srcPath) == OpsPath.trim(dest)) {
                rep.skipped++
                return false
            }
            if (OpsPath.isInside(destParent, srcPath)) {
                rep.fail(srcPath, Str.get(R.string.ops_err_into_self))
                return false
            }
        }
        val before = rep.failures.size
        val skipBefore = rep.skipped
        val have = try {
            dst.stat(dest)
        } catch (e: Exception) {
            rep.fail(srcPath, e)
            return false
        }
        var merge = false
        var replace = false
        if (have != null) {
            val c = rep.ask(dest, dir, have.dir)
            if (c == OpsChoice.SKIP) {
                rep.skipped++
                return false
            }
            if (c == OpsChoice.MERGE && dir && have.dir) merge = true
            else replace = true
        }
        // Замена: новый объект пишется под временным именем, старый не трогаем, пока
        // копия не готова.
        val target = if (replace) OpsPath.join(destParent, tempName(name)) else dest
        if (replace) clearTemp(target)
        if (dir) {
            if (!merge) {
                try {
                    dst.mkdir(target)
                } catch (e: Exception) {
                    rep.fail(srcPath, e)
                    return false
                }
            }
            copyChildren(srcPath, target, depth)
            if (cancelled()) {
                // Остановка: недокопированную новую папку убираем; папку, в которую
                // шло слияние, не трогаем — в ней было чужое содержимое.
                if (!merge) cleanup(target, true)
                return false
            }
            if (replace && rep.failures.size != before) {
                // Замена неполной папкой не делается: старая папка остаётся как была.
                cleanup(target, true)
                return false
            }
        } else if (!copyFile(srcPath, target, name)) {
            if (replace) cleanup(target, false)
            return false
        }
        if (replace) {
            // Копия готова: заменяем старый объект временной. Сначала пробуем переименовать
            // поверх (файлы обычно так и заменяются); не вышло — удаляем старый и пробуем
            // ещё раз. Старый объект до успешной замены не трогаем.
            var ok = try {
                dst.rename(target, dest)
                true
            } catch (e: Exception) {
                false
            }
            if (!ok) {
                if (!OpsRemove.tree(dst, dest, have!!.dir, cancelled, rep::fail)) {
                    cleanup(target, dir)
                    return false
                }
                try {
                    dst.rename(target, dest)
                    ok = true
                } catch (e: Exception) {
                    rep.fail(srcPath, e)
                }
            }
            if (!ok) {
                cleanup(target, dir)
                return false
            }
        }
        return rep.failures.size == before && rep.skipped == skipBefore
    }

    /** Временное имя объекта при замене: в той же папке, что и назначение. */
    private fun tempName(name: String): String = name + TEMP_SUFFIX

    /** Убирает недокопированный или временный объект; ошибки уборки в итог не идут. */
    private fun cleanup(path: String, dir: Boolean) {
        OpsRemove.tree(dst, path, dir, { false }) { _, _ -> }
    }

    /** Остаток прошлой незавершённой замены под временным именем — убрать, если он есть. */
    private fun clearTemp(path: String) {
        try {
            val e = dst.stat(path) ?: return
            OpsRemove.tree(dst, path, e.dir, { false }) { _, _ -> }
        } catch (ignored: Exception) {
        }
    }

    /** Содержимое папки [srcDir] — в папку [destDir] (она уже есть). Сбои — в итог. */
    private fun copyChildren(srcDir: String, destDir: String, depth: Int) {
        if (depth > MAX_DEPTH) {
            rep.fail(srcDir, Str.get(R.string.ops_err_deep, srcDir))
            return
        }
        val entries = try {
            src.list(srcDir)
        } catch (e: Exception) {
            rep.fail(srcDir, e)
            return
        }
        for (e in entries) {
            if (cancelled()) return
            copyOne(OpsPath.join(srcDir, e.name), e.name, e.dir, destDir, e.link, depth + 1)
        }
    }

    // ---------- перемещение ----------

    /** Перемещает один объект в папку [destDir]. true — перенесён целиком и без сбоев. */
    private fun moveOne(it: OpsItem, destDir: String): Boolean {
        val dest = OpsPath.join(destDir, it.name)
        if (oneSpace) {
            if (OpsPath.isInside(destDir, it.path)) {
                rep.fail(it.path, Str.get(R.string.ops_err_into_self))
                return false
            }
            if (OpsPath.trim(it.path) == OpsPath.trim(dest)) {
                rep.skipped++
                return false
            }
        }
        if (src === dst) {
            val have = try {
                dst.stat(dest)
            } catch (e: Exception) {
                rep.fail(it.path, e)
                return false
            }
            var replace = false
            if (have != null) {
                val c = rep.ask(dest, it.dir, have.dir)
                if (c == OpsChoice.SKIP) {
                    rep.skipped++
                    return false
                }
                if (c == OpsChoice.MERGE && it.dir && have.dir) {
                    // Слияние: содержимое — в папку назначения, затем удаляем источник.
                    // Если что-то пропущено или не скопировалось, источник остаётся.
                    val before = rep.failures.size
                    val skipBefore = rep.skipped
                    copyChildren(it.path, dest, 0)
                    if (cancelled() || rep.failures.size != before || rep.skipped != skipBefore) return false
                    return OpsRemove.tree(src, it.path, it.dir, cancelled, rep::fail)
                }
                replace = true
            }
            try {
                // Та же сторона: перемещение — это переименование (мгновенно и без копирования).
                src.rename(it.path, dest)
                return true
            } catch (e: Exception) {
                // Переименование поверх существующего не прошло: удаляем старый объект
                // и пробуем ещё раз; не вышло — переносим копированием.
                if (replace) {
                    if (!OpsRemove.tree(dst, dest, have!!.dir, cancelled, rep::fail)) return false
                    try {
                        src.rename(it.path, dest)
                        return true
                    } catch (e2: Exception) {
                    }
                }
            }
        }
        // Другая сторона или переименование не прошло: копируем, а источник удаляем
        // только после удачной копии.
        val before = rep.failures.size
        if (!copyOne(it.path, it.name, it.dir, destDir, isLink(src, it.path), 0)) return false
        if (cancelled()) return false
        return OpsRemove.tree(src, it.path, it.dir, cancelled, rep::fail) && rep.failures.size == before
    }

    // ---------- переименование ----------

    /**
     * Переименовывает [item] в его же папке в [newName]. Имя проверяется ([OpsNames.valid]);
     * существующий объект назначения спрашивается так же, как при копировании, но без
     * слияния папок: переименование папки в существующую папку — только замена или пропуск.
     */
    fun rename(item: OpsItem, newName: String): OpsSummary {
        begin(listOf(item), false)
        rep.note(item.name)
        if (!OpsNames.valid(newName)) {
            rep.fail(item.path, Str.get(R.string.ops_invalid_name))
            return end()
        }
        val dest = OpsPath.join(OpsPath.parent(item.path), newName)
        if (OpsPath.trim(dest) == OpsPath.trim(item.path)) {
            rep.skipped++
            return end()
        }
        val have = try {
            src.stat(dest)
        } catch (e: Exception) {
            rep.fail(item.path, e)
            return end()
        }
        var replace = false
        if (have != null) {
            val c = rep.ask(dest, item.dir, have.dir, allowMerge = false)
            if (c == OpsChoice.SKIP) {
                rep.skipped++
                return end()
            }
            replace = true
        }
        try {
            src.rename(item.path, dest)
            rep.done++
        } catch (e: Exception) {
            if (replace) {
                // Не все серверы и файловые системы переименовывают поверх существующего:
                // удаляем объект назначения и пробуем ещё раз.
                if (OpsRemove.tree(src, dest, have!!.dir, cancelled, rep::fail)) {
                    try {
                        src.rename(item.path, dest)
                        rep.done++
                    } catch (e2: Exception) {
                        rep.fail(item.path, e2)
                    }
                }
            } else {
                rep.fail(item.path, e)
            }
        }
        return end()
    }

    // ---------- начало задания и оценка объёма ----------

    /** Итог задания; если остановлено — это отмечается в итоге (буфер «Вырезать» не очищается). */
    private fun end(): OpsSummary {
        if (cancelled()) rep.stopped = true
        return rep.summary()
    }

    private fun begin(items: List<OpsItem>, estimate: Boolean) {
        var total = 0L
        if (estimate) for (it in items) {
            // Остановка на оценке объёма: обход большого дерева прекращается.
            if (cancelled()) break
            total += sizeOf(it.path, it.dir, it.size, 0)
        }
        rep.begin(total)
    }

    /** Оценка объёма копирования для строки состояния; ошибки оценки не важны. */
    private fun sizeOf(path: String, dir: Boolean, size: Long, depth: Int): Long {
        if (cancelled()) return 0L
        if (!dir) return if (size > 0) size else 0L
        if (depth > MAX_DEPTH) return 0L
        return try {
            var sum = 0L
            for (e in src.list(path)) {
                if (!e.link) sum += sizeOf(OpsPath.join(path, e.name), e.dir, e.size, depth + 1)
            }
            sum
        } catch (e: Exception) {
            0L
        }
    }

    companion object {
        private const val MAX_DEPTH = 64

        /** Суффикс временного имени при замене существующего объекта. */
        private const val TEMP_SUFFIX = ".rxsync-part"
    }
}
