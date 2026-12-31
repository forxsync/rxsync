package org.rxsync.sync

import android.content.Context
import java.io.File
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile

/**
 * Восстановление шифрованного архива профиля (`<назначение>/<имя>-Encrypted`):
 * показать, что в архиве, и расшифровать файлы в выбранную папку.
 *
 * Архив читается по тем же правилам, что и при шифровании: индекс `.rxsync-index`
 * и объекты из `data/` лежат на устройстве (направление «Только на устройстве») или на
 * сервере профиля (rsync-демон или rsync через SSH). Объекты с сервера скачиваются по
 * одному во временную папку и сразу удаляются после расшифровки; файлы пишутся через
 * `.part` с проверкой SHA-256 из индекса.
 *
 * Доступ к архиву — в [RestoreSession], расшифровка — в [RestoreDecrypt].
 */
object RestoreRunner {

    private const val ARCHIVE_SUFFIX = "-Encrypted"
    const val DATA_DIR = "data"
    const val INDEX_NAME = ".rxsync-index"

    /** Возможный архив профиля: папка `<назначение>/<имя>-Encrypted`. */
    class Candidate(val archiveDir: String, val name: String, val local: Boolean)

    /** Содержимое индекса и время его изменения (мс). */
    class IndexFile(val bytes: ByteArray, val time: Long)

    /**
     * Ход восстановления: [percent] — общий (0–100), [text] — строка о текущем шаге
     * («Файл 21 из 35», «Отправка на сервер…»), [name] — имя текущего файла (может быть пустым),
     * [download] — скачивание объекта с сервера (0–100, −1 — архив на устройстве или этапа нет),
     * [decrypt] — расшифровка (0–100, −1 — этапа нет).
     */
    class Progress(
        val percent: Int,
        val text: String,
        val name: String,
        val download: Int,
        val decrypt: Int
    )

    interface Listener {
        fun onProgress(p: Progress)
    }

    class RestoreError(message: String) : Exception(message)

    /** Итог восстановления. */
    data class Result(
        val restored: Int,
        val skipped: Int,
        val missing: Int,
        val failed: Int,
        val bytes: Long,
        val stopped: Boolean,
        /** Сколько файлов реально передано на сервер (при восстановлении на сервер). */
        val sent: Int = 0
    )

    /**
     * Где у профиля может лежать архив: рядом с папкой каждого источника в назначении.
     * У связанного профиля источник — назначение ведущего. Шифрование при этом может быть
     * уже выключено: архив мог остаться с прошлых запусков.
     */
    fun candidates(profile: Profile): List<Candidate> {
        val dest = profile.destination.trim().trimEnd('/')
        if (dest.isEmpty()) return emptyList()
        val local = profile.direction != Direction.TO_SERVER
        val names = LinkedHashSet<String>()
        val srcs = if (profile.linkLeaderId.isNotEmpty()) Links.sources(profile) else profile.sources
        for (s in srcs) {
            val n = ArchivePaths.sourceName(s)
            if (n.isNotEmpty()) names.add(n)
        }
        return names.map { n -> Candidate("$dest/$n$ARCHIVE_SUFFIX", n, local) }
    }

    /** Расшифровывает файлы архива (см. [RestoreDecrypt.run]). */
    fun restore(
        context: Context,
        src: RestoreSession,
        archiveDir: String,
        manifest: ArchiveManifest,
        dataKey: ByteArray,
        destLocal: Boolean,
        destDir: File?,
        destPath: String?,
        up: RestoreSession?,
        skipExisting: Boolean,
        listener: Listener?,
        log: (String) -> Unit
    ): Result = RestoreDecrypt.run(
        context, src, archiveDir, manifest, dataKey, destLocal, destDir, destPath,
        up, skipExisting, listener, log
    )
}
