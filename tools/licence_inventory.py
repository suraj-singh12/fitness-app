#!/usr/bin/env python3
"""Builds a licence table for resolved Gradle dependencies from the POM files in the Gradle cache.

Usage: python3 tools/licence_inventory.py CACHE_DIR NAME=dependencies-output.txt ...
CACHE_DIR is GRADLE_USER_HOME/caches/modules-2/files-2.1. Each dependencies-output file is the output of
`./gradlew :module:dependencies --configuration <name>`. Prints Markdown. Licences are what the POM declares
(or its parent POM declares); an empty declaration is reported as "not declared in POM", never guessed.
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

LINE = re.compile(r"([\w.\-]+):([\w.\-]+):([\w.\-\[\],()+]+)(?: -> ([\w.\-]+))?")


def coordinates(path):
    found = set()
    for raw in Path(path).read_text().splitlines():
        if "project :" in raw or not re.search(r"[+\\]--- ", raw):
            continue
        m = LINE.search(raw.split("--- ", 1)[1])
        if not m:
            continue
        group, name, version, resolved = m.groups()
        found.add((group, name, resolved or version))
    return found


def pom_for(cache, g, a, v):
    base = Path(cache) / g / a / v
    poms = list(base.glob("*/*.pom"))
    return poms[0] if poms else None


def local(tag):
    return tag.split("}")[-1]


def licences(cache, g, a, v, depth=0):
    pom = pom_for(cache, g, a, v)
    if pom is None or depth > 4:
        return None
    try:
        root = ET.parse(pom).getroot()
    except ET.ParseError:
        return None
    names = []
    for el in root:
        if local(el.tag) == "licenses":
            for lic in el:
                n = next((c.text.strip() for c in lic if local(c.tag) == "name" and c.text), None)
                if n:
                    names.append(re.sub(r"\s+", " ", n))
    if names:
        return names
    parent = next((el for el in root if local(el.tag) == "parent"), None)
    if parent is not None:
        p = {local(c.tag): (c.text or "").strip() for c in parent}
        return licences(cache, p.get("groupId", ""), p.get("artifactId", ""), p.get("version", ""), depth + 1)
    return None


def main():
    cache = sys.argv[1]
    for spec in sys.argv[2:]:
        label, path = spec.split("=", 1)
        print(f"## {label}\n\n| Artifact | Version | Declared licence |\n|---|---|---|")
        for g, a, v in sorted(coordinates(path)):
            lic = licences(cache, g, a, v)
            print(f"| `{g}:{a}` | {v} | {'; '.join(lic) if lic else 'not declared in POM'} |")
        print()


if __name__ == "__main__":
    main()
