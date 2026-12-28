#!/usr/bin/env python3
"""Проверка ссылок в документации.

Что проверяется:
- относительные ссылки ([текст](путь)) в README×3 и docs/*.md ведут на существующие
  файлы репозитория (ссылки http/https/mailto пропускаются);
- якоря ([текст](#якорь)) в том же файле совпадают с заголовками: якорь получается
  из заголовка по правилам GitHub — строчные буквы, без знаков препинания, пробелы
  заменяются дефисами.

Выход: 0 — всё совпало; 1 — есть расхождения (перечислены в stderr).
"""

import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.chdir(ROOT)

DOCS = [
    "CONTRIBUTING.md",
    "CONTRIBUTING.en.md",
    "CONTRIBUTING.zh.md",
    "README.md",
    "README.en.md",
    "README.zh.md",
    "docs/Руководство-пользователя.md",
    "docs/User-guide.md",
    "docs/用户指南.md",
    "docs/Формат-архива.md",
    "docs/Archive-format.md",
    "docs/归档格式.md",
    "NOTICE",
    "NOTICE.en.md",
    "NOTICE.zh.md",
]

LINK_RE = re.compile(r"\[[^\]]*\]\(([^)\s]+)\)")
HEADING_RE = re.compile(r"^(#{1,6})\s+(.*)$")
SKIP_PREFIX = ("http://", "https://", "mailto:")

errors = []


def fail(msg):
    errors.append(msg)
    print("FAIL: " + msg, file=sys.stderr)


def slug(title):
    """Якорь GitHub для заголовка: строчные, без пунктуации, пробелы → дефисы."""
    s = title.strip().lower()
    out = []
    for ch in s:
        if ch.isalnum() or ch in "-_ ":
            out.append(ch)
        # остальные знаки (точки, скобки, запятые, тире и т. п.) отбрасываются
    return "".join(out).strip().replace(" ", "-")


for path in DOCS:
    if not os.path.isfile(path):
        fail(f"{path}: нет файла")
        continue
    text = open(path, encoding="utf-8").read()
    lines = text.split("\n")

    # якоря заголовков этого файла
    anchors = set()
    for ln in lines:
        m = HEADING_RE.match(ln)
        if m:
            anchors.add(slug(m.group(2)))
    # якоря, которые GitHub добавляет дубликатам (одинаковые заголовки), — не нужны:
    # в руководствах заголовки уникальны, но на всякий случай второй такой же
    # заголовок получает суффикс -1; учитываем и его.
    seen = {}
    for ln in lines:
        m = HEADING_RE.match(ln)
        if m:
            s = slug(m.group(2))
            if s in seen:
                seen[s] += 1
                anchors.add(f"{s}-{seen[s]}")
            else:
                seen[s] = 0

    for num, ln in enumerate(lines, 1):
        for target in LINK_RE.findall(ln):
            if target.startswith(SKIP_PREFIX):
                continue
            if target.startswith("#"):
                anchor = target[1:]
                if anchor not in anchors:
                    fail(f"{path}:{num}: якорь не найден: {target}")
                continue
            # файл или файл#якорь; путь считается от папки самого файла (так его
            # понимает GitHub). Если так файла нет, пробуем от корня репозитория —
            # в README и руководствах ссылки вида docs/… от корня.
            file_part, _, anchor = target.partition("#")
            cand = os.path.normpath(os.path.join(os.path.dirname(path), file_part))
            if not os.path.isfile(cand) and os.path.isfile(file_part):
                cand = file_part
            if not os.path.isfile(cand):
                fail(f"{path}:{num}: файл не найден: {file_part}")
                continue
            if anchor:
                other = cand
                try:
                    other_lines = open(other, encoding="utf-8").read().split("\n")
                except OSError:
                    fail(f"{path}:{num}: не прочитать {other}")
                    continue
                other_anchors = {
                    slug(m.group(2)) for m in (HEADING_RE.match(x) for x in other_lines) if m
                }
                if anchor not in other_anchors:
                    fail(f"{path}:{num}: якорь не найден: {target}")

if errors:
    print(f"Итог: {len(errors)} расхождений", file=sys.stderr)
    sys.exit(1)
print(f"Итог: ссылки в документации в порядке ({len(DOCS)} файлов)")
