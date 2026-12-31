package org.rxsync.net

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import net.schmizz.sshj.transport.kex.MLKEM768
import net.schmizz.sshj.transport.kex.MLKEM768X25519SHA256
import org.rxsync.app.R
import org.rxsync.data.Diag
import org.rxsync.ui.Str

/**
 * Постквантовый обмен ключами SSH: итог последнего подключения по профилю и проба
 * ML-KEM-768 на устройстве.
 *
 * Гибридов два: `mlkem768x25519-sha256` (ML-KEM-768 + X25519) — из sshj, доступен
 * не на каждом устройстве, и `sntrup761x25519-sha512` (NTRU Prime + X25519) — из
 * Bouncy Castle, работает всегда. Проба поднимает провайдер Bouncy Castle и проверяет
 * полный цикл ML-KEM тем же путём, что и обмен sshj: ключевая пара, инкапсуляция,
 * распаковка. Она занимает сотни миллисекунд, поэтому идёт один раз за запуск
 * приложения в отдельном потоке; итог показывают экран профиля и «О приложении».
 */
object SshKex {

    /** Имя гибрида ML-KEM-768 + X25519 (OpenSSH 9.9+, sshj 0.50.0). */
    const val HYBRID = "mlkem768x25519-sha256"

    /** Имя гибрида NTRU Prime + X25519 (IANA; OpenSSH 9.9 и новее). */
    const val SNTRUP = Sntrup761X25519Sha512.IANA_NAME

    /** Прежнее имя того же гибрида (OpenSSH 8.5 и новее). */
    const val SNTRUP_OPENSSH = Sntrup761X25519Sha512.OPENSSH_NAME

    private const val PREFS = "rxsync_ssh_kex"

    @Volatile
    private var available: Boolean? = null

    private val lock = Any()
    private val waiting = ArrayList<(Boolean) -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    /** Итог пробы на устройстве; null — проба ещё не закончилась. */
    fun available(): Boolean? = available

    /** Запускает пробу (один раз) и отдаёт итог в главном потоке. */
    fun probe(done: (Boolean) -> Unit) {
        available?.let {
            main.post { done(it) }
            return
        }
        synchronized(lock) {
            waiting.add(done)
            if (waiting.size > 1) return
        }
        Thread({
            val ok = mlkemWorks()
            available = ok
            val callbacks: List<(Boolean) -> Unit>
            synchronized(lock) {
                callbacks = ArrayList(waiting)
                waiting.clear()
            }
            main.post { callbacks.forEach { it(ok) } }
        }, "rxsync-pq-probe").start()
    }

    /** Полный цикл ML-KEM-768 ключами sshj: ключевая пара, инкапсуляция, распаковка. */
    private fun mlkemWorks(): Boolean = try {
        Ssh.ensureProvider()
        if (!MLKEM768X25519SHA256.isSupported()) {
            false
        } else {
            val kem = MLKEM768()
            val publicKey = kem.generateKeyPair()
            val encapsulated = MLKEM768.encapsulate(publicKey)
            encapsulated.sharedSecret.contentEquals(kem.decapsulate(encapsulated.ciphertext))
        }
    } catch (e: Throwable) {
        Diag.warn("SshKex", e)
        false
    }

    /** Запоминает обмен, выбранный при последнем подключении к host:port. */
    fun remember(context: Context, profileId: String, host: String, port: Int, algorithm: String) {
        if (algorithm.isEmpty()) return
        prefs(context).edit { putString(profileId, "$host:$port|$algorithm") }
    }

    /**
     * Обмен при последнем подключении к этому хосту; null — к этому хосту ещё не
     * подключались. Порт не сверяется: обмен выбирает сервер, а не порт, поэтому
     * после смены порта в профиле пометка остаётся. Запись одна на профиль
     * и относится к хосту последнего подключения.
     */
    fun last(context: Context, profileId: String, host: String): String? {
        val value = prefs(context).getString(profileId, null) ?: return null
        val cut = value.lastIndexOf('|')
        if (cut < 0) return null
        val addr = value.substring(0, cut)
        val colon = addr.lastIndexOf(':')
        val storedHost = if (colon < 0) addr else addr.substring(0, colon)
        if (!storedHost.equals(host, ignoreCase = true)) return null
        return value.substring(cut + 1)
    }

    /**
     * Строка в журнал запуска: какой обмен ключами выбран при подключении. Гибрид
     * с NTRU Prime работает на любом устройстве, поэтому X25519 означает только одно:
     * сервер не предложил ни одного из двух гибридов.
     */
    fun logLine(context: Context, profileId: String, host: String): String? {
        val algorithm = last(context, profileId, host) ?: return null
        return when (algorithm) {
            HYBRID -> Str.get(R.string.ssh_log_kex_hybrid)
            SNTRUP, SNTRUP_OPENSSH -> Str.get(R.string.ssh_log_kex_sntrup, algorithm)
            else -> Str.get(R.string.ssh_log_kex, algorithm)
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
