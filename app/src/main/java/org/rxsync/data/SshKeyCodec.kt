package org.rxsync.data

import android.content.Context
import android.util.Base64
import java.io.ByteArrayOutputStream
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
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.net.Ssh

/** Ключи SSH: разбор текста ключа, отпечаток, импорт и создание Ed25519 (хранилище — в [SshKeys]). */
internal object SshKeyCodec {

    // ---------- разбор / импорт / создание ----------

    internal fun passwordFinder(pass: CharArray?): net.schmizz.sshj.userauth.password.PasswordFinder? {
        if (pass == null || pass.isEmpty()) return null
        return object : net.schmizz.sshj.userauth.password.PasswordFinder {
            override fun reqPassword(resource: net.schmizz.sshj.userauth.password.Resource<*>): CharArray =
                pass.copyOf()

            override fun shouldRetry(resource: net.schmizz.sshj.userauth.password.Resource<*>): Boolean = false
        }
    }

    /** Разбирает приватный ключ (OpenSSH, PEM/PKCS#8, PuTTY). Бросает SshKeyException. */
    internal fun parse(text: String, passphrase: CharArray?, passphraseRequired: String): KeyPair {
        Ssh.ensureProvider()
        if (text.isBlank()) throw SshKeyException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_err_empty))
        val format = try {
            net.schmizz.sshj.userauth.keyprovider.KeyProviderUtil
                .detectKeyFileFormat(StringReader(text), true)
        } catch (e: Exception) {
            throw SshKeyException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_err_parse))
        }
        val provider: net.schmizz.sshj.userauth.keyprovider.FileKeyProvider = when (format) {
            net.schmizz.sshj.userauth.keyprovider.KeyFormat.OpenSSHv1 ->
                com.hierynomus.sshj.userauth.keyprovider.OpenSSHKeyV1KeyFile()
            net.schmizz.sshj.userauth.keyprovider.KeyFormat.OpenSSH ->
                net.schmizz.sshj.userauth.keyprovider.OpenSSHKeyFile()
            net.schmizz.sshj.userauth.keyprovider.KeyFormat.PKCS8 ->
                net.schmizz.sshj.userauth.keyprovider.PKCS8KeyFile()
            net.schmizz.sshj.userauth.keyprovider.KeyFormat.PuTTY ->
                net.schmizz.sshj.userauth.keyprovider.PuTTYKeyFile()
            else -> throw SshKeyException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_err_format))
        }
        return try {
            val finder = passwordFinder(passphrase)
            if (finder != null) provider.init(StringReader(text), finder) else provider.init(StringReader(text))
            KeyPair(provider.public, provider.private)
        } catch (e: SshKeyException) {
            throw e
        } catch (e: Exception) {
            val m = (e.message ?: "").lowercase()
            if (m.contains("passphrase") || m.contains("password") || m.contains("decrypt") ||
                m.contains("bcrypt") || m.contains("kdf")
            ) {
                if (passphrase == null || passphrase.isEmpty()) {
                    throw SshKeyException(passphraseRequired)
                }
                throw SshKeyException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_err_passphrase))
            }
            throw SshKeyException(org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_err_parse))
        }
    }

    /** Отпечаток ключа в формате OpenSSH: SHA256:<base64 без выравнивания>. */
    internal fun fingerprint(pub: PublicKey): String {
        val blob = publicBlob(pub)
        val digest = MessageDigest.getInstance("SHA-256").digest(blob)
        val b64 = Base64.encodeToString(digest, Base64.NO_WRAP or Base64.NO_PADDING)
        return "SHA256:$b64"
    }

    internal fun publicBlob(pub: PublicKey): ByteArray {
        val buf = net.schmizz.sshj.common.Buffer.PlainBuffer()
        buf.putPublicKey(pub)
        return buf.compactData
    }

    /** Публичный ключ в формате OpenSSH: "ssh-ed25519 AAAA...". */
    internal fun publicLine(pub: PublicKey): String {
        val type = net.schmizz.sshj.common.KeyType.fromKey(pub).toString()
        val b64 = Base64.encodeToString(publicBlob(pub), Base64.NO_WRAP)
        return "$type $b64"
    }

    internal fun typeName(pub: PublicKey): String =
        try {
            net.schmizz.sshj.common.KeyType.fromKey(pub).toString()
        } catch (e: Exception) {
            "unknown"
        }

    /**
     * Импортирует ключ из текста. Если такой ключ (по отпечатку) уже есть — возвращает его.
     */
    internal fun importKey(context: Context, name: String, text: String, passphrase: CharArray?): SshKey {
        val kp = parse(text, passphrase, SshKeys.PASSPHRASE_REQUIRED)
        val fp = fingerprint(kp.public)
    SshKeys.findByFingerprint(context, fp)?.let { existing ->
        if (passphrase != null && passphrase.isNotEmpty()) {
            Secrets.setKeyPassphrase(context, existing.id, passphrase)
            }
            return existing
        }
        val id = UUID.randomUUID().toString()
        val sealed = KeystoreSecret.seal(text.toCharArray(), "sshkey:" + id)
        if (passphrase != null && passphrase.isNotEmpty()) {
            Secrets.setKeyPassphrase(context, id, passphrase)
        }
        val key = SshKey(
            id = id,
            name = name.ifBlank { org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_default_name) },
            type = typeName(kp.public),
            publicKey = publicLine(kp.public),
            fingerprint = fp,
            createdAt = System.currentTimeMillis(),
            sealedPrivate = sealed
        )
        SshKeys.save(context, key)
        return key
    }

    /** Создаёт новый ключ Ed25519. Возвращает его метаданные (публичный ключ доступен, приватный — нет). */
    internal fun generate(context: Context, name: String): SshKey {
        val gen = Ed25519KeyPairGenerator()
        gen.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val kp = gen.generateKeyPair()
        val pub = (kp.public as Ed25519PublicKeyParameters).encoded
        val priv = (kp.private as Ed25519PrivateKeyParameters).encoded
        val pem = buildOpenSshEd25519Pem(pub, priv, name)
        return SshKeys.importKey(context, name, pem, null)
    }

    /** Собирает приватный ключ Ed25519 в формате openssh-key-v1 (без шифрования, cipher none). */
    internal fun buildOpenSshEd25519Pem(pub: ByteArray, seed: ByteArray, comment: String): String {
        val out = ByteArrayOutputStream()
        fun putString(bytes: ByteArray) {
            putUInt32(out, bytes.size)
            out.write(bytes)
        }
        fun putStr(s: String) = putString(s.toByteArray(Charsets.UTF_8))

        // Открытый ключ: string "ssh-ed25519" + string pub
        val pubBlob = ByteArrayOutputStream()
        pubBlob.write(byteArrayOf(0, 0, 0, 11))
        pubBlob.write("ssh-ed25519".toByteArray(Charsets.US_ASCII))
        pubBlob.write(byteArrayOf(0, 0, 0, 32))
        pubBlob.write(pub)
        val pubBlobBytes = pubBlob.toByteArray()

        out.write("openssh-key-v1\u0000".toByteArray(Charsets.US_ASCII))
        putStr("none")       // ciphername
        putStr("none")       // kdfname
        putString(ByteArray(0)) // kdfoptions
        putUInt32(out, 1)    // numkeys
        putString(pubBlobBytes)

        // Приватный блок: checkint ×2, ключ, комментарий, выравнивание до 8 байт
        val privBlock = ByteArrayOutputStream()
        val check = SecureRandom().nextInt()
        putUInt32(privBlock, check)
        putUInt32(privBlock, check)
        privBlock.write(byteArrayOf(0, 0, 0, 11))
        privBlock.write("ssh-ed25519".toByteArray(Charsets.US_ASCII))
        privBlock.write(byteArrayOf(0, 0, 0, 32))
        privBlock.write(pub)
        privBlock.write(byteArrayOf(0, 0, 0, 64))
        privBlock.write(seed)
        privBlock.write(pub)
        val commentBytes = comment.toByteArray(Charsets.UTF_8)
        putUInt32(privBlock, commentBytes.size)
        privBlock.write(commentBytes)
        var pad = 1
        while (privBlock.size() % 8 != 0) {
            privBlock.write(pad)
            pad++
        }
        putString(privBlock.toByteArray())

        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        val body = StringBuilder()
        body.append("-----BEGIN OPENSSH PRIVATE KEY-----\n")
        var i = 0
        while (i < b64.length) {
            val end = minOf(i + 70, b64.length)
            body.append(b64, i, end).append('\n')
            i = end
        }
        body.append("-----END OPENSSH PRIVATE KEY-----\n")
        return body.toString()
    }

    internal fun putUInt32(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }
}
