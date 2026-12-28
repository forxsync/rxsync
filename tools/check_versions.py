#!/usr/bin/env python3
"""Сверка версии сборки с документацией и пересборка текстов руководств.

Проверяет, что versionName/versionCode из app/build.gradle встречаются в:
- README.md, README.en.md, README.zh.md;
- docs/Руководство-пользователя.md, docs/User-guide.md, docs/用户指南.md;
- app/src/main/assets/guide-*.txt, заново сгенерированных из docs/
  (через tools/make_guide_txt.py) и побайтово совпадающих с файлами в assets.

Выход: 0 — всё совпало; 1 — есть расхождения (перечислены в stderr).
"""

import os
import re
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.chdir(ROOT)

errors = []


def fail(msg):
    errors.append(msg)
    print("FAIL: " + msg, file=sys.stderr)


def check(name, path, *needles):
    try:
        text = open(path, encoding="utf-8").read()
    except OSError as e:
        fail(f"{name}: не прочитать {path}: {e}")
        return
    for n in needles:
        if n not in text:
            fail(f"{name}: нет «{n}» в {path}")


# --- Версия из app/build.gradle ---
bg = open("app/build.gradle", encoding="utf-8").read()
m = re.search(r'versionName\s*=\s*"([^"]+)"', bg)
if not m:
    print("FATAL: в app/build.gradle нет versionName", file=sys.stderr)
    sys.exit(1)
ver = m.group(1)
m = re.search(r'versionCode\s*=\s*(\d+)', bg)
if not m:
    print("FATAL: в app/build.gradle нет versionCode", file=sys.stderr)
    sys.exit(1)
code = m.group(1)
print(f"Версия сборки: {ver} (versionCode {code})")

# --- README ×3 ---
for path in ("README.md", "README.en.md", "README.zh.md"):
    check("README", path, ver, f"versionCode {code}", f"rxsync-{ver}.apk")

# --- Руководства ×3 ---
for path in ("docs/Руководство-пользователя.md", "docs/User-guide.md", "docs/用户指南.md"):
    check("Руководство", path, ver, f"versionCode {code}")

# --- guide-*.txt: пересборка из docs/ и сверка с assets ---
guides = [
    ("docs/Руководство-пользователя.md", "app/src/main/assets/guide-ru.txt"),
    ("docs/User-guide.md", "app/src/main/assets/guide-en.txt"),
    ("docs/用户指南.md", "app/src/main/assets/guide-zh.txt"),
]
for src, dst in guides:
    if not os.path.isfile(dst):
        fail(f"guide: нет {dst}")
        continue
    with tempfile.TemporaryDirectory() as tmp:
        out = os.path.join(tmp, os.path.basename(dst))
        r = subprocess.run(
            [sys.executable, "tools/make_guide_txt.py", src, out],
            capture_output=True, text=True,
        )
        if r.returncode != 0:
            fail(f"guide: make_guide_txt.py упал на {src}: {r.stderr.strip()}")
            continue
        if not os.path.isfile(out):
            fail(f"guide: не создан {out}")
            continue
        r = subprocess.run(["cmp", "-s", out, dst])
        if r.returncode != 0:
            fail(f"guide: {dst} устарел — пересобрать из {src}")

if errors:
    print(f"Итог: {len(errors)} расхождений", file=sys.stderr)
    sys.exit(1)
print("Итог: версия и руководства согласованы")
