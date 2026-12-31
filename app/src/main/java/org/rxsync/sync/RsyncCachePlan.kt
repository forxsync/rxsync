package org.rxsync.sync

import android.content.Context
import java.io.File
import org.rxsync.app.R
import org.rxsync.data.Profile

/**
 * Выборка по списку файлов у связанного профиля: если ведущий шифрует и удаляет
 * открытую копию, назначение ведущего пусто — сверяемся со списком файлов на сервере
 * (`rsync --list-only`) и качаем только изменившееся. Здесь же — обновление списка
 * после запуска и отметка файлов, пропавших с сервера.
 */
internal object RsyncCachePlan {

    /** План выборки: какие задания и с какими списками файлов выполнять. */
    class Plan(initialJobs: List<RsyncRunner.Job>) {
        /** Ведущий связанной пары, у которого включён кэш ([LeaderCache.active]). */
        var active: Boolean = false
        /** План выборки построен (список файлов с сервера получен полностью). */
        var planned: Boolean = false
        /** Список файлов на сервере после этой выборки (для сохранения). */
        var cache: Map<String, LeaderCache.Item>? = null
        /** Список файлов до выборки (для отметки пропавших). */
        var prev: Map<String, LeaderCache.Item>? = null
        /** Временные списки файлов для `--files-from` (удаляются после запуска). */
        val listFiles = ArrayList<File>()
        /** Задания запуска и путь временного списка файлов (null — обычный запуск). */
        var jobs: List<Pair<RsyncRunner.Job, String?>> = initialJobs.map { it to null }
        /** Сколько лишних локальных файлов удалить (при включённом --delete). */
        var deleted: Int = 0
    }

    /** Строит план по списку файлов на сервере; при сбое оставляет обычный запуск. */
    fun fill(
        plan: Plan,
        context: Context,
        profile: Profile,
        rsync: File,
        jobs: List<RsyncRunner.Job>,
        isSsh: Boolean,
        helperCmd: String?,
        pass: CharArray,
        journal: RsyncJournal
    ) {
        plan.active = LeaderCache.active(context, profile)
        if (!plan.active) return
        val cache = LeaderCache.load(context, profile.id)
        plan.prev = cache ?: return
        val planned = ArrayList<Pair<RsyncRunner.Job, String?>>()
        val newCache = HashMap<String, LeaderCache.Item>()
        var failed = false
        val delEnabled = (if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS).contains("--delete")
        for ((jidx, job) in jobs.withIndex()) {
            if (RsyncRunner.stoppedIds.contains(profile.id)) {
                failed = true
                break
            }
            val name = job.targetArg.trimEnd('/').substringAfterLast('/')
            val listArgs = ArrayList<String>()
            listArgs.add(rsync.absolutePath)
            listArgs.add("--list-only")
            listArgs.add("-r")
            listArgs.add("-8")
            if (isSsh) {
                listArgs.add("-e")
                listArgs.add(helperCmd ?: "")
                val remotePath = profile.sshRsyncPath.trim()
                if (remotePath.isNotEmpty() && remotePath != "rsync") {
                    listArgs.add("--rsync-path=$remotePath")
                }
            } else {
                listArgs.add("--port=${profile.port}")
            }
            listArgs.add(job.sourceArg)
            journal.write(context.getString(R.string.rs_log_list_server, job.sourceArg))
            val process = RsyncProcess.start(
                listArgs,
                context.filesDir,
                if (pass.isNotEmpty()) String(pass) else null
            )
            RsyncRunner.running[profile.id] = process
            val serverFiles = HashMap<String, LeaderCache.Item>()
            RsyncProcess.readLines(process, { RsyncRunner.stoppedIds.contains(profile.id) }) { line ->
                val e = LeaderCache.parseListLine(line)
                if (e == null) {
                    journal.write(line)
                    return@readLines
                }
                if (e.isDir) return@readLines
                serverFiles[e.path] = LeaderCache.Item(e.size, e.mtimeSec)
            }
            val listCode = process.waitFor()
            RsyncRunner.running.remove(profile.id)
            if (RsyncRunner.stoppedIds.contains(profile.id)) {
                failed = true
                break
            }
            if (listCode != 0) {
                journal.write(context.getString(R.string.rs_log_list_failed, listCode))
                failed = true
                break
            }
            val toGet = ArrayList<String>()
            var skippedNewline = 0
            for ((rel, e) in serverFiles) {
                val key = "$name/$rel"
                val c = cache[key]
                if (c == null || c.size != e.size || c.mtimeSec != e.mtimeSec) {
                    // Список файлов для rsync — по одному пути на строку: имя
                    // с переводом строки его сломает, такие пропускаем.
                    if (rel.contains('\n') || rel.contains('\r')) skippedNewline++
                    else toGet.add(rel)
                }
                if (!rel.contains('\n') && !rel.contains('\r')) newCache[key] = e
            }
            if (skippedNewline > 0) {
                journal.write(context.getString(R.string.rs_log_newline_skipped, skippedNewline))
            }
            if (delEnabled) {
                val localDir = File(profile.destination, name)
                plan.deleted += RsyncArgs.deleteExtraneous(localDir, "", serverFiles.keys)
            }
            if (toGet.isEmpty()) continue
            val lf = File(context.filesDir, "from_${profile.id}_$jidx.txt")
            toGet.sort()
            lf.writeText(toGet.joinToString("\n") + "\n")
            plan.listFiles.add(lf)
            planned.add(job to lf.absolutePath)
        }
        if (!failed) {
            plan.jobs = planned
            plan.planned = true
            plan.cache = newCache
        }
    }

    /** Обновляет список файлов после запуска: при успехе, иначе очищает его. */
    fun save(
        plan: Plan,
        context: Context,
        profile: Profile,
        jobs: List<RsyncRunner.Job>,
        wasStopped: Boolean,
        stopped: Boolean,
        failedCode: Int,
        isSsh: Boolean,
        sshFailure: String?
    ) {
        if (!plan.active) return
        if (!wasStopped && !stopped && failedCode < 0 && !(isSsh && sshFailure != null)) {
            val pc = plan.cache
            if (plan.planned && pc != null) {
                LeaderCache.save(context, profile.id, pc, profile)
                // Файлы, пропавшие с сервера, — удаление пользователем: сообщаем связанному
                // профилю, чтобы он убрал их и из шифрованного архива. Смотрим только папки,
                // которые синхронизируются сейчас: если папку убрали из источников или пути
                // поменяли, её архив остаётся как есть.
                val prev = plan.prev
                if (prev != null) {
                    val names = jobs.map { it.targetArg.trimEnd('/').substringAfterLast('/') }
                    val goneKeys = prev.keys.filter { k -> names.any { k.startsWith("$it/") } }.toSet()
                    LeaderCache.recordGone(context, profile.id, goneKeys, pc.keys)
                }
            } else {
                val names = jobs.map { it.targetArg.trimEnd('/').substringAfterLast('/') }
                LeaderCache.saveWalk(context, profile.id, names, profile.destination, profile)
            }
        } else {
            LeaderCache.clear(context, profile.id)
        }
    }
}
