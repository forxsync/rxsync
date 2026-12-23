package org.rxsync.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.security.KeyStore
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Шифрование секретов на устройстве ключом Android Keystore (AES-256-GCM).
 * Ключ не покидает устройство; при удалении приложения исчезает вместе с ним.
 * Формат значения: "enc2:" + base64(IV(12) || шифртекст с тегом).
 * Имя поля ([aad]) входит в AAD шифртекста: значение нельзя переставить на место
 * другого поля — оно там не расшифруется. Записи старого формата "enc1:" (без AAD)
 * не открываются: после обновления сохранённые пароли нужно ввести заново.
 */
object KeystoreSecret {

    private const val ALIAS = "rxsync_secrets_v1"
    private const val PREFIX = "enc2:"
    private const val OLD_PREFIX = "enc1:"
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    fun isSealed(value: String?): Boolean =
        value != null && (value.startsWith(PREFIX) || value.startsWith(OLD_PREFIX))

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    /**
     * Шифрует значение. [aad] — имя поля (например, ключ настройки или id профиля):
     * при расшифровке должно совпадать. Открытый текст после вызова не остаётся
     * ни на диске, ни в возвращаемом значении.
     */
    fun seal(plain: CharArray, aad: String): String {
        var bytes: ByteArray? = null
        try {
            bytes = charsToUtf8(plain)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            val iv = cipher.iv
            val ct = cipher.doFinal(bytes)
            val out = ByteArray(iv.size + ct.size)
            System.arraycopy(iv, 0, out, 0, iv.size)
            System.arraycopy(ct, 0, out, iv.size, ct.size)
            return PREFIX + Base64.encodeToString(out, Base64.NO_WRAP)
        } finally {
            bytes?.let { wipe(it) }
        }
    }

    /**
     * Расшифровывает значение. Возвращает null, если значение повреждено или ключ недоступен
     * (например, после переноса данных на другое устройство).
     */
    fun open(sealed: String, aad: String): CharArray? {
        if (!sealed.startsWith(PREFIX)) return null
        var bytes: ByteArray? = null
        try {
            val raw = Base64.decode(sealed.substring(PREFIX.length), Base64.NO_WRAP)
            if (raw.size <= IV_LEN) return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, raw, 0, IV_LEN))
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            bytes = cipher.doFinal(raw, IV_LEN, raw.size - IV_LEN)
            return utf8ToChars(bytes)
        } catch (e: Exception) {
            return null
        } finally {
            bytes?.let { wipe(it) }
        }
    }

    /**
     * Открывает запись старого формата "enc1:" (без AAD). Только для разовой миграции:
     * вызывающий код сразу перешифровывает значение через [seal] с AAD.
     */
    fun openLegacy(sealed: String): CharArray? {
        if (!sealed.startsWith(OLD_PREFIX)) return null
        var bytes: ByteArray? = null
        try {
            val raw = Base64.decode(sealed.substring(OLD_PREFIX.length), Base64.NO_WRAP)
            if (raw.size <= IV_LEN) return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, raw, 0, IV_LEN))
            bytes = cipher.doFinal(raw, IV_LEN, raw.size - IV_LEN)
            return utf8ToChars(bytes)
        } catch (e: Exception) {
            return null
        } finally {
            bytes?.let { wipe(it) }
        }
    }

    fun wipe(a: CharArray) {
        Arrays.fill(a, '\u0000')
    }

    fun wipe(a: ByteArray) {
        Arrays.fill(a, 0.toByte())
    }

    private fun charsToUtf8(chars: CharArray): ByteArray {
        val enc = Charsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val bb = ByteBuffer.allocate(chars.size * 4 + 8)
        enc.encode(CharBuffer.wrap(chars), bb, true)
        enc.flush(bb)
        bb.flip()
        val out = ByteArray(bb.remaining())
        bb.get(out)
        wipe(bb.array())
        return out
    }

    private fun utf8ToChars(bytes: ByteArray): CharArray {
        val dec = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val cb = CharBuffer.allocate(bytes.size + 1)
        dec.decode(ByteBuffer.wrap(bytes), cb, true)
        dec.flush(cb)
        cb.flip()
        val out = CharArray(cb.remaining())
        cb.get(out)
        if (cb.hasArray()) wipe(cb.array())
        return out
    }
}
