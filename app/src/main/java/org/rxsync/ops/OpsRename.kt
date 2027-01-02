package org.rxsync.ops

import org.rxsync.app.R
import org.rxsync.ui.Str

/** Переименование и замена объектов поверх существующих: переименование, запасной путь через
 * скрытый резерв и уборка временных имён этого задания. */
internal object OpsRename {

    /** Переименование одного объекта: при существующем назначении — вопрос, затем замена. */
    fun rename(e: OpsEngine, item: OpsItem, newName: String): OpsSummary {
        OpsSizing.begin(e, listOf(item), false)
        e.rep.note(item.name)
        if (!OpsNames.valid(newName)) {
            e.rep.fail(item.path, Str.get(R.string.ops_invalid_name))
            return e.end()
        }
        val dest = OpsPath.join(OpsPath.parent(item.path), newName)
        if (OpsPath.trim(dest) == OpsPath.trim(item.path)) {
            e.rep.skipped++
            return e.end()
        }
        val have = try {
            e.src.stat(dest)
        } catch (ex: Exception) {
            e.rep.fail(item.path, ex)
            return e.end()
        }
        var replace = false
        if (have != null) {
            val c = e.rep.ask(dest, item.dir, have.dir, allowMerge = false)
            if (c == OpsChoice.SKIP) {
                e.rep.skipped++
                return e.end()
            }
            replace = true
        }
        val err = tryRename(e.src, item.path, dest)
        if (err == null) {
            e.rep.done++
        } else if (!replace) {
            e.rep.fail(item.path, err)
        } else {
            val e2 = renameOver(e, e.src, item.path, dest, have != null && have.dir)
            if (e2 == null) e.rep.done++ else e.rep.fail(item.path, e2)
        }
        return e.end()
    }

    fun tryRename(ops: FileOps, from: String, to: String): Exception? = try {
        ops.rename(from, to)
        null
    } catch (ex: Exception) {
        ex
    }

    /** Замена через резерв: старый объект уводится в скрытый резерв, новый встаёт на его место;
     * null — замена удалась, иначе — ошибка (старый объект возвращается на место). */
    fun renameOver(e: OpsEngine, ops: FileOps, from: String, dest: String, oldDir: Boolean): Exception? {
        val parent = OpsPath.parent(dest)
        val oldPath = try {
            OpsPath.join(parent, OpsReplace.oldName(ops, parent))
        } catch (ex: Exception) {
            return ex
        }
        val e0 = tryRename(ops, dest, oldPath)
        if (e0 != null) return e0
        e.own[oldPath] = ops
        val err = tryRename(ops, from, dest)
        if (err != null) {
            // Старый объект возвращается на место; если и это не вышло — сообщаем, под каким
            // скрытым именем он остался, и не убираем его в конце задания.
            e.own.remove(oldPath)
            if (tryRename(ops, oldPath, dest) == null) return err
            val text = (err.message ?: "").trim().ifEmpty { err.javaClass.simpleName }
            return OpsException(Str.get(R.string.ops_err_kept, text, OpsPath.name(oldPath)))
        }
        OpsRemove.tree(ops, oldPath, oldDir, { false }) { _, _ -> }
        e.own.remove(oldPath)
        return null
    }

    fun putInPlace(e: OpsEngine, target: String, dest: String, dir: Boolean, oldDir: Boolean, srcPath: String): Boolean {
        if (tryRename(e.dst, target, dest) == null) return true
        // Переименование поверх не прошло: старый объект уводится в резерв, копия встаёт
        // на его место, резерв удаляется только после этого.
        val err = renameOver(e, e.dst, target, dest, oldDir)
        if (err != null) {
            e.rep.fail(srcPath, err)
            cleanup(e, target, dir)
            return false
        }
        return true
    }

    fun cleanup(e: OpsEngine, path: String, dir: Boolean) {
        OpsRemove.tree(e.dst, path, dir, { false }) { _, _ -> }
    }
}
