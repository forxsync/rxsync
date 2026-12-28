#!/usr/bin/env python3
"""Проверка зависимостей Rxsync по базе уязвимостей OSV.

Читает строки implementation/runtimeOnly 'группа:имя:версия' из app/build.gradle
и для каждой зависимости спрашивает https://api.osv.dev/v1/query (экосистема Maven,
база OSV включает GitHub Advisory Database и др.). Ключ и вход не нужны.

Выход:
  0 — уязвимостей не найдено (или часть зависимостей не проверена из-за сети);
  1 — найдены уязвимости (список в stdout);
  2 — ни одна зависимость не проверена (сеть недоступна).

Запуск: python3 tools/check_cve.py
"""

import json
import os
import re
import sys
import urllib.error
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GRADLE = os.path.join(ROOT, "app", "build.gradle")
API = "https://api.osv.dev/v1/query"
TIMEOUT = 20

# implementation 'группа:имя:версия' — версии в проекте точные, без диапазонов.
DEP_RE = re.compile(
    r"^\s*(?:implementation|runtimeOnly)\s+'([\w.\-]+):([\w.\-]+):([\w.\-+]+)'"
)


def read_deps():
    deps = []
    with open(GRADLE, encoding="utf-8") as f:
        for line in f:
            m = DEP_RE.match(line)
            if m:
                deps.append((m.group(1), m.group(2), m.group(3)))
    return deps


def query(name, version):
    body = json.dumps(
        {"version": version, "package": {"name": name, "ecosystem": "Maven"}}
    ).encode("utf-8")
    req = urllib.request.Request(
        API, data=body, headers={"Content-Type": "application/json"}
    )
    with urllib.request.urlopen(req, timeout=TIMEOUT) as resp:
        return json.load(resp)


def main():
    deps = read_deps()
    if not deps:
        print("FAIL: в app/build.gradle не найдено зависимостей", file=sys.stderr)
        return 1

    checked = 0
    failed = 0
    found = 0
    for group, artifact, version in deps:
        name = group + ":" + artifact
        try:
            data = query(name, version)
        except (urllib.error.URLError, TimeoutError, OSError, ValueError) as e:
            print(f"?  {name} {version}: не проверено ({e})")
            failed += 1
            continue
        checked += 1
        vulns = data.get("vulns") or []
        if not vulns:
            print(f"OK {name} {version}")
            continue
        found += len(vulns)
        print(f"!! {name} {version}: уязвимостей {len(vulns)}")
        for v in vulns:
            vid = v.get("id", "?")
            alias = ", ".join(v.get("aliases", []))
            summary = (v.get("summary") or "").strip()
            line = f"   {vid}" + (f" ({alias})" if alias else "")
            if summary:
                line += f": {summary}"
            print(line)
            for affected in v.get("affected", []):
                for rng in affected.get("ranges", []):
                    for ev in rng.get("events", []):
                        fixed = ev.get("fixed")
                        if fixed:
                            print(f"     исправлено в {fixed}")

    print(f"Итог: проверено {checked} из {len(deps)}, не проверено {failed}, "
          f"уязвимостей {found}")
    if found:
        return 1
    if checked == 0:
        print("FAIL: сеть до api.osv.dev недоступна — ничего не проверено",
              file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
