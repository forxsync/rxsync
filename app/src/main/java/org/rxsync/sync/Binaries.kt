package org.rxsync.sync

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * Достаёт rsync из assets под ABI устройства в приватную папку.
 * В промежуточных сборках в assets только arm64-v8a; armeabi-v7a добавляется к релизу.
 */
object Binaries {
    private val ABIS = listOf("arm64-v8a")

    fun rsync(context: Context): File? = ensure(context, "rsync")

    /** Нативный helper rxssh: транспорт rsync через SSH (AF_UNIX + SSH exec). */
    fun sshHelper(context: Context): File? = ensure(context, "rxssh")

    /**
     * Исполняемый файл в приватной папке с версией сборки в имени: после обновления
     * приложения исполняемый файл копируется заново, даже если его размер совпал.
     */
    private fun ensure(context: Context, name: String): File? {
        val dir = context.applicationContext.filesDir
        val out = File(dir, name + "_" + versionTag(context))
        val tmp = File(dir, out.name + ".tmp")
        val abi = pickAbi()
        val assetPath = "$abi/$name"
        val expected = try {
            context.assets.open(assetPath).use { sha256(it) }
        } catch (e: Exception) {
            return null
        }
        // Сверяем содержимое, а не только длину: после сбоя питания файл нужной длины
        // мог остаться с нулями или мусором, и по одной длине он считался бы годным навсегда.
        if (out.exists() && out.canExecute() && sha256Of(out) == expected) return out
        return try {
            // Извлечение — во временный файл, сброс на диск, затем переименование:
            // недописанный файл не должен занять место годного.
            context.assets.open(assetPath).use { input ->
                FileOutputStream(tmp).use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                }
            }
            tmp.setExecutable(true, true)
            out.delete()
            if (!tmp.renameTo(out)) {
                tmp.delete()
                return null
            }
            // Прежние копии этого исполняемого файла (старые версии сборки, файлы без версии) — убираем.
            for (f in dir.listFiles() ?: emptyArray()) {
                if (f.name == out.name) continue
                if (f.name == name || f.name.startsWith(name + "_")) f.delete()
            }
            out
        } catch (e: Exception) {
            tmp.delete()
            null
        }
    }

    private fun sha256(input: java.io.InputStream): String {
        val d = java.security.MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            d.update(buf, 0, n)
        }
        return hex(d.digest())
    }

    private fun sha256Of(file: File): String? = try {
        java.io.FileInputStream(file).use { sha256(it) }
    } catch (e: Exception) {
        null
    }

    private fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(String.format("%02x", b.toInt() and 0xFF))
        return sb.toString()
    }

    private fun versionTag(context: Context): String = try {
        val info = context.applicationContext.packageManager
            .getPackageInfo(context.applicationContext.packageName, 0)
        info.versionCode.toString()
    } catch (e: Exception) {
        "0"
    }

    private fun pickAbi(): String {
        val supported = android.os.Build.SUPPORTED_ABIS
        for (a in supported) {
            if (ABIS.contains(a)) return a
        }
        return "arm64-v8a"
    }
}
