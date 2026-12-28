#!/usr/bin/env python3
"""Сверка нативных библиотек в jniLibs с эталонами воспроизводимой сборки.

Эталоны — sha256 файлов из релиза 0.8.138 (пересборка NDK r23b совпадает
побайтово). С 0.8.138 нативные библиотеки не менялись, поэтому эталон действует
и для 0.9.0-beta: при обновлении librsync/librxssh эталоны обновляются вместе
с ними.

Использование: python3 tools/check_native_sha256.py
Выход: 0 — всё совпадает; 1 — файл отсутствует или хэш расходится.
"""
import hashlib
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
EXPECTED = {
    "arm64-v8a/librsync.so":
        "5184810993376a6b4e6ecfa68062deeb927ceda4f70a20345617abd1f89a3908",
    "arm64-v8a/librxssh.so":
        "d23fbaa3ff414c020e5fdb70bd199dba9940333bda39423bfcfa2903bfc3ef33",
}

ok = True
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
