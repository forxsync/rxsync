package org.rxsync.data

import android.content.Context
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringReader
import java.security.KeyPair
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.util.UUID
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.json.JSONArray
import org.json.JSONObject
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.net.Ssh

/** Ошибка ключа SSH с понятным пользователю текстом. */
class SshKeyException(message: String) : Exception(message)

/** Созданный ключ SSH (метаданные). Приватный материал лежит только в зашифрованном виде. */
data class SshKey(
    val id: String,
    val name: String,
    val type: String,
    val publicKey: String,
    val fingerprint: String,
    val createdAt: Long,
    val sealedPrivate: String
) {
    fun toJson(withPrivate: Boolean, passphrase: String? = null): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("name", name)
        o.put("type", type)
        o.put("publicKey", publicKey)
        o.put("fingerprint", fingerprint)
        o.put("createdAt", createdAt)
        if (withPrivate) o.put("privateKey", sealedPrivate)
        if (!passphrase.isNullOrEmpty()) o.put("passphrase", passphrase)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): SshKey = SshKey(
            id = o.optString("id"),
            name = o.optString("name"),
            type = o.optString("type"),
            publicKey = o.optString("publicKey"),
            fingerprint = o.optString("fingerprint"),
            createdAt = o.optLong("createdAt", 0),
            sealedPrivate = o.optString("privateKey", "")
        )
    }
}

/**
 * Хранилище ключей SSH: ssh_keys.json в приватной папке приложения.
 * Приватный ключ сохраняется только зашифрованным ключом Android Keystore (KeystoreSecret),
 * парольная фраза — в Secrets (если была задана).
 */
object SshKeys {
    /** Сообщение разбора: ключ зашифрован, нужна парольная фраза (см. KeyFiles). */
    /** Ключ защищён парольной фразой (строка ресурсов на языке приложения). */
    val PASSPHRASE_REQUIRED: String get() = org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_pass_title)

    private const val FILE_NAME = "ssh_keys.json"
    private val lock = Any()
    private var file: File? = null
    private val keys = ArrayList<SshKey>()

    fun init(context: Context) {
        synchronized(lock) {
            if (file != null) return
            file = File(context.applicationContext.filesDir, FILE_NAME)
            loadLocked()
        }
    }

    private fun loadLocked() {
        keys.clear()
        val f = file ?: return
        if (!f.exists()) return
        try {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { keys.add(SshKey.fromJson(it)) }
            }
        } catch (e: Exception) {
            f.renameTo(File(f.parentFile, FILE_NAME + ".bad"))
        }
    }

    private fun persistLocked() {
        val f = file ?: return
        val arr = JSONArray()
        for (k in keys) arr.put(k.toJson(true))
        val tmp = File(f.parentFile, FILE_NAME + ".tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(f)) {
            f.writeText(arr.toString())
            tmp.delete()
        }
    }

    fun all(context: Context): List<SshKey> = synchronized(lock) {
        init(context)
        ArrayList(keys)
    }

    fun get(context: Context, id: String): SshKey? = synchronized(lock) {
        init(context)
        keys.firstOrNull { it.id == id }
    }

    fun findByFingerprint(context: Context, fingerprint: String): SshKey? = synchronized(lock) {
        init(context)
        keys.firstOrNull { it.fingerprint == fingerprint }
    }

    fun save(context: Context, key: SshKey) {
        synchronized(lock) {
            init(context)
            val i = keys.indexOfFirst { it.id == key.id }
            if (i >= 0) keys[i] = key else keys.add(key)
            persistLocked()
        }
    }

    /** Удаляет ключ и его парольную фразу. Вызывающий код отвечает за проверку занятости ключа. */
    fun remove(context: Context, id: String) {
        synchronized(lock) {
            init(context)
            if (keys.removeAll { it.id == id }) persistLocked()
        }
        Secrets.removeKeyPassphrase(context, id)
    }

    /** Расшифрованный приватный материал ключа (PEM/OpenSSH). Только для загрузки в SSH-клиент. */
    fun privatePem(context: Context, key: SshKey): String? {
        if (key.sealedPrivate.isEmpty()) return null
        var chars = KeystoreSecret.open(key.sealedPrivate, "sshkey:" + key.id)
        if (chars == null && key.sealedPrivate.startsWith("enc1:")) {
            // Ключ сохранён версией до 0.8.47 (без AAD): открываем по-старому и сразу
            // перешифровываем с AAD — потерять приватный ключ нельзя.
            val legacy = KeystoreSecret.openLegacy(key.sealedPrivate)
            if (legacy != null) {
                try {
                    save(context, key.copy(sealedPrivate = KeystoreSecret.seal(legacy, "sshkey:" + key.id)))
                } catch (e: Exception) {
                    Diag.warn("SshKeys", e)
                }
                chars = legacy
            }
        }
        if (chars == null) return null
        return try {
            String(chars)
        } finally {
            KeystoreSecret.wipe(chars)
        }
    }

    // Разбор, импорт и создание ключей — в SshKeyCodec.

    /** Разбирает приватный ключ (OpenSSH, PEM/PKCS#8, PuTTY). Бросает SshKeyException. */
    fun parse(text: String, passphrase: CharArray?): KeyPair =
        SshKeyCodec.parse(text, passphrase, PASSPHRASE_REQUIRED)

    /** Отпечаток ключа в формате OpenSSH: SHA256:<base64 без выравнивания>. */
    fun fingerprint(pub: PublicKey): String = SshKeyCodec.fingerprint(pub)

    /** Публичный ключ в формате OpenSSH: "ssh-ed25519 AAAA...". */
    fun publicLine(pub: PublicKey): String = SshKeyCodec.publicLine(pub)

    /** Импортирует ключ из текста; если такой ключ (по отпечатку) уже есть — возвращает его. */
    fun importKey(context: Context, name: String, text: String, passphrase: CharArray?): SshKey =
        SshKeyCodec.importKey(context, name, text, passphrase)

    /** Создаёт новый ключ Ed25519; возвращает его метаданные. */
    fun generate(context: Context, name: String): SshKey = SshKeyCodec.generate(context, name)
}
