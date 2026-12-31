package org.rxsync.sync

import java.io.File
import org.rxsync.app.R
import org.rxsync.data.Diag

/**
 * Доставка архива источника на назначение (шаг 7 шифрованной синхронизации):
 * на устройстве — копирование объектов, индекса и памятки с уборкой устаревших
 * объектов; на сервере — отправка объектов, затем индекса (раньше удаления старых
 * объектов), памятки и уборка устаревших объектов, только если рабочий набор полный.
 */
internal object EncryptDelivery {

    /** Что дала доставка: число удалённых старых объектов и, если запуск надо закончить, итог. */
    class Delivery(val deleted: Int, val stop: SyncOutcome? = null)

    fun deliver(
        t: EncryptTask,
        srcName: String,
        objectsDir: File,
        indexFile: File,
        archiveRel: String,
        archiveCanonical: String,
        archiveOnDest: Boolean,
        indexChanged: Boolean,
        needNote: Boolean,
        noteFile: File,
        stageComplete: Boolean,
        stageHasAll: Boolean,
        referenced: Set<String>,
        deletedPaths: List<ArchiveManifest.Entry>
    ): Delivery {
        val context = t.context
        val profile = t.profile
        val noteFileName = t.noteFileName
        var deletedCount = 0
        if (archiveOnDest) {
            // Уже на месте. Исключение — памятка о расшифровке: её могли ещё не
            // доставить (архив создан старой версией), тогда отправляем только её.
            if (needNote && noteFile.exists()) {
                if (!t.toServer) {
                    try {
                        ArchiveFs.copyAtomic(noteFile, File(File(profile.destination, archiveRel), noteFileName))
                    } catch (e: Exception) {
                        Diag.warn("EncryptRunner", e)
                    }
                } else {
                    val noteSpec = t.remoteSpec(archiveCanonical + "/" + noteFileName, false)
                    if (noteSpec != null) {
                        val noteArgs = ArchiveArgs.encryptBaseArgs(profile, t.isSsh, t.helperCmd, false)
                        noteArgs.add(noteFile.absolutePath)
                        noteArgs.add(noteSpec)
                        val codeNote = t.execRsync(noteArgs, silent = true)
                        if (codeNote != 0) {
                            t.writeLog(context.getString(R.string.enc_log_note_warn, codeNote))
                        }
                    }
                }
            }
        } else if (!t.toServer) {
            val archiveDir = File(profile.destination, archiveRel)
            val oDir = File(archiveDir, EncryptTask.DATA_DIR)
            oDir.mkdirs()
            for (f in objectsDir.listFiles() ?: emptyArray()) {
                if (!referenced.contains(f.name)) continue
                val dst = File(oDir, f.name)
                if (dst.exists() && dst.length() == f.length()) continue
                ArchiveFs.copyAtomic(f, dst)
            }
            val destIndex = File(archiveDir, ".rxsync-index")
            if (indexChanged || !destIndex.exists()) ArchiveFs.copyAtomic(indexFile, destIndex)
            if (needNote && noteFile.exists()) {
                val destNote = File(archiveDir, noteFileName)
                if (!destNote.exists() || destNote.length() != noteFile.length() ||
                    destNote.readText() != noteFile.readText()
                ) {
                    ArchiveFs.copyAtomic(noteFile, destNote)
                }
            }
            if (ArchiveArgs.allowDelete(profile)) {
                val now = System.currentTimeMillis()
                for (f in oDir.listFiles() ?: emptyArray()) {
                    if (referenced.contains(f.name)) continue
                    if (now - f.lastModified() < EncryptTask.SAFE_AGE_MS) continue
                    if (f.delete()) {
                        deletedCount++
                        t.writeLog(context.getString(R.string.enc_log_old_obj, f.name))
                    }
                }
            }
        } else {
            val oSpec = t.remoteSpec(archiveCanonical + "/" + EncryptTask.DATA_DIR, true)
            val idxSpec = t.remoteSpec(archiveCanonical + "/.rxsync-index", false)
            if (oSpec == null || idxSpec == null) {
                return Delivery(0, t.fail(context.getString(R.string.enc_err_outside_root)))
            }
            // 7.1 Новые объекты (без удаления на сервере).
            t.writeLog(context.getString(R.string.enc_log_send_objects, srcName))
            val uploadArgs = ArchiveArgs.encryptBaseArgs(profile, t.isSsh, t.helperCmd, false)
            uploadArgs.add(objectsDir.absolutePath + "/")
            uploadArgs.add(oSpec)
            val code1 = t.execRsync(uploadArgs, onLine = { line ->
                val p = ArchiveArgs.parseProgress(line)
                if (p != null) {
                    val pct = 30 + p.percent * 50 / 100
                    t.listener?.onProgress(pct, p.speed, p.eta, -1)
                }
            })
            if (t.wasStopped()) return Delivery(0, t.succeed(stopped = true))
            if (code1 != 0) return Delivery(0, t.fail(context.getString(R.string.enc_err_send_objects, code1)))
            // 7.2 Индекс (раньше удаления старых объектов).
            t.writeLog(context.getString(R.string.enc_log_send_index, srcName))
            val idxArgs = ArchiveArgs.encryptBaseArgs(profile, t.isSsh, t.helperCmd, false)
            idxArgs.add(indexFile.absolutePath)
            idxArgs.add(idxSpec)
            val code2 = t.execRsync(idxArgs)
            if (t.wasStopped()) return Delivery(0, t.succeed(stopped = true))
            if (code2 != 0) return Delivery(0, t.fail(context.getString(R.string.enc_err_send_index, code2)))
            if (needNote && noteFile.exists()) {
                val noteSpec = t.remoteSpec(archiveCanonical + "/" + noteFileName, false)
                if (noteSpec != null) {
                    val noteArgs = ArchiveArgs.encryptBaseArgs(profile, t.isSsh, t.helperCmd, false)
                    noteArgs.add(noteFile.absolutePath)
                    noteArgs.add(noteSpec)
                    val codeNote = t.execRsync(noteArgs, silent = true)
                    if (codeNote != 0) {
                        t.writeLog(context.getString(R.string.enc_log_note_warn, codeNote))
                    }
                }
            }
            // 7.3 Уборка устаревших объектов на сервере — только если рабочий набор полный.
            if (ArchiveArgs.allowDelete(profile) && stageComplete && stageHasAll) {
                t.writeLog(context.getString(R.string.enc_log_cleanup, srcName))
                // Как и на устройстве, свежие объекты (моложе SAFE_AGE_MS) не удаляем:
                // их мог только что записать другой профиль или устройство с тем же архивом.
                val onServer = ArrayList<LeaderCache.ListEntry>()
                val listArgs = ArchiveArgs.encryptBaseArgs(profile, t.isSsh, t.helperCmd, false)
                listArgs.add("--list-only")
                listArgs.add(oSpec)
                val listCode = try {
                    t.execRsync(listArgs, silent = true) { line ->
                        LeaderCache.parseListLine(line)?.let { onServer.add(it) }
                    }
                } catch (e: Exception) {
                    -1
                }
                if (listCode != 0 && onServer.isEmpty()) {
                    t.writeLog(context.getString(R.string.enc_log_cleanup_deferred))
                } else {
                    val now = System.currentTimeMillis()
                    val localNames = (objectsDir.listFiles() ?: emptyArray()).map { it.name }.toSet()
                    val fresh = onServer.filter {
                        !it.isDir && it.path !in localNames &&
                            now - it.mtimeSec * 1000 < EncryptTask.SAFE_AGE_MS
                    }.map { it.path.substringAfterLast('/') }
                    if (fresh.isNotEmpty()) {
                        t.writeLog(context.getString(R.string.enc_log_fresh, fresh.size))
                    }
                    val delArgs = ArchiveArgs.encryptBaseArgs(profile, t.isSsh, t.helperCmd, true)
                    delArgs.add("--delete")
                    // «P» — защита от удаления (на передачу не влияет).
                    for (name in fresh) delArgs.add("--filter=P $name")
                    delArgs.add(objectsDir.absolutePath + "/")
                    delArgs.add(oSpec)
                    val code3 = t.execRsync(delArgs)
                    if (code3 == 0) {
                        deletedCount += (deletedPaths.size - fresh.size).coerceAtLeast(0)
                    } else {
                        t.writeLog(context.getString(R.string.enc_log_cleanup_warn, code3))
                    }
                }
            } else if (deletedPaths.isNotEmpty()) {
                t.writeLog(context.getString(R.string.enc_log_cleanup_skip))
            }
        }
        return Delivery(deletedCount)
    }
}
