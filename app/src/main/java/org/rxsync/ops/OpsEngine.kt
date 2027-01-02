package org.rxsync.ops

import java.io.File
import org.rxsync.app.R
import org.rxsync.ui.Str

/** Копирование, перемещение, удаление и переименование: обход папок, вопросы о существующем
 * назначении, продолжение после сбоя и итог. */
class OpsEngine(
    internal val src: FileOps,
    internal val dst: FileOps = src,
    events: OpsEvents,
    internal val cancelled: () -> Boolean = { false },
    sameSpace: Boolean = false,
    internal val tmpDir: File? = null
) {
    internal val rep = OpsReport(events)

    internal val oneSpace = sameSpace || src === dst

    /** Скрытые имена, созданные этим заданием: путь → сторона. Убираются в конце задания. */
    internal val own = LinkedHashMap<String, FileOps>()

    fun copy(items: List<OpsItem>, destDir: String): OpsSummary {
        OpsSizing.begin(this, items, true)
        for (it in items) {
            if (cancelled()) break
            if (copyOne(it.path, it.name, it.dir, destDir, isLink(src, it.path), 0)) rep.done++
        }
        return end()
    }

    fun move(items: List<OpsItem>, destDir: String): OpsSummary {
        OpsSizing.begin(this, items, true)
        for (it in items) {
            if (cancelled()) break
            if (moveOne(it, destDir)) rep.done++
        }
        return end()
    }

    private fun isLink(ops: FileOps, path: String): Boolean = try {
        ops.stat(path)?.link == true
    } catch (e: Exception) {
        false
    }

    private fun linkText(path: String): String = Str.get(R.string.ops_err_link, OpsPath.name(path))

    fun delete(items: List<OpsItem>): OpsSummary {
        OpsSizing.begin(this, items, false)
        for (it in items) {
            if (cancelled()) break
            rep.note(it.name)
            if (OpsRemove.tree(src, it.path, it.dir, cancelled, rep::fail)) rep.done++
        }
        return end()
    }

    private fun copyOne(
        srcPath: String,
        name: String,
        dir: Boolean,
        destParent: String,
        link: Boolean,
        depth: Int,
        ask: Boolean = true
    ): Boolean {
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
            if (!ask) replace = true
            else {
                val c = rep.ask(dest, dir, have.dir)
                if (c == OpsChoice.SKIP) {
                    rep.skipped++
                    return false
                }
                if (c == OpsChoice.MERGE && dir && have.dir) merge = true else replace = true
            }
        }
        // Замена: новая копия пишется под скрытым временным именем, старый объект не тронут.
        val target = try {
            if (replace) {
                val part = OpsPath.join(destParent, OpsReplace.partName(dst, destParent, name))
                own[part] = dst
                part
            } else dest
        } catch (e: Exception) {
            rep.fail(srcPath, e)
            return false
        }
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
        } else if (!copyFile(srcPath, target, name)) {
            if (replace) OpsRename.cleanup(this, target, false)
            return false
        }
        if (replace) {
            // Замена неполной копией не делается: старая остаётся, временная убирается.
            if (cancelled() || rep.failures.size != before || rep.skipped != skipBefore) {
                OpsRename.cleanup(this, target, dir)
                own.remove(target)
                return false
            }
            val placed = OpsRename.putInPlace(this, target, dest, dir, have != null && have.dir, srcPath)
            own.remove(target)
            if (!placed) return false
            return rep.failures.size == before && rep.skipped == skipBefore
        }
        if (dir && cancelled()) {
            // Остановка: недокопированную новую папку убираем; папку, в которую шло
            // слияние, не трогаем — в ней было чужое содержимое.
            if (!merge) OpsRename.cleanup(this, target, true)
            return false
        }
        return rep.failures.size == before && rep.skipped == skipBefore
    }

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
        var replace = false
        if (src === dst) {
            val have = try {
                dst.stat(dest)
            } catch (e: Exception) {
                rep.fail(it.path, e)
                return false
            }
            if (have != null) {
                val c = rep.ask(dest, it.dir, have.dir)
                if (c == OpsChoice.SKIP) {
                    rep.skipped++
                    return false
                }
                if (c == OpsChoice.MERGE && it.dir && have.dir) {
                    // Слияние: содержимое — в папку назначения, затем удаляем источник.
                    val before = rep.failures.size
                    val skipBefore = rep.skipped
                    copyChildren(it.path, dest, 0)
                    if (cancelled() || rep.failures.size != before || rep.skipped != skipBefore) return false
                    return OpsRemove.tree(src, it.path, it.dir, cancelled, rep::fail)
                }
                replace = true
            }
            // Та же сторона: перемещение — переименование; поверх существующего — через резерв.
            if (OpsRename.tryRename(src, it.path, dest) == null) return true
            if (replace) {
                val e = OpsRename.renameOver(this, src, it.path, dest, have != null && have.dir)
                if (e == null) return true
                // Замена через резерв не вышла — пробуем копированием; сбой пойдёт в итог,
                // только если не выйдет и оно.
                val before = rep.failures.size
                if (!copyOne(it.path, it.name, it.dir, destDir, isLink(src, it.path), 0, ask = false)) {
                    if (rep.failures.size == before) rep.fail(it.path, e)
                    return false
                }
                if (cancelled()) return false
                return OpsRemove.tree(src, it.path, it.dir, cancelled, rep::fail) && rep.failures.size == before
            }
        }
        // Другая сторона или переименование не прошло: копируем, источник удаляем после копии.
        val before = rep.failures.size
        if (!copyOne(it.path, it.name, it.dir, destDir, isLink(src, it.path), 0, ask = !replace)) return false
        if (cancelled()) return false
        return OpsRemove.tree(src, it.path, it.dir, cancelled, rep::fail) && rep.failures.size == before
    }

    fun rename(item: OpsItem, newName: String): OpsSummary = OpsRename.rename(this, item, newName)

    internal fun end(): OpsSummary {
        if (cancelled()) rep.stopped = true
        sweepOwn()
        return rep.summary()
    }

    /** Убирает скрытые имена, созданные этим заданием и оставшиеся в папках. Чужие имена
     * и остатки прошлых заданий не трогаются. */
    private fun sweepOwn() {
        if (own.isEmpty()) return
        for ((path, ops) in own) {
            val st = try {
                ops.stat(path)
            } catch (e: Exception) {
                null
            } ?: continue
            OpsRemove.tree(ops, path, st.dir && !st.link, { false }) { _, _ -> }
        }
        own.clear()
    }

    companion object {
        internal const val MAX_DEPTH = 64
    }
}
