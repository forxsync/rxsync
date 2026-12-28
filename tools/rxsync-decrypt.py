#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
rxsync-decrypt.py — эталонный расшифровщик шифрованного архива Rxsync.

Архив Rxsync — это папка «<имя>-Encrypted» на сервере или на устройстве:
  .rxsync-index   зашифрованный индекс (список файлов: путь, размер, время, SHA-256, объект)
  data/<имя>      зашифрованные объекты (куски файлов)

Формат описан в docs/Формат-архива.md репозитория Rxsync (есть переводы:
 docs/Archive-format.md — английский, docs/归档格式.md — китайский).
Этот скрипт читает архив и расшифровывает файлы в указанную папку. Архив не изменяется.

Как пользоваться (Python 3.8+):
  pip install cryptography argon2-cffi
  python3 rxsync-decrypt.py <папка-архива> <куда-положить-файлы>

Пароль архива скрипт спросит сам (тот, что задавали при включении шифрования в Rxsync).
Уже восстановленные файлы (совпали размер и время) пропускаются; --force — перезаписать.

Скрипт написан для Rxsync, лицензия GPL-3.0-only.
"""

import argparse
import getpass
import hashlib
import json
import os
import struct
import sys

INDEX_NAME = ".rxsync-index"
DATA_DIR = "data"

IDX_MAGIC = b"RXSI"
IDX_VERSION = 1
IDX_FIXED = 4 + 1 + 4 + 4 + 4 + 16          # magic, версия, mem, iter, par, соль
WRAPPED_LEN = 12 + 32 + 16                  # nonce + ключ данных с тегом GCM
IDX_HEADER = IDX_FIXED + WRAPPED_LEN        # 93 байта — заголовок индекса (он же AAD)

MAX_KDF_MEM_KIB = 1024 * 1024
MAX_KDF_ITERS = 16
MAX_KDF_PAR = 4

OBJ_MAGIC = b"RXSE1"
OBJ_VERSION = 1
OBJ_HEADER_LEN = 5 + 1 + 16 + 8 + 4 + 1     # 35 байт


def fail(message):
    print("Ошибка: " + message, file=sys.stderr)
    sys.exit(1)


def load_libs():
    try:
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM  # noqa: F401
        import argon2.low_level  # noqa: F401
    except ImportError as e:
        fail(
            "не хватает библиотек Python (" + str(e) + ").\n"
            "Установите их: pip install cryptography argon2-cffi"
        )


def argon2id(password, salt, mem_kib, iters, par):
    from argon2.low_level import Type, hash_secret_raw

    return hash_secret_raw(
        secret=password.encode("utf-8"),
        salt=salt,
        time_cost=iters,
        memory_cost=mem_kib,
        parallelism=par,
        hash_len=32,
        type=Type.ID,
        version=19,
    )


def open_index(data, password):
    """Возвращает (манифест-словарь, ключ данных 32 байта)."""
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM

    if len(data) <= IDX_HEADER + 12:
        fail("индекс архива слишком короткий или повреждён")
    if data[:4] != IDX_MAGIC:
        fail("файл " + INDEX_NAME + " — не индекс архива Rxsync")
    if data[4] != IDX_VERSION:
        fail("версия индекса архива не поддерживается: " + str(data[4]))
    mem, iters, par = struct.unpack(">III", data[5:17])
    if mem <= 0 or iters <= 0 or par <= 0:
        fail("в индексе недопустимые параметры ключа")
    if mem > MAX_KDF_MEM_KIB or iters > MAX_KDF_ITERS or par > MAX_KDF_PAR:
        fail("в индексе недопустимые параметры ключа (слишком большие)")
    salt = data[17:33]
    wrapped = data[33:IDX_HEADER]
    header = data[:IDX_HEADER]
    body = data[IDX_HEADER:]
    nonce = body[:12]
    ct = body[12:]

    kek = argon2id(password, salt, mem, iters, par)
    try:
        data_key = AESGCM(kek).decrypt(wrapped[:12], wrapped[12:], None)
    except Exception:
        fail("неверный пароль архива")
    try:
        plain = AESGCM(data_key).decrypt(nonce, ct, header)
    except Exception:
        fail("не удалось открыть индекс: он повреждён или пароль не подходит")
    try:
        manifest = json.loads(plain.decode("utf-8"))
    except Exception:
        fail("индекс архива повреждён (не читается список файлов)")
    if not isinstance(manifest, dict) or not isinstance(manifest.get("files"), list):
        fail("индекс архива повреждён (нет списка файлов)")
    return manifest, data_key


def safe_rel(path):
    """Путь из индекса можно писать в папку назначения? Только относительный, без «..»."""
    if not path or path.startswith("/") or "\x00" in path:
        return False
    for part in path.split("/"):
        if part in ("", ".", ".."):
            return False
    return True


def decrypt_object(src_path, dst_path, data_key, expected_sha):
    """Расшифровывает объект RXSE1 в dst_path; проверяет SHA-256; пишет через .part."""
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM

    aes = AESGCM(data_key)
    part = dst_path + ".part"
    digest = hashlib.sha256()
    try:
        with open(src_path, "rb") as fin:
            header = fin.read(OBJ_HEADER_LEN)
            if len(header) < OBJ_HEADER_LEN:
                raise ValueError("объект слишком короткий")
            if header[:5] != OBJ_MAGIC:
                raise ValueError("не объект RXSE1")
            if header[5] != OBJ_VERSION:
                raise ValueError("версия объекта не поддерживается")
            prefix = header[22:30]
            chunk_size = struct.unpack(">I", header[30:34])[0]
            if chunk_size == 0 or chunk_size > 16 * 1024 * 1024:
                raise ValueError("недопустимый размер куска в объекте")
            index = 0
            saw_last = False
            with open(part, "wb") as fout:
                while True:
                    lb = fin.read(4)
                    if not lb:
                        break
                    if len(lb) < 4:
                        raise ValueError("обрыв объекта")
                    ct_len = struct.unpack(">I", lb)[0]
                    if ct_len < 16 or ct_len > chunk_size + 16:
                        raise ValueError("повреждён объект (длина куска)")
                    ct = fin.read(ct_len)
                    if len(ct) < ct_len:
                        raise ValueError("обрыв объекта")
                    nonce = prefix + struct.pack(">I", index)
                    plain = None
                    is_last = False
                    # Признак последнего куска входит в AAD: сначала пробуем как последний.
                    try:
                        plain = aes.decrypt(
                            nonce, ct, header + struct.pack(">IB", index, 1)
                        )
                        is_last = True
                    except Exception:
                        plain = None
                    if plain is None:
                        try:
                            plain = aes.decrypt(
                                nonce, ct, header + struct.pack(">IB", index, 0)
                            )
                        except Exception:
                            raise ValueError(
                                "не удалось расшифровать: неверный ключ или объект повреждён"
                            )
                    fout.write(plain)
                    digest.update(plain)
                    index += 1
                    if is_last:
                        saw_last = True
                        break
                if not saw_last:
                    raise ValueError("объект оборван: нет последнего куска")
                if fin.read(1):
                    raise ValueError("лишние данные после последнего куска")
        sha = digest.hexdigest()
        if expected_sha and not hmac_equals(expected_sha, sha):
            raise ValueError("содержимое не совпадает с записью индекса (SHA-256)")
        if os.path.exists(dst_path):
            os.remove(dst_path)
        os.replace(part, dst_path)
        return sha
    except Exception:
        try:
            if os.path.exists(part):
                os.remove(part)
        except OSError:
            pass
        raise


def hmac_equals(a, b):
    a = a.lower()
    b = b.lower()
    if len(a) != len(b):
        return False
    diff = 0
    for x, y in zip(a.encode("ascii", "replace"), b.encode("ascii", "replace")):
        diff |= x ^ y
    return diff == 0


def main():
    parser = argparse.ArgumentParser(
        description="Расшифровка шифрованного архива Rxsync (папка «<имя>-Encrypted»)."
    )
    parser.add_argument("archive", help="папка архива (в ней .rxsync-index и data/)")
    parser.add_argument("dest", help="куда расшифровать файлы")
    parser.add_argument("--force", action="store_true",
                        help="перезаписывать уже существующие файлы")
    args = parser.parse_args()

    load_libs()

    archive = os.path.abspath(args.archive)
    dest = os.path.abspath(args.dest)
    index_path = os.path.join(archive, INDEX_NAME)
    if not os.path.isfile(index_path):
        fail("в папке нет файла " + INDEX_NAME + ": " + archive)
    with open(index_path, "rb") as f:
        index_data = f.read()

    password = getpass.getpass("Пароль архива: ")
    if not password:
        fail("пароль не введён")

    manifest, data_key = open_index(index_data, password)
    entries = manifest["files"]
    print("Файлов в архиве: %d" % len(entries))

    os.makedirs(dest, exist_ok=True)
    restored = 0
    skipped = 0
    missing = 0
    failed = 0
    total_bytes = 0
    for i, e in enumerate(entries, 1):
        path = str(e.get("p", ""))
        obj = str(e.get("o", ""))
        size = int(e.get("s", 0))
        mtime_ms = int(e.get("m", 0))
        sha = str(e.get("h", ""))
        if not safe_rel(path) or not obj or "/" in obj or ".." in obj:
            print("Пропущена недопустимая запись индекса: " + path, file=sys.stderr)
            failed += 1
            continue
        out_path = os.path.join(dest, *path.split("/"))
        if (not args.force) and os.path.isfile(out_path) and os.path.getsize(out_path) == size:
            try:
                if abs(int(os.path.getmtime(out_path)) - mtime_ms // 1000) <= 1:
                    skipped += 1
                    print("[%d/%d] Уже есть: %s" % (i, len(entries), path))
                    continue
            except OSError:
                pass
        obj_path = os.path.join(archive, DATA_DIR, obj)
        if not os.path.isfile(obj_path):
            missing += 1
            print("[%d/%d] Нет объекта для файла %s" % (i, len(entries), path), file=sys.stderr)
            continue
        try:
            os.makedirs(os.path.dirname(out_path), exist_ok=True)
            decrypt_object(obj_path, out_path, data_key, sha)
            if mtime_ms > 0:
                try:
                    os.utime(out_path, (mtime_ms / 1000.0, mtime_ms / 1000.0))
                except OSError:
                    pass
            restored += 1
            total_bytes += size
            print("[%d/%d] Восстановлен: %s" % (i, len(entries), path))
        except Exception as ex:
            failed += 1
            print("[%d/%d] Не удалось расшифровать %s: %s" % (i, len(entries), path, ex),
                  file=sys.stderr)

    print("")
    print("Готово. Восстановлено: %d, пропущено: %d, нет объектов: %d, ошибок: %d."
          % (restored, skipped, missing, failed))
    if failed or missing:
        sys.exit(2)


if __name__ == "__main__":
    main()
