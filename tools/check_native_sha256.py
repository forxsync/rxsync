#!/usr/bin/env python3
"""Сверка нативных библиотек в jniLibs с эталонами воспроизводимой сборки.

Эталоны — sha256 файлов из релиза 0.8.138 (пересборка NDK r23b совпадает
побайтово). После 0.9.0-beta файлы пересобраны с оптимизацией по размеру
(`-Os` в tools/build_rsync.sh и tools/build_helper.sh): librsync.so
596 064 → 553 552 Б, librxssh.so 7 792 → 7 312 Б. При обновлении
librsync/librxssh эталоны обновляются вместе с ними.

Использование: python3 tools/check_native_sha256.py
Выход: 0 — всё совпадает; 1 — файл отсутствует или хэш расходится.
"""
import hashlib
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
EXPECTED = {
    "arm64-v8a/librsync.so":
        "9b57704def666c266a9d99c1b1fbe04bbd35c25228d4a04e333c02a1795834c3",
    "arm64-v8a/librxssh.so":
        "4c5d43401db79aba64620d8cac7865dd72ae1b7b6d76eee764ad0b99684755d7",
}

# Заголовки и файлы настроек, которые сборка tools/build_rsync.sh берёт из vendor/rsync:
# без них нативную часть из исходного кода не собрать (имена есть в vendor/rsync/.gitignore,
# поэтому удаление из индекса легко не заметить).
REQUIRED_VENDOR = [
    "config.h",
    "proto.h",
    "rounding.h",
    "aclocal.m4",
    "support/Makefile",
]

ok = True
for rel in REQUIRED_VENDOR:
    path = os.path.join(ROOT, "vendor", "rsync", rel)
    if not os.path.isfile(path):
        print(f"MISSING: vendor/rsync/{rel}")
        ok = False
    else:
        print(f"OK: vendor/rsync/{rel}")

for rel, want in EXPECTED.items():
    path = os.path.join(ROOT, "app", "src", "main", "jniLibs", rel)
    if not os.path.isfile(path):
        print(f"MISSING: {rel}")
        ok = False
        continue
    with open(path, "rb") as f:
        got = hashlib.sha256(f.read()).hexdigest()
    if got != want:
        print(f"MISMATCH: {rel}\n  got:  {got}\n  want: {want}")
        ok = False
    else:
        print(f"OK: {rel}")

sys.exit(0 if ok else 1)
