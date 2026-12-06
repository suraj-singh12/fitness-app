#!/usr/bin/env python3
"""Generate the offline documentation portal from canonical Markdown files."""
import html
import os
import re
import shutil
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "portal"
SOURCES = [ROOT / "START_HERE.md", ROOT / "FEATURE_MATRIX.md", ROOT / "OUTSTANDING_ISSUES.md", ROOT / "RECOVERY_STATE.md", ROOT / "RECONSTRUCTION_DECISIONS.md", ROOT / "MASTER_PROJECT_HANDOFF.md"]
SOURCES += sorted((ROOT / "docs").glob("**/*.md"))

def revision():
    try:
        return subprocess.check_output(["git", "rev-parse", "--short", "HEAD"], cwd=ROOT, text=True).strip()
    except Exception:
        return "unknown"

def markdown_to_html(text: str) -> str:
    out=[]; in_code=False; in_ul=False; in_table=False
    for raw in text.splitlines():
        line=raw.rstrip()
        if line.startswith('```'):
            if in_ul: out.append('</ul>'); in_ul=False
            if in_table: out.append('</table>'); in_table=False
            out.append('</code></pre>' if in_code else '<pre><code>'); in_code=not in_code; continue
        if in_code: out.append(html.escape(line)); continue
        if not line.strip():
            if in_ul: out.append('</ul>'); in_ul=False
            if in_table: out.append('</table>'); in_table=False
            continue
        if line.startswith('|') and line.endswith('|'):
            cells=[c.strip() for c in line.strip('|').split('|')]
            if all(re.fullmatch(r':?-{3,}:?', c or '') for c in cells): continue
            if not in_table: out.append('<table>'); in_table=True
            tag='th' if not any('<td>' in x for x in out[-1:]) and len(out)==0 else 'td'
            out.append('<tr>' + ''.join(f'<td>{html.escape(c)}</td>' for c in cells) + '</tr>'); continue
        if in_table: out.append('</table>'); in_table=False
        m=re.match(r'^(#{1,4})\s+(.*)', line)
        if m:
            if in_ul: out.append('</ul>'); in_ul=False
            level=len(m.group(1)); out.append(f'<h{level}>{html.escape(m.group(2))}</h{level}>'); continue
        if line.startswith('- '):
            if not in_ul: out.append('<ul>'); in_ul=True
            out.append(f'<li>{inline(line[2:])}</li>'); continue
        if in_ul: out.append('</ul>'); in_ul=False
        out.append(f'<p>{inline(line)}</p>')
    if in_ul: out.append('</ul>')
    if in_table: out.append('</table>')
    if in_code: out.append('</code></pre>')
    return '\n'.join(out)

def inline(s):
    s=html.escape(s)
    s=re.sub(r'`([^`]+)`', r'<code>\1</code>', s)
    return s

def page(title, body, nav):
    return f'''<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>{html.escape(title)}</title><style>
body{{font-family:system-ui,sans-serif;margin:0;color:#17202a;background:#f6f8fa}}nav{{background:#102a43;color:white;padding:1rem}}nav a{{color:#d9e8f6;margin-right:1rem}}main{{max-width:1100px;margin:auto;padding:1.5rem}}table{{border-collapse:collapse;width:100%;font-size:.9rem}}td{{border:1px solid #ccd6dd;padding:.4rem;vertical-align:top}}pre{{background:#111827;color:#e5e7eb;padding:1rem;overflow:auto}}code{{font-family:ui-monospace,monospace}}h1,h2,h3{{color:#123c63}}</style></head><body><nav><strong>Recovered Fitness engineering portal</strong><br>{nav}</nav><main>{body}</main></body></html>'''

def main():
    if OUT.exists(): shutil.rmtree(OUT)
    OUT.mkdir()
    pages=[]
    for src in SOURCES:
        if not src.exists(): continue
        rel=src.relative_to(ROOT)
        name=str(rel).replace('/','__').replace('.md','.html')
        target=OUT/name
        body=markdown_to_html(src.read_text(errors='replace'))
        nav=''.join(f'<a href="{p[1]}">{html.escape(p[0])}</a>' for p in pages[:30])
        target.write_text(page(str(rel), body, nav))
        pages.append((str(rel), name))
    assets = OUT / "assets"
    assets.mkdir()
    diagram_links=[]
    for diagram in sorted((ROOT / "docs" / "diagrams").glob("*.svg")):
        shutil.copy2(diagram, assets / diagram.name)
        diagram_links.append((diagram.stem, f"assets/{diagram.name}"))
    index='<h1>Offline engineering portal</h1>'
    index+='<p>Generated from canonical Markdown. Markdown remains authoritative; this portal is a reproducible offline reading view. The Git commit object cannot truthfully embed its own final hash, so use the repository revision/tag as the version authority.</p>'
    index+='<h2>Guided reading path</h2><ol>'
    for label,name in pages:
        index+=f'<li><a href="{name}">{html.escape(label)}</a></li>'
    index+='</ol>'
    index+='<h2>Rendered implementation diagrams</h2><ul>'
    for label,name in diagram_links:
        index+=f'<li><a href="{name}">{html.escape(label)}</a></li>'
    index+='</ul>'
    (OUT/'index.html').write_text(page('Recovered Fitness portal', index, ''))
    # Validate generated internal hrefs.
    missing=[]
    for file in OUT.glob('*.html'):
        for href in re.findall(r'href="([^"]+)"', file.read_text()):
            if not href.startswith(('http:','https:','#')) and not (OUT/href).exists(): missing.append((file.name,href))
    if missing: raise SystemExit(f'broken portal links: {missing}')
    print(f'generated {len(pages)+1} pages in {OUT} at revision {revision()}')

if __name__ == '__main__': main()
