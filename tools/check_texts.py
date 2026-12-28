#!/usr/bin/env python3
"""Проверка текстов репозитория на служебные пометки внутренних документов.

Ищутся пометки, которых в публичном репозитории быть не должно: ссылки
на рабочие планы и обзоры, коды находок и сокращения из рабочих заметок.
Образцы поиска — в списке PATTERNS ниже.

Проверяются текстовые файлы исходного кода, тестов, разметки, документации,
инструментов и workflow. Каталоги сборки и vendor/ (исходный код rsync)
пропускаются.

Выход: 0 — пометок нет; 1 — найдены (перечислены в stderr).
"""

import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.chdir(ROOT)

DIRS = [
    "app/src",
    "docs",
    "tools",
    ".github",
]
ROOT_FILES = [
    "README.md", "README.en.md", "README.zh.md",
    "NOTICE", "NOTICE.en.md", "NOTICE.zh.md",
    "CONTRIBUTING.md", "CONTRIBUTING.en.md", "CONTRIBUTING.zh.md",
    "LICENSE",
]
EXTS = (".kt", ".xml", ".md", ".txt", ".py", ".yml", ".yaml", ".gradle",
        ".properties", ".pro", ".sh", ".c", ".h", ".mk")

PATTERNS = [
    ("служебное слово", re.compile(r"бриф")),
    ("код пометки", re.compile(r"\b(?:C|F|D|U|N)-\d{1,2}\b|\bP[0-3]-\d{1,2}\b")),
    ("ссылка на обзор", re.compile(r"обзор[ае]?\s+0\.8")),
    ("имя плана", re.compile(r"ПЛАН-")),
]

errors = []
SELF = os.path.abspath(__file__)


def scan(path):
    # Сам сторож содержит образцы поиска — его не проверяем.
    if os.path.abspath(path) == SELF:
        return
    try:
        with open(path, encoding="utf-8") as f:
            for no, line in enumerate(f, 1):
                for name, rx in PATTERNS:
                    if rx.search(line):
                        msg = f"{path}:{no}: {name}: «{line.strip()[:100]}»"
                        errors.append(msg)
                        print("FAIL: " + msg, file=sys.stderr)
    except (OSError, UnicodeDecodeError):
        pass


def walk(top):
    for base, dirs, files in os.walk(top):
        dirs[:] = [d for d in dirs if d not in ("build", ".gradle", ".kotlin")]
        for name in sorted(files):
            if name.endswith(EXTS):
                scan(os.path.join(base, name))


for d in DIRS:
    if os.path.isdir(d):
        walk(d)
for f in ROOT_FILES:
    if os.path.isfile(f):
        scan(f)

if errors:
    print(f"Найдено внутренних пометок: {len(errors)}", file=sys.stderr)
    sys.exit(1)
print("Итог: внутренних пометок в текстах нет")
