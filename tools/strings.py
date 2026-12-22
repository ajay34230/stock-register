#!/usr/bin/env python3
"""Adds UI strings in both languages: stdin lines of `key|English|Hindi`. Existing keys are replaced."""
import re, sys
from xml.sax.saxutils import escape

FILES = ['app/src/main/res/values/strings.xml', 'app/src/main/res/values-hi/strings.xml']

def android(text):
    return escape(text).replace("'", "\\'").replace('"', '\\"')

rows = [line.rstrip('\n').split('|') for line in sys.stdin if line.strip() and not line.startswith('#')]
for index, path in enumerate(FILES):
    body = open(path, encoding='utf-8').read()
    for key, *texts in rows:
        line = f'    <string name="{key}">{android(texts[index])}</string>\n'
        found = re.search(rf'    <string name="{key}">.*?</string>\n', body)
        body = body.replace(found.group(0), line) if found else body.replace('</resources>', line + '</resources>')
    open(path, 'w', encoding='utf-8').write(body)
