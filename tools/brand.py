#!/usr/bin/env python3
"""TiVì Launcher's name over Luma's sources.

The code, the texts and their translations keep saying "Luma", so that new versions of Luma TV merge without conflicts.
build.sh runs this on the copies in build/: whatever people read then says TiVì Launcher.

  python3 tools/brand.py FILE_OR_FOLDER...   rewrites the .java, .xml, .html and .txt files in place
"""
import os, re, sys

NAME = "TiVì Launcher"
# Luma, Luma TV and the declined forms in Czech, Polish and German. Log tags (LumaVoice) and folders (dev.luma) stay.
LUMA = re.compile(r"(?<![A-Za-zÀ-ž])Lum(?:a TV|a|y|ě|u|ou|ę|ą|ie|as)(?![A-Za-zÀ-ž])")
KEEP = {"about.txt"}  # names Luma TV on purpose: the credits

def files(path):
    if os.path.isfile(path): yield path
    for folder, _, names in os.walk(path):
        for n in names: yield os.path.join(folder, n)

for path in sys.argv[1:]:
    for f in files(path):
        if not f.endswith((".java", ".xml", ".html", ".txt")) or os.path.basename(f) in KEEP: continue
        with open(f, encoding="utf-8", newline="") as r: old = r.read()
        new = LUMA.sub(NAME, old).replace("LumaTV/", "TiViLauncher/")
        if new != old:
            with open(f, "w", encoding="utf-8", newline="") as w: w.write(new)
