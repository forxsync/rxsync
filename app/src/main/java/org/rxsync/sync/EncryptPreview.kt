package org.rxsync.sync

import android.content.Context
import java.io.File
import org.rxsync.app.R
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Links
import org.rxsync.data.Profile
import org.rxsync.data.Secrets

/** Предпросмотр шифрованного запуска по рабочему индексу архива на устройстве: сколько файлов
 * будет зашифровано, сколько записей убрано из архива и какой объём нужно зашифровать. Содержимое
 * файлов не читается, на сервер ничего не отправляется. */
internal object EncryptPreview {

    class Plan(val files: Int, val bytes: Long, val deleted: Int)

    fun run(context: Context, profile: Profile): SyncOutcome {
        val key = Secrets.encKey(context, profile.id)
        val password = Secrets.encPassword(context, profile.id)
        try {
            if (key.size != 32 || password.isEmpty()) {
                return SyncOutcome(false, context.getString(R.string.enc_err_no_enc_pass))
            }
            val work = EncryptLocalIndex.workDir(context, profile.id)
            val sources = Links.sources(profile).map { File(it.trimEnd('/')) }
            val old = HashMap<String, ArchiveManifest>()
            for (src in sources) {
                if (!src.isDirectory) continue
                val f = File(File(work, "stage/${ArchivePaths.sourceName(src.path)}"), ".rxsync-index")
                if (f.exists()) ArchiveFs.readIndex(f, key)?.let { old[src.path] = it }
            }
            val gone = if (profile.deletePlain && profile.linkLeaderId.isNotEmpty()) {
                LeaderCache.pendingGone(context, profile.linkLeaderId)
            } else {
                emptySet()
            }
            val opts = if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS
            val plan = plan(sources, old, profile.filters, opts, profile.deletePlain, gone)
            return SyncOutcome(true, context.getString(R.string.preview_done), plan.files, plan.deleted, plan.bytes)
        } catch (e: Exception) {
            return SyncOutcome(false, e.message ?: e.javaClass.simpleName)
        } finally {
            TransitCrypto.wipe(key)
            KeystoreSecret.wipe(password)
        }
    }

    /** План по источникам: [old] — прежние индексы архивов по пути источника. */
    fun plan(
        sources: List<File>,
        old: Map<String, ArchiveManifest>,
        filters: List<String>,
        options: List<String>,
        keepMissing: Boolean,
        gone: Set<String>
    ): Plan {
        var files = 0
        var bytes = 0L
        var deleted = 0
        for (src in sources) {
            if (!src.isDirectory) continue
            val name = ArchivePaths.sourceName(src.path)
            val manifest = old[src.path] ?: ArchiveManifest.empty()
            val all = ArrayList<ArchiveFs.PlanItem>()
            ArchiveFs.walkFiles(src, name, all, manifest.byPath())
            val picked = ArrayList<ArchiveFs.PlanItem>(all.size)
            val excluded = HashSet<String>()
            for (item in all) {
                val rel = item.path.removePrefix("$name/")
                if (RsyncFilters.pick(rel, item.size, filters, options)) picked.add(item)
                else excluded.add(item.path)
            }
            for (item in picked) {
                if (item.needsWork) {
                    files++
                    bytes += item.size
                }
            }
            val now = picked.map { it.path }.toHashSet()
            val missing = manifest.entries.filter { !now.contains(it.path) && !excluded.contains(it.path) }
            deleted += if (keepMissing) {
                val prefix = "$name/"
                missing.count { ArchiveArgs.cacheKey(it.path, prefix) in gone }
            } else {
                missing.size
            }
        }
        return Plan(files, bytes, deleted)
    }
}
