#!/usr/bin/env python3
"""Превращает руководство (markdown) в простой текст для assets/guide-ru.txt, guide-en.txt, guide-zh.txt."""
import re, sys, os

src = sys.argv[1] if len(sys.argv) > 1 else 'docs/Руководство-пользователя.md'
dst = sys.argv[2] if len(sys.argv) > 2 else 'app/src/main/assets/guide-ru.txt'
lines = open(src, encoding='utf-8').read().split('\n')
out = []
i = 0
in_toc = False
while i < len(lines):
    ln = lines[i].rstrip()
    if ln.strip() in ('Оглавление', 'Contents', '目录'):
        # оглавление остаётся в тексте: строки «N. Название» становятся нажимаемыми в приложении
        out.append(ln.strip())
        out.append('')
        i += 1
        while i < len(lines):
            t = lines[i].strip()
            if t == '':
                i += 1
                continue
            if re.match(r'^\d+\.\s', t):
                out.append(t)
                i += 1
                continue
            m = re.match(r'^-\s+\[(.+?)\]\(#.+?\)$', t)
            if m:
                out.append('  • ' + m.group(1))
                i += 1
                continue
            break
        out.append('')
        continue
    if ln.startswith('# '):
        out.append(ln[2:].strip())
        out.append('=' * min(40, len(ln) - 2))
        out.append('')
    elif ln.startswith('## '):
        out.append('')
        out.append(ln[3:].strip())
        out.append('-' * min(40, len(ln) - 3))
    elif ln.startswith('|'):
        # строки таблицы: | a | b |
        cells = [c.strip() for c in ln.strip('|').split('|')]
        if all(set(c) <= set('-: ') for c in cells):
            i += 1
            continue
        out.append('  ' + ' — '.join(cells))
    elif ln.startswith('- '):
        out.append('• ' + ln[2:])
    else:
        out.append(ln)
    i += 1
text = '\n'.join(out)
text = re.sub(r'\*\*(.+?)\*\*', r'\1', text)
text = re.sub(r'`(.+?)`', r'\1', text)
text = re.sub(r'\[(.+?)\]\(#.+?\)', r'\1', text)
text = re.sub(r'\n{3,}', '\n\n', text)
os.makedirs(os.path.dirname(dst), exist_ok=True)
open(dst, 'w', encoding='utf-8').write(text.strip() + '\n')
print('written', dst, len(text))
