package org.rxsync.net

/** Просмотр каталогов на сервере по FTP/FTPS. */
object FtpLs {

    class Result {
        val dirs = ArrayList<String>()
        val files = ArrayList<FtpClient.Entry>()
        var error: String? = null
        var fingerprint: String? = null
        var tlsProtocol: String? = null
        var tlsCipher: String? = null
    }

    /** Отказ входа: коды 530 (неверный логин или пароль), 503, 430. */
    private fun isLoginRefusal(code: Int): Boolean = code == 530 || code == 503 || code == 430

    /** Текст ошибки для пользователя: отказ входа — понятной фразой с ответом сервера. */
    private fun describe(e: Exception): String {
        if (e is FtpClient.FtpException && isLoginRefusal(e.code)) {
            val reply = (e.message ?: "").trim()
            val sb = StringBuilder("Не удалось войти на FTP-сервер: неверный логин или пароль")
            if (reply.isNotEmpty()) sb.append(" (ответ сервера: ").append(reply).append(")")
            sb.append(". Проверьте логин и пароль; у разных папок на одном сервере могут быть разные логины.")
            return sb.toString()
        }
        var msg: String = e.message ?: e.javaClass.simpleName
        if (msg.isBlank()) msg = e.javaClass.simpleName
        return if (msg.length > 200) msg.substring(0, 200) + "…" else msg
    }

    fun normalizeHost(host: String?): String {
        val h0 = (host ?: "").trim()
        var h = h0
        if (h.startsWith("ftp://", ignoreCase = true)) h = h.substring(6)
        while (h.endsWith("/")) h = h.substring(0, h.length - 1)
        return h
    }

    fun parentOf(path: String?): String {
        val src = path ?: return "/"
        if (src.isEmpty() || src == "/") return "/"
        var p = src
        while (p.length > 1 && p.endsWith("/")) p = p.substring(0, p.length - 1)
        val idx = p.lastIndexOf('/')
        return if (idx <= 0) "/" else p.substring(0, idx)
    }

    fun join(base: String?, name: String): String {
        val b = if (base.isNullOrEmpty()) "/" else base
        return if (b.endsWith("/")) b + name else "$b/$name"
    }

    /** Создаёт папку [path] на сервере. Возвращает текст ошибки или null при успехе. */
    fun createDir(
        host: String?,
        port: Int,
        user: String,
        pass: CharArray,
        path: String?,
        secure: Boolean,
        knownFingerprint: String?,
        prompt: FtpClient.FingerprintPrompt? = null
    ): String? {
        val h = normalizeHost(host)
        if (h.isEmpty()) return "Не указан сервер"
        val p = if (path.isNullOrEmpty()) "/" else (if (path.startsWith("/")) path else "/$path")
        val client = FtpClient(secure, knownFingerprint, prompt)
        return try {
            client.connect(h, if (port > 0) port else 21)
            client.login(user, pass)
            client.makeDir(p)
            null
        } catch (e: Exception) {
            describe(e)
        } finally {
            client.close()
        }
    }

    /**
     * Листинг каталога [path].
     * @param secure true — FTPS (AUTH TLS); false — обычный FTP.
     * @param knownFingerprint сохранённый отпечаток сертификата ("" — спросить при первом подключении).
     * @param prompt подтверждение сертификата нового FTPS-сервера (показывается пользователю).
     */
    fun list(
        host: String?,
        port: Int,
        user: String,
        pass: CharArray,
        path: String?,
        secure: Boolean,
        knownFingerprint: String?,
        prompt: FtpClient.FingerprintPrompt? = null
    ): Result {
        val r = Result()
        val h = normalizeHost(host)
        if (h.isEmpty()) {
            r.error = "Не указан сервер"
            return r
        }
        val p = if (path.isNullOrEmpty()) "/" else (if (path.startsWith("/")) path else "/$path")
        val client = FtpClient(secure, knownFingerprint, prompt)
        try {
            client.connect(h, if (port > 0) port else 21)
            client.login(user, pass)
            r.fingerprint = client.fingerprint
            r.tlsProtocol = client.tlsProtocol
            r.tlsCipher = client.tlsCipher
            for (e in client.listEntries(p)) {
                if (e.dir) r.dirs.add(e.name) else r.files.add(e)
            }
            return r
        } catch (e: Exception) {
            r.error = describe(e)
            return r
        } finally {
            client.close()
        }
    }
}
