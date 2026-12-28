package org.rxsync.sync

import android.content.Context
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Secrets
import org.rxsync.net.Ssh
import org.rxsync.util.Io

/**
 * Найденный архив: сторона (устройство или сервер), папка и индекс. Ключ данных
 * и разобранное описание заполняются, когда архив открыт (ключом устройства или паролем).
 */
class FoundArchive(
    val local: Boolean,
    val archiveDir: String,
    val index: RestoreRunner.IndexFile
) {
    val name: String = archiveDir.trimEnd('/').substringAfterLast('/')
        .removeSuffix("-Encrypted").ifEmpty { archiveDir }
    var manifest: ArchiveManifest? = null
    var dataKey: ByteArray? = null
}

/**
 * Поиск и открытие архивов восстановления: без интерфейса, вызывать из фонового потока.
 * Экран только показывает найденное и спрашивает пароль.
 */
object RestoreArchive {

    /** Папки архивов: сама папка (если это архив) или «*-Encrypted» внутри неё. */
    fun archivesIn(s: RestoreRunner.Session, folder: String): List<Pair<String, RestoreRunner.IndexFile>> {
        val out = ArrayList<Pair<String, RestoreRunner.IndexFile>>()
        val own = s.readIndex(folder)
        if (own != null) {
            out.add(folder.trimEnd('/') to own)
            return out
        }
        val entries = s.listEntries(folder)
            ?: throw RestoreRunner.RestoreError(org.rxsync.ui.Str.get(org.rxsync.app.R.string.restore_err_no_folder, folder))
        for ((name, isDir) in entries) {
            if (!isDir) continue
            val n = name.removePrefix("./").trimEnd('/')
            if (n.isEmpty() || n == "." || n == ".." || n.contains("/")) continue
            // Архив — папка с индексом `.rxsync-index` (обычно с суффиксом -Encrypted).
            val dir = folder.trimEnd('/') + "/" + n
            val idx = s.readIndex(dir) ?: continue
            out.add(dir to idx)
        }
        return out
    }

    /**
     * Описание архива по его индексу. Ключ этого устройства: если архив создан здесь,
     * пароль не нужен и архив сразу открыт.
     */
    fun makeFound(context: Context, profileId: String, local: Boolean, dir: String, idx: RestoreRunner.IndexFile): FoundArchive {
        val f = FoundArchive(local, dir, idx)
        val key = Secrets.encKey(context, profileId)
        if (key.size == 32) {
            val text = TransitCrypto.openIndex(idx.bytes, key)
            val m = if (text != null) ArchiveManifest.fromJson(text) else null
            if (m != null) {
                f.manifest = m
                f.dataKey = key.copyOf()
            }
            TransitCrypto.wipe(key)
        }
        return f
    }

    /** Итог открытия архива паролем. */
    sealed class OpenResult {
        class Opened(val manifest: ArchiveManifest, val key: ByteArray) : OpenResult()
        class Failed(val message: String) : OpenResult()
    }

    /** Открывает индекс архива паролем; пароль затирается. */
    fun openWithPassword(index: ByteArray, password: CharArray): OpenResult {
        return try {
            val res = TransitCrypto.openIndexWithPassword(index, password)
            if (res == null) return OpenResult.Failed(org.rxsync.ui.Str.get(org.rxsync.app.R.string.restore_err_bad_pass))
            val m = ArchiveManifest.fromJson(res.first)
                ?: return OpenResult.Failed(org.rxsync.ui.Str.get(org.rxsync.app.R.string.restore_err_bad_index))
            OpenResult.Opened(m, res.second)
        } catch (e: Exception) {
            OpenResult.Failed(org.rxsync.ui.Str.get(org.rxsync.app.R.string.restore_err_open, (e.message ?: e.javaClass.simpleName)))
        } finally {
            KeystoreSecret.wipe(password)
        }
    }
}

/**
 * Сессии доступа к архиву профиля на время экрана восстановления: локальная и серверная
 * открываются по требованию и переиспользуются, закрываются вместе с экраном.
 */
class RestoreSessions(
    private val context: Context,
    private val profile: org.rxsync.data.Profile,
    /** У профиля есть сервер (архив и папка могут быть на нём). */
    private val hasServer: Boolean
) {
    private var local: RestoreRunner.Session? = null
    private var remote: RestoreRunner.Session? = null

    /** Сессия нужной стороны; на устройстве — всегда, на сервере — если сервер настроен. */
    fun forSide(local: Boolean, prompt: Ssh.HostKeyPrompt, log: (String) -> Unit): RestoreRunner.Session {
        if (local) {
            this.local?.let { return it }
            val s = RestoreRunner.Session(context, profile, prompt, log, true)
            this.local = s
            return s
        }
        if (!hasServer) throw RestoreRunner.RestoreError(org.rxsync.ui.Str.get(org.rxsync.app.R.string.srv_err_no_server_profile))
        remote?.let { return it }
        val s = RestoreRunner.Session(context, profile, prompt, log, false)
        remote = s
        return s
    }

    /** Останавливает текущую работу обеих сессий (кнопка «Стоп»). */
    fun cancelAll() {
        local?.cancel()
        remote?.cancel()
    }

    /** Новый запуск после остановки: сессии снова готовы к работе. */
    fun resetCancel() {
        local?.resetCancel()
        remote?.resetCancel()
    }

    /** Закрывает сессии (экран закрывается). */
    fun closeAll() {
        val a = local
        val b = remote
        local = null
        remote = null
        for (s in listOf(a, b)) {
            if (s == null) continue
            s.cancel()
            Io.close { s.close() }
        }
    }
}
