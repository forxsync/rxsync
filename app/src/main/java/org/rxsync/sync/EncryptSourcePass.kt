package org.rxsync.sync

import java.io.File
import java.io.FileOutputStream
import org.rxsync.app.R
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Diag
import org.rxsync.data.Profile
import org.rxsync.ui.Fmt
import org.rxsync.ui.Lang

/** Обработка одного источника шифрованной синхронизации: обход источника, шифрование изменившихся
 * файлов, памятка и индекс, доставка ([EncryptDelivery]) и удаление незашифрованных данных. */
internal object EncryptSourcePass {

    fun run(t: EncryptTask, src: File): SyncOutcome? {
        val context = t.context
        val profile = t.profile
        val srcName = ArchivePaths.sourceName(src.path)
        val stageDir = File(t.stageBase, srcName)
        val objectsDir = File(stageDir, EncryptTask.DATA_DIR)
        objectsDir.mkdirs()
        val indexFile = File(stageDir, ".rxsync-index")
        val archiveRel = srcName + EncryptTask.ARCHIVE_SUFFIX
        val archiveCanonical = profile.destination.trimEnd('/') + "/" + archiveRel

        // 0. Папка <назначение>/<имя источника>-Encrypted/data на сервере: rsync-демон не
        // создаёт вложенные папки, поэтому один раз переносим туда пустую структуру.
        if (t.toServer) {
            val destSpec = t.remoteSpec(profile.destination.trimEnd('/') + "/", true)
            if (destSpec == null) return t.fail(context.getString(R.string.enc_err_outside_root))
            val mk = File(t.work, "mk")
            mk.deleteRecursively()
            File(mk, "$archiveRel/${EncryptTask.DATA_DIR}").mkdirs()
            t.writeLog(context.getString(R.string.enc_log_prepare, archiveRel))
            val mkArgs = ArchiveArgs.encryptBaseArgs(profile, t.isSsh, t.helperCmd, false)
            mkArgs.add(File(mk, archiveRel).absolutePath)
            mkArgs.add(destSpec)
            val mkCode = t.execRsync(mkArgs)
            if (t.wasStopped()) return t.succeed(stopped = true)
            if (mkCode != 0) {
                t.writeLog(context.getString(R.string.enc_log_prepare_warn, archiveRel, mkCode))
            }
        }

        // 1. Прежний индекс: из рабочей папки (для сверки «что шифровать») и с назначения
        // (чтобы понять, что архив на назначении пропал и его надо собрать заново).
        var stageComplete = false
        var localManifest: ArchiveManifest? = null
        if (indexFile.exists()) {
            localManifest = ArchiveFs.readIndex(indexFile, t.key)
            if (localManifest != null) stageComplete = true
            else t.writeLog(context.getString(R.string.enc_log_index_fail))
        }
        var remoteManifest: ArchiveManifest? = null
        if (t.toServer) {
            val idxSpec = t.remoteSpec(archiveCanonical + "/.rxsync-index", false)
            val tmpIdx = File(t.tmpDir, "remote-index")
            tmpIdx.delete()
            if (idxSpec != null) {
                val args = ArchiveArgs.encryptBaseArgs(profile, t.isSsh, t.helperCmd, false)
                args.add(idxSpec)
                args.add(tmpIdx.absolutePath)
                t.writeLog(context.getString(R.string.enc_log_get_index))
                val code = t.execRsync(args, silent = true)
                if (code == 0 && tmpIdx.exists()) {
                    val m = ArchiveFs.readIndex(tmpIdx, t.key)
                    if (m != null) {
                        remoteManifest = m
                        t.writeLog(context.resources.getQuantityString(R.plurals.enc_log_index_got, m.entries.size, m.entries.size))
                    } else {
                        t.writeLog(context.getString(R.string.enc_log_index_bad_key))
                    }
                } else {
                    t.writeLog(context.getString(R.string.enc_log_no_index))
                }
                tmpIdx.delete()
            }
        } else {
            val destIndex = File(File(profile.destination, archiveRel), ".rxsync-index")
            if (destIndex.exists()) remoteManifest = ArchiveFs.readIndex(destIndex, t.key)
            if (remoteManifest == null) t.writeLog(context.getString(R.string.enc_log_no_index))
        }
        val oldManifest = localManifest ?: remoteManifest
        val old = oldManifest ?: ArchiveManifest.empty()
        val oldMap = old.byPath()

        // 2. Обход источника: что изменилось относительно манифеста (размер и время).
        // Отбор: правила фильтров профиля и ограничения размера из его опций.
        val all = ArrayList<ArchiveFs.PlanItem>()
        ArchiveFs.walkFiles(src, srcName, all, oldMap)
        val rules = profile.filters
        val opts = if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS
        val plan = ArrayList<ArchiveFs.PlanItem>(all.size)
        val excluded = HashSet<String>()
        for (item in all) {
            val rel = item.path.removePrefix("$srcName/")
            if (RsyncFilters.pick(rel, item.size, rules, opts)) plan.add(item)
            else excluded.add(item.path)
        }
        val changed = plan.filter { it.needsWork }
        val newPaths = plan.map { it.path }.toHashSet()
        // При «Удалять незашифрованные данные» источник после успешного запуска пуст:
        // в нём лежит только то, что ведущий скачал заново с прошлого раза, а не весь
        // набор файлов. Поэтому прежние записи индекса, которых сейчас нет в источнике,
        // остаются в архиве: открытую копию удалили мы сами, а не пользователь.
        // Исключение — файлы, которые пропали с сервера-источника (ведущий пары видит
        // это по своей прошлой сверке списка сервера и передаёт сигнал): их удалил
        // пользователь, и из архива они убираются.
        val keepMissing = profile.deletePlain
        // Объект есть в рабочей папке или в архиве на назначении.
        fun objOnDest(name: String): Boolean =
            remoteManifest?.entries?.any { it.obj == name } == true
        fun objExists(name: String): Boolean = File(objectsDir, name).exists() || objOnDest(name)
        // Ключ записи архива так, как его считает кэш ведущего: без имени папки-источника
        // (источник связанного — это назначение ведущего, «папка на сервере/путь»).
        val entryPrefix = srcName + "/"
        val goneOldAll = old.entries.filter { !newPaths.contains(it.path) && !excluded.contains(it.path) }
        val goneByUser = if (keepMissing) goneOldAll.filter { ArchiveArgs.cacheKey(it.path, entryPrefix) in t.goneFromServer } else emptyList()
        val goneKept = if (keepMissing) goneOldAll.filter { ArchiveArgs.cacheKey(it.path, entryPrefix) !in t.goneFromServer } else goneOldAll
        // Записи, которые должны остаться в архиве, но их объекта нет ни на устройстве,
        // ни на назначении (например, назначение поменяли и архив там пуст), оставлять
        // нельзя — иначе индекс обещал бы файлы, которых нет.
        val goneOld = if (keepMissing) goneKept.filter { objExists(it.obj) } else goneKept
        if (keepMissing && goneOld.size < goneKept.size) {
            val goneMissing = goneKept.size - goneOld.size
            t.writeLog(context.resources.getQuantityString(R.plurals.enc_log_no_objects, goneMissing, goneMissing))
        }
        val deletedPaths = if (keepMissing) goneByUser else goneOld
        if (keepMissing && goneOld.isNotEmpty()) {
            t.writeLog(
                context.resources.getQuantityString(R.plurals.enc_log_gone_kept, goneOld.size, srcName, goneOld.size)
            )
        }
        if (goneByUser.isNotEmpty()) {
            t.writeLog(
                context.resources.getQuantityString(R.plurals.enc_log_gone_user, goneByUser.size, srcName, goneByUser.size)
            )
        }
        t.writeLog(context.resources.getQuantityString(R.plurals.enc_log_plan, plan.size, srcName, plan.size, changed.size))

        // 3. Место на устройстве для новых объектов.
        val needBytes = changed.sumOf { it.size }
        val usable = try {
            org.rxsync.util.Storage.freeBytes(t.work)
        } catch (e: Exception) {
            Long.MAX_VALUE
        }
        if (usable in 1 until needBytes * 2) {
            t.writeLog(context.getString(R.string.enc_log_no_space, Fmt.bytes(context, needBytes * 2), Fmt.bytes(context, usable)))
            return t.fail(context.getString(R.string.enc_err_no_space))
        }

        // 4. Шифрование изменившихся файлов в объекты stage/<имя источника>/data.
        val reusableBySha = HashMap<String, String>()
        for (e in old.entries) if (e.sha256.isNotEmpty()) reusableBySha[e.sha256] = e.obj
        var processed = 0L
        val newEntries = ArrayList<ArchiveManifest.Entry>(plan.size)
        var newObjects = 0
        var reused = 0
        for (item in plan) {
            if (t.wasStopped()) return t.succeed(stopped = true)
            if (!item.needsWork) {
                val o = item.old!!
                // Объект мог пропасть: архив на новом назначении ещё пуст, а рабочую
                // папку чистили. Тогда файл шифруем заново из источника.
                if (objExists(o.obj)) {
                    newEntries.add(ArchiveManifest.Entry(item.path, item.size, item.mtime, o.sha256, o.obj))
                    continue
                }
                t.writeLog(context.getString(R.string.enc_log_obj_missing, item.path))
            }
            val sha = ArchiveFs.sha256(item.file)
            val candidate = reusableBySha[sha]
            var objName: String? = null
            if (candidate != null) {
                val inStage = File(objectsDir, candidate).exists()
                val onServer = t.toServer && objOnDest(candidate)
                val inLocalArchive = !t.toServer && old.entries.any { it.obj == candidate } &&
                    File(File(File(profile.destination, archiveRel), EncryptTask.DATA_DIR), candidate).exists()
                if (inStage || onServer || inLocalArchive) {
                    objName = candidate
                    reused++
                }
            }
            if (objName == null) {
                val objId = TransitCrypto.hex(TransitCrypto.randomBytes(16))
                val fileId = TransitCrypto.randomBytes(16)
                val dst = File(objectsDir, objId)
                val base = processed
                TransitCrypto.encryptFile(item.file, dst, t.key, fileId) { done ->
                    val total = if (needBytes <= 0) 1 else needBytes
                    val pct = (30 + ((base + done) * 60 / total)).toInt().coerceIn(0, 90)
                    t.listener?.onProgress(pct, "", "", base + done)
                }
                TransitCrypto.wipe(fileId)
                objName = objId
                newObjects++
                reusableBySha[sha] = objId
            }
            processed += item.size
            newEntries.add(ArchiveManifest.Entry(item.path, item.size, item.mtime, sha, objName))
        }
        if (keepMissing) {
            for (e in goneOld) {
                newEntries.add(ArchiveManifest.Entry(e.path, e.size, e.mtime, e.sha256, e.obj))
            }
        }
        // Исключённые фильтром файлы остаются в архиве: исключение их не удаляет.
        for (e in old.entries) {
            if (!excluded.contains(e.path) || !objExists(e.obj)) continue
            newEntries.add(ArchiveManifest.Entry(e.path, e.size, e.mtime, e.sha256, e.obj))
        }
        val newManifest = ArchiveManifest(newEntries.sortedBy { it.path })
        // Уборка на назначении (--delete) — только если в рабочей папке лежат все
        // объекты нового набора: иначе она снесла бы на сервере то, чего нет локально.
        val stageHasAll = stageComplete && newEntries.all { File(objectsDir, it.obj).exists() }
        // Пароль шифрования менялся: индекс (обёртка ключа данных паролем) надо
        // пересобрать и доставить заново, даже если ни один файл не изменился.
        val indexForced = t.pwdChanged
        val indexChanged = indexForced || localManifest == null || oldManifest == null ||
            old != newManifest || !indexFile.exists()
        // Архив на назначении уже ровно такой же — ничего не отправляем.
        val archiveOnDest = remoteManifest != null && remoteManifest == newManifest && !indexForced
        t.writeLog(context.getString(R.string.enc_log_objects, newObjects, reused))
        if (archiveOnDest) t.writeLog(context.getString(R.string.enc_log_archive_same))

        // 5. Уборка рабочей папки объектов: там должны остаться только нужные объекты.
        val referenced = newEntries.map { it.obj }.toHashSet()
        for (f in objectsDir.listFiles() ?: emptyArray()) {
            if (!referenced.contains(f.name)) f.delete()
        }

        // 6. Памятка «как расшифровать» в корне архива (в индекс не входит).
        val noteFile = File(stageDir, t.noteFileName)
        try {
            noteFile.writeText(ArchiveNote.text(archiveRel, Lang.active(context)))
        } catch (e: Exception) {
            Diag.warn("EncryptRunner", e)
        }
        val noteMarker = File(t.work, "note_" + srcName)
        val noteStamp = "${EncryptTask.NOTE_VERSION}:${Lang.active(context)}:$archiveRel"
        val noteDelivered = noteMarker.readTextOrNull() == noteStamp
        val needNote = !archiveOnDest || !noteDelivered

        // 6.1 Новый манифест в рабочую папку.
        if (indexChanged) {
            val sealed = TransitCrypto.sealIndex(newManifest.toJson(), t.key, t.password)
            val part = File(stageDir, ".rxsync-index.part")
            FileOutputStream(part).use { out ->
                out.write(sealed)
                out.fd.sync()
            }
            if (!part.renameTo(indexFile)) {
                indexFile.delete()
                if (!part.renameTo(indexFile)) throw Exception(context.getString(R.string.enc_err_write_index))
            }
        }

        // 7. Доставка в <назначение>/<имя источника>-Encrypted.
        val delivery = EncryptDelivery.deliver(
            t, srcName, objectsDir, indexFile, archiveRel, archiveCanonical,
            archiveOnDest, indexChanged, needNote, noteFile, stageComplete, stageHasAll,
            referenced, deletedPaths
        )
        if (delivery.stop != null) return delivery.stop

        t.listener?.onProgress(95, "", "", needBytes)

        // 8. Удаление незашифрованных данных источника на устройстве — после успеха.
        if (profile.deletePlain) {
            var removed = 0
            for (item in plan) {
                if (item.file.exists() && item.file.delete()) removed++
            }
            ArchiveFs.removeEmptyInside(src)
            t.plainRemoved += removed
            t.writeLog(context.getString(R.string.enc_log_plain_removed, srcName, removed))
        }

        val filesOut = when {
            changed.isNotEmpty() -> changed.size
            !archiveOnDest -> newEntries.size
            else -> 0
        }
        t.totalFiles += filesOut
        t.totalDeleted += delivery.deleted
        t.totalBytes += needBytes
        try {
            noteMarker.parentFile?.mkdirs()
            noteMarker.writeText(noteStamp)
        } catch (e: Exception) {
            Diag.warn("EncryptRunner", e)
        }
        return null
    }
}
