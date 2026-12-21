#!/usr/bin/env python3
"""Print visible texts; mark the ones inside the focused element with >>. Usage: uifocus.py < ui.xml"""
import sys, re, html
import xml.etree.ElementTree as ET
root = ET.fromstring(sys.stdin.read())
def texts(n):
    out = []
    for e in n.iter('node'):
        t = html.unescape(e.get('text') or '') or html.unescape(e.get('content-desc') or '')
        if t.strip(): out.append(t.replace('\n', ' | ')[:110])
    return out
focused = [e for e in root.iter('node') if e.get('focused') == 'true']
ft = set(texts(focused[-1])) if focused else set()
for t in texts(root):
    print(('>> ' if t in ft else '   ') + t)
