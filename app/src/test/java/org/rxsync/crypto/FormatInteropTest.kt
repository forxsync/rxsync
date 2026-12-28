package org.rxsync.crypto

import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Совместимость формата RXSE1/RXSI с эталонным расшифровщиком
 * `tools/rxsync-decrypt.py` (Python 3, cryptography + argon2-cffi).
 *
 * Направления:
 *  1. архив, записанный приложением (TransitCrypto), читается Python-скриптом;
 *  2. архив, записанный Python-скриптом по docs/Формат-архива.md, читается приложением.
 *
 * Без python3 и библиотек тест пропускается (Assume) — на CI его нет.
 */
class FormatInteropTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** Корень проекта: ищем вверх по папке с tools/rxsync-decrypt.py. */
    private fun repoRoot(): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "tools/rxsync-decrypt.py").isFile) return dir
            dir = dir.parentFile
        }
        return null
    }

    private fun pythonReady(): Boolean = try {
        val p = ProcessBuilder("python3", "-c", "import cryptography, argon2.low_level")
            .redirectErrorStream(true).start()
        p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0
    } catch (e: Exception) {
        false
    }

    private fun runPython(code: String): String {
        val p = ProcessBuilder("python3", "-c", code).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor(120, TimeUnit.SECONDS)) { "python3 не завершился" }
        check(p.exitValue() == 0) { "python3 упал: $out" }
        return out
    }

    @Test
    fun pythonScriptReadsAppArchive() {
        val root = repoRoot() ?: return
        Assume.assumeTrue("нет python3 с cryptography/argon2 — пропущен", pythonReady())

        // Архив, как его пишет приложение: один файл в data/obj1, индекс с паролем.
        val archive = tmp.newFolder("arch")
        val plain = "hello world\n".toByteArray(Charsets.UTF_8)
        val src = tmp.newFile("plain.txt").apply { writeBytes(plain) }
        val dataDir = File(archive, "data").apply { mkdirs() }
        val objFile = File(dataDir, "obj1")
        val dataKey = TransitCrypto.newDataKey()
        val sha = TransitCrypto.encryptFile(src, objFile, dataKey, ByteArray(16) { 1 })
        val mtime = 1700000000000L
        val manifestJson =
            """{"v":1,"files":[{"p":"docs/a.txt","s":${plain.size},"m":$mtime,"h":"$sha","o":"obj1"}]}"""
        val index = TransitCrypto.sealIndex(manifestJson, dataKey, "interop-pass".toCharArray())
        File(archive, ".rxsync-index").writeBytes(index)

        val out = tmp.newFile("out.txt").absolutePath
        val code = """
import importlib.util
spec = importlib.util.spec_from_file_location("rxd", ${'"'}${root.absolutePath}/tools/rxsync-decrypt.py${'"'})
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)
data = open(${'"'}${File(archive, ".rxsync-index").absolutePath}${'"'}, "rb").read()
manifest, key = m.open_index(data, "interop-pass")
e = manifest["files"][0]
m.decrypt_object(${'"'}${objFile.absolutePath}${'"'}, ${'"'}$out${'"'}, key, e["h"])
print(open(${'"'}$out${'"'}, "rb").read().decode(), end="")
"""
        val result = runPython(code)
        assertEquals("python-скрипт должен расшифровать файл приложения", "hello world\n", result)
    }

    @Test
    fun appReadsPythonWrittenArchive() {
        Assume.assumeTrue("нет python3 с cryptography/argon2 — пропущен", pythonReady())

        // Python пишет индекс и объект строго по docs/Формат-архива.md.
        val archive = tmp.newFolder("arch-py")
        val indexPath = File(archive, ".rxsync-index").absolutePath
        val objPath = File(archive, "data").apply { mkdirs() }.resolve("obj1").absolutePath
        val plain = "from python: 12345\n".toByteArray(Charsets.UTF_8)
        val plainB64 = java.util.Base64.getEncoder().encodeToString(plain)
        val code = """
import base64, hashlib, json, os, struct
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from argon2.low_level import Type, hash_secret_raw

password = b"interop-pass"
salt = bytes(range(16))
mem, iters, par = 64 * 1024, 3, 1
kek = hash_secret_raw(secret=password, salt=salt, time_cost=iters, memory_cost=mem,
                      parallelism=par, hash_len=32, type=Type.ID, version=19)
data_key = bytes(range(32))
wrapped_nonce = bytes(range(12))
wrapped = wrapped_nonce + AESGCM(kek).encrypt(wrapped_nonce, data_key, None)
head = b"RXSI" + bytes([1]) + struct.pack(">III", mem, iters, par) + salt + wrapped
body_nonce = bytes(range(12, 24))
plain_txt = json.dumps({"v": 1, "files": [{"p": "docs/b.txt", "s": 19, "m": 1700000000000, "h": hashlib.sha256(base64.b64decode(${'"'}$plainB64${'"'})).hexdigest(), "o": "obj1"}]}).encode()
index = head + body_nonce + AESGCM(data_key).encrypt(body_nonce, plain_txt, head)
open(${'"'}$indexPath${'"'}, "wb").write(index)

obj_head = b"RXSE1" + bytes([1]) + bytes(range(16)) + bytes(range(8)) + struct.pack(">I", 262144) + bytes([0])
nonce = bytes(range(8)) + struct.pack(">I", 0)
ct = AESGCM(data_key).encrypt(nonce, base64.b64decode(${'"'}$plainB64${'"'}), obj_head + struct.pack(">IB", 0, 1))
os.makedirs(os.path.dirname(${'"'}$objPath${'"'}), exist_ok=True)
open(${'"'}$objPath${'"'}, "wb").write(obj_head + struct.pack(">I", len(ct)) + ct)
print("written")
"""
        assertEquals("written", runPython(code).trim())

        // Приложение открывает этот архив.
        val opened = TransitCrypto.openIndexWithPassword(
            File(indexPath).readBytes(), "interop-pass".toCharArray()
        )
        assertTrue("индекс от python должен открыться", opened!!.first.contains("docs/b.txt"))
        val out = tmp.newFile("dec.bin")
        TransitCrypto.decryptFile(File(objPath), out, opened.second, null)
        assertArrayEquals("объект от python должен расшифроваться", plain, out.readBytes())
    }
}
