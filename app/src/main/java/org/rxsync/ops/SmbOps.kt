package org.rxsync.ops

import java.io.InputStream
import java.io.OutputStream
import org.rxsync.net.SmbException
import org.rxsync.net.SmbFs

/** Файловые операции на стороне SMB: одно соединение на всё задание. Пароль не хранится, а читается
 * из [password] только на вход. */
class SmbOps(
    host: String?,
    port: Int,
    user: String,
    domain: String,
    private val password: () -> CharArray
) : FileOps {

    private val fs = SmbFs(host, port, user, domain, password)

    private inline fun <T> act(block: (SmbFs) -> T): T = try {
        block(fs)
    } catch (e: Exception) {
        close()
        throw OpsException(SmbFs.describe(e))
    }

    override fun list(path: String): List<OpsEntry> = act { f ->
        val r = f.listRes(path)
        if (r.error != null) throw SmbException(r.error)
        val out = ArrayList<OpsEntry>(r.dirs.size + r.files.size)
        for (d in r.dirs) out.add(OpsEntry(d, dir = true, size = -1L))
        for (x in r.files) out.add(OpsEntry(x.name, dir = false, size = x.size))
        out
    }

    override fun stat(path: String): OpsEntry? = act { f ->
        val e = f.stat(path) ?: return@act null
        OpsEntry(e.name, e.dir, e.size)
    }

    override fun mkdir(path: String) = act { f -> f.mkdir(path) }

    override fun delete(path: String, dir: Boolean) = act { f ->
        if (dir) f.deleteDir(path) else f.deleteFile(path)
    }

    override fun rename(from: String, to: String) = act { f -> f.rename(from, to) }

    override fun openRead(path: String): InputStream = act { f -> f.openRead(path) }

    override fun openWrite(path: String): OutputStream = act { f -> f.openWrite(path) }

    override fun close() {
        fs.close()
    }
}
