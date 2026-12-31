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
    internal fun describe(e: Exception): String {
        if (e is FtpClient.FtpException && isLoginRefusal(e.code)) {
            val reply = (e.message ?: "").trim()
            val sb = StringBuilder(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_login_failed))
            if (reply.isNotEmpty()) sb.append(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_login_failed_reply, reply))
            sb.append(org.rxsync.ui.Str.get(org.rxsync.app.R.string.ftp_login_failed_tail))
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
        prompt: FtpClient.FingerprintPrompt? = null,
        legacyOnly: Boolean = false
    ): String? {
        val h = normalizeHost(host)
        if (h.isEmpty()) return org.rxsync.ui.Str.get(org.rxsync.app.R.string.srv_err_no_server)
        val p = if (path.isNullOrEmpty()) "/" else (if (path.startsWith("/")) path else "/$path")
        val client = FtpClient(secure, knownFingerprint, prompt, legacyOnly)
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
        prompt: FtpClient.FingerprintPrompt? = null,
        legacyOnly: Boolean = false
    ): Result {
        val r = Result()
        val h = normalizeHost(host)
        if (h.isEmpty()) {
            r.error = org.rxsync.ui.Str.get(org.rxsync.app.R.string.srv_err_no_server)
            return r
        }
        val p = if (path.isNullOrEmpty()) "/" else (if (path.startsWith("/")) path else "/$path")
        val client = FtpClient(secure, knownFingerprint, prompt, legacyOnly)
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

    /** Путь на сервере в каноническом виде: всегда с ведущим «/». */
    private fun normalizePath(path: String?): String =
        if (path.isNullOrEmpty()) "/" else (if (path.startsWith("/")) path else "/$path")

    /**
     * Соединение с FTP/FTPS-сервером, пока открыто окно обзора: переход по папкам
     * не открывает новое соединение и не повторяет TLS-рукопожатие (на медленном
     * сервере это секунды). Если сервер закрыл соединение, подключение одноразово
     * повторяется; пароль не хранится, а каждый раз читается из [password].
     */
    class Session(
        host: String?,
        port: Int,
        private val user: String,
        private val secure: Boolean,
        knownFingerprint: String?,
        private val prompt: FtpClient.FingerprintPrompt?,
        private val password: () -> CharArray,
        /** Режим совместимости FTPS: только устаревшие TLS 1.1/1.0. */
        private val legacyOnly: Boolean = false
    ) {
        /** Отпечаток сертификата, которому доверяем (обновляется после первого подключения). */
        var fingerprint: String? = knownFingerprint
        var tlsProtocol: String? = null
            private set
        private val hostValue = normalizeHost(host)
        private val portValue = if (port > 0) port else 21
        private var client: FtpClient? = null

        /** Открывает соединение и входит на сервер, если его ещё нет. */
        private fun open() {
            if (client != null) return
            val pass = password()
            val c = FtpClient(secure, fingerprint, prompt, legacyOnly)
            try {
                c.connect(hostValue, portValue)
                c.login(user, pass)
            } catch (e: Throwable) {
                c.close()
                throw e
            } finally {
                java.util.Arrays.fill(pass, '\u0000')
            }
            client = c
            fingerprint = c.fingerprint ?: fingerprint
            tlsProtocol = c.tlsProtocol ?: tlsProtocol
        }

        /** Закрывает текущее соединение (сервер мог его закрыть, пока окно было открыто). */
        private fun reset() {
            try {
                client?.close()
            } catch (ignored: Exception) {
            }
            client = null
        }

        /** Обрыв соединения, а не ответ сервера с отказом (530, 550 и прочие). */
        private fun lost(e: Exception): Boolean =
            e is java.io.IOException && (e !is FtpClient.FtpException || e.code == 421 || e.code == 425)

        @Synchronized
        fun list(path: String): Result {
            val r = Result()
            if (hostValue.isEmpty()) {
                r.error = org.rxsync.ui.Str.get(org.rxsync.app.R.string.srv_err_no_server)
                return r
            }
            val p = normalizePath(path)
            try {
                open()
                val entries = try {
                    client!!.listEntries(p)
                } catch (e: Exception) {
                    if (!lost(e)) throw e
                    reset()
                    open()
                    client!!.listEntries(p)
                }
                r.fingerprint = client!!.fingerprint ?: fingerprint
                r.tlsProtocol = client!!.tlsProtocol ?: tlsProtocol
                r.tlsCipher = client!!.tlsCipher
                for (e in entries) {
                    if (e.dir) r.dirs.add(e.name) else r.files.add(e)
                }
            } catch (e: Exception) {
                r.error = describe(e)
            }
            return r
        }

        /** Создаёт папку на сервере; возвращает текст ошибки или null при успехе. */
        @Synchronized
        fun makeDir(path: String): String? {
            if (hostValue.isEmpty()) return org.rxsync.ui.Str.get(org.rxsync.app.R.string.srv_err_no_server)
            val p = normalizePath(path)
            return try {
                open()
                try {
                    client!!.makeDir(p)
                } catch (e: Exception) {
                    if (!lost(e)) throw e
                    reset()
                    open()
                    client!!.makeDir(p)
                }
                null
            } catch (e: Exception) {
                describe(e)
            }
        }

        @Synchronized
        fun close() {
            reset()
        }
    }
}
