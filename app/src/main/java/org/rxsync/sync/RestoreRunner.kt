package org.rxsync.sync

import android.content.Context
import java.io.File
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile

/** Восстановление шифрованного архива профиля (`<назначение>/<имя>-Encrypted`): что в архиве и
 * расшифровка в выбранную папку. */
object RestoreRunner {

    private const val ARCHIVE_SUFFIX = "-Encrypted"
    const val DATA_DIR = "data"
    const val INDEX_NAME = ".rxsync-index"

    /** Возможный архив профиля: папка `<назначение>/<имя>-Encrypted`. */
    class Candidate(val archiveDir: String, val name: String, val local: Boolean)

    /** Содержимое индекса и время его изменения (мс). */
    class IndexFile(val bytes: ByteArray, val time: Long)

    /** Ход восстановления: общий процент, строка шага, имя файла и этапы скачивания и расшифровки.
     *  */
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
        val sent: Int = 0
    )

    /** Где у профиля может лежать архив: рядом с папкой каждого источника в назначении. */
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
        log: (String) -> Unit,
        /** Только эти файлы архива; null — весь архив. */
        only: List<ArchiveManifest.Entry>? = null
    ): Result = RestoreDecrypt.run(
        context, src, archiveDir, manifest, dataKey, destLocal, destDir, destPath,
        up, skipExisting, listener, log, only
    )
}
