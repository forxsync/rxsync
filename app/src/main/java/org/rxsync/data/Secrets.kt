package org.rxsync.data

import android.content.Context
import android.util.Base64
import org.rxsync.crypto.KeystoreSecret

/**
 * Пароли rsync и FTP по профилям.
 *
 * Значения шифруются ключом Android Keystore (AES-256-GCM) и хранятся только в зашифрованном виде.
 * Открытый текст возвращается в CharArray, который вызывающий код обязан затереть
 * после использования (KeystoreSecret.wipe). Пустой массив — пароля нет.
 */
object Secrets {
    private const val PREFS = "rxsync_secrets"
    private const val RSYNC = "pass_"
    private const val FTP = "ftppass_"
    private const val SSH = "sshpass_"
    private const val RSSH = "rsshpass_"
    private const val KEYPASS = "keypass_"
    private const val ENCKEY = "enckey_"
    private const val ENCPASS = "encpass_"
    private const val ENCPWD_CHANGED = "encpwdchg_"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun rsyncPassword(context: Context, profileId: String): CharArray = read(context, RSYNC + profileId)

    fun ftpPassword(context: Context, profileId: String): CharArray = read(context, FTP + profileId)

    fun hasRsyncPassword(context: Context, profileId: String): Boolean =
        prefs(context).contains(RSYNC + profileId)

    fun hasFtpPassword(context: Context, profileId: String): Boolean =
        prefs(context).contains(FTP + profileId)

    /** Пароль SSH (вход по паролю). */
    fun sshPassword(context: Context, profileId: String): CharArray = read(context, SSH + profileId)

    fun hasSshPassword(context: Context, profileId: String): Boolean =
        prefs(context).contains(SSH + profileId)

    fun setSshPassword(context: Context, profileId: String, value: CharArray) =
        write(context, SSH + profileId, value)

    /** Пароль SSH отдельного подключения для rsync через SSH. */
    fun rsyncSshPassword(context: Context, profileId: String): CharArray = read(context, RSSH + profileId)

    fun hasRsyncSshPassword(context: Context, profileId: String): Boolean =
        prefs(context).contains(RSSH + profileId)

    fun setRsyncSshPassword(context: Context, profileId: String, value: CharArray) =
        write(context, RSSH + profileId, value)

    /** Парольная фраза приватного ключа SSH (хранится по id ключа). */
    fun keyPassphrase(context: Context, keyId: String): CharArray = read(context, KEYPASS + keyId)

    fun hasKeyPassphrase(context: Context, keyId: String): Boolean =
        prefs(context).contains(KEYPASS + keyId)

    fun setKeyPassphrase(context: Context, keyId: String, value: CharArray) =
        write(context, KEYPASS + keyId, value)

    fun removeKeyPassphrase(context: Context, keyId: String) {
        prefs(context).edit().remove(KEYPASS + keyId).apply()
    }

    /** Пустой пароль равнозначен удалению. */
    fun setRsyncPassword(context: Context, profileId: String, value: CharArray) =
        write(context, RSYNC + profileId, value)

    fun setFtpPassword(context: Context, profileId: String, value: CharArray) =
        write(context, FTP + profileId, value)

    /** Ключ данных шифрованного архива профиля (32 байта); пустой массив — ключа нет. */
    fun encKey(context: Context, profileId: String): ByteArray {
        val chars = read(context, ENCKEY + profileId)
        if (chars.isEmpty()) return ByteArray(0)
        val text = String(chars)
        KeystoreSecret.wipe(chars)
        return try {
            Base64.decode(text, Base64.NO_WRAP)
        } catch (e: Exception) {
            ByteArray(0)
        }
    }

    fun hasEncKey(context: Context, profileId: String): Boolean =
        prefs(context).contains(ENCKEY + profileId)

    fun setEncKey(context: Context, profileId: String, key: ByteArray) {
        val chars = Base64.encodeToString(key, Base64.NO_WRAP).toCharArray()
        write(context, ENCKEY + profileId, chars)
        KeystoreSecret.wipe(chars)
    }

    /** Пароль шифрованного архива профиля. */
    fun encPassword(context: Context, profileId: String): CharArray = read(context, ENCPASS + profileId)

    fun hasEncPassword(context: Context, profileId: String): Boolean =
        prefs(context).contains(ENCPASS + profileId)

    fun setEncPassword(context: Context, profileId: String, value: CharArray) {
        write(context, ENCPASS + profileId, value)
        // Пароль шифрования поменялся: индекс архива (обёртка ключа данных) надо
        // пересобрать и заново доставить на назначение, даже если файлы не изменились.
        prefs(context).edit().putBoolean(ENCPWD_CHANGED + profileId, true).apply()
    }

    /** Менялся ли пароль шифрования с прошлой доставки индекса архива. */
    fun encPasswordChanged(context: Context, profileId: String): Boolean =
        prefs(context).getBoolean(ENCPWD_CHANGED + profileId, false)

    fun clearEncPasswordChanged(context: Context, profileId: String) {
        prefs(context).edit().remove(ENCPWD_CHANGED + profileId).apply()
    }

    fun remove(context: Context, profileId: String) {
        prefs(context).edit().remove(RSYNC + profileId).remove(FTP + profileId)
            .remove(SSH + profileId).remove(RSSH + profileId)
            .remove(ENCKEY + profileId).remove(ENCPASS + profileId)
            .remove(ENCPWD_CHANGED + profileId).apply()
    }

    /** Перешифровывает значения, оставшиеся открытым текстом от версий до 0.3.0. */
    fun migrateLegacy(context: Context) {
        val p = prefs(context)
        val edits = p.edit()
        var changed = false
        for (key in p.all.keys) {
            if (!key.startsWith(RSYNC) && !key.startsWith(FTP) &&
                !key.startsWith(SSH) && !key.startsWith(RSSH) && !key.startsWith(KEYPASS) &&
                !key.startsWith(ENCKEY) && !key.startsWith(ENCPASS)
            ) continue
            val raw = p.getString(key, null) ?: continue
            if (KeystoreSecret.isSealed(raw)) continue
            edits.putString(key, KeystoreSecret.seal(raw.toCharArray(), key))
            changed = true
        }
        if (changed) edits.apply()
    }

    private fun write(context: Context, key: String, value: CharArray) {
        if (value.isEmpty()) {
            prefs(context).edit().remove(key).apply()
            return
        }
        val sealed = KeystoreSecret.seal(value, key)
        prefs(context).edit().putString(key, sealed).apply()
    }

    private fun read(context: Context, key: String): CharArray {
        val p = prefs(context)
        val raw = p.getString(key, null) ?: return CharArray(0)
        if (KeystoreSecret.isSealed(raw)) {
            KeystoreSecret.open(raw, key)?.let { return it }
            // Запись старого формата (без AAD): открываем по-старому и сразу перешифровываем
            // с AAD. Так сохраняются пароли и, главное, ключ данных шифрованного архива —
            // без него уже собранный архив не прочитать.
            if (raw.startsWith("enc1:")) {
                val legacy = KeystoreSecret.openLegacy(raw) ?: return CharArray(0)
                try {
                    p.edit().putString(key, KeystoreSecret.seal(legacy, key)).apply()
                } catch (e: Exception) {
                    Diag.warn("Secrets", e)
                }
                return legacy
            }
            return CharArray(0)
        }
        // Значение от старой версии (открытый текст): шифруем и перезаписываем.
        val chars = raw.toCharArray()
        p.edit().putString(key, KeystoreSecret.seal(chars, key)).apply()
        return chars
    }
}
