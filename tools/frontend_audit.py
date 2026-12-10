#!/usr/bin/env python3
"""Lists every interactive Compose control in app/src/main/.../ui with its file, line, label, test tag and the start of its handler.

Output is markdown for docs/design/frontend-audit.md (section "Control inventory"). A control whose handler is empty is flagged UNWIRED.
Usage: python3 tools/frontend_audit.py > /tmp/inventory.md
"""
import glob, re, os
ROOT = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'java', 'com', 'recoveredfitness', 'app', 'ui')
KINDS = r'(OutlinedButton|TextButton|Button|FilterChip|Switch|Checkbox|NavigationBarItem|OutlinedTextField|clickable|detectTapGestures|detectHorizontalDragGestures)\b'
print('| File:line | Control | Label | Test tag | Handler | Status |')
print('|---|---|---|---|---|---|')
count = 0
for path in sorted(glob.glob(os.path.join(ROOT, '**', '*.kt'), recursive=True)):
    rel = os.path.relpath(path, ROOT)
    for n, line in enumerate(open(path, encoding='utf-8'), 1):
        s = line.strip()
        if s.startswith('import ') or s.startswith('//') or s.startswith('*') or s.startswith('/*'): continue
        m = re.search(KINDS, line)
        if not m: continue
        kind = m.group(1)
        if kind == 'Button' and line[max(0, m.start() - 8):m.start()] == 'Outlined': continue
        label = (re.findall(r'(?:Text|label = \{ Text)\("([^"]+)"', line) or re.findall(r'Text\(([^,)]+)', line) or ['(see source)'])[0]
        tag = (re.findall(r'testTag\("([^"]+)"', line) or [''])[0]
        h = re.search(r'(?:onClick = |\.clickable\(|selected = \S+, |FilterChip\(\S+, )(\{[^}]*\}?|\w+(?:::\w+)?)', line)
        handler = (h.group(1) if h else 'see source')[:60].replace('|', '/')
        status = 'UNWIRED' if re.search(r'onClick = \{ *\}', line) else 'wired'
        print(f'| {rel}:{n} | {kind} | {label[:40].replace("|", "/")} | {tag} | `{handler}` | {status} |')
        count += 1
print(f'\nTotal controls listed: {count}')
