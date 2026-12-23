#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Mirrors the app's shared Kotlin into a build folder, as sources.txt says. Usage: sources.py OUT [--js] [--app] [--tests]"""
import os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))

HERE_WORDS = re.compile(r'"(?:[^"\\\n]|\\.)*"')

def rules(name):
    out = []
    for n, line in enumerate(open(os.path.join(HERE, name), encoding="utf-8"), 1):
        line = line.rstrip("\n")
        if not line.strip() or line.startswith("#"):
            continue
        parts = [p.strip() for p in (line + " ").split(" | ")]
        out.append((n, parts[0], parts[1:]))
    return out

def main():
    dest = sys.argv[1]; js = "--js" in sys.argv; name = ("app-" if "--app" in sys.argv else "") + ("tests.txt" if "--tests" in sys.argv else "sources.txt")
    rs = rules(name); files = []; bad = []
    for _, kind, a in rs:
        if kind == "root" or kind == "rootjs" and js:
            if a[0].endswith(".kt"): files.append(os.path.join(REPO, a[0])); continue
            for d, _, fs in os.walk(os.path.join(REPO, a[0])):
                files += [os.path.join(d, f) for f in fs if f.endswith(".kt")]
    rel = {os.path.relpath(f, REPO).replace(os.sep, "/"): f for f in files}
    skips = [(n, a[0]) for n, k, a in rs if k == "skip" or k == "skipjs" and js]
    for n, s in skips:
        hit = [r for r in rel if ("/" + s) in r]
        if not hit: bad.append(f"{name}:{n}: nothing matches {s}")
        for r in hit: del rel[r]
    texts = {r: open(f, encoding="utf-8").read() for r, f in rel.items()}
    for n, kind, a in rs:
        if kind == "swap" or kind == "js" and js:
            hit = [r for r in texts if r.endswith("/" + a[0])]
            if kind == "swap" and any(("/" + s) in "/" + a[0] for _, s in skips): continue
            if len(hit) != 1 or a[1] not in texts[hit[0]]: bad.append(f"{name}:{n}: {a[0]} no longer holds the text to change"); continue
            texts[hit[0]] = texts[hit[0]].replace(a[1], a[2] if len(a) > 2 else "")
        if kind == "each":
            for r in texts: texts[r] = texts[r].replace(a[0], a[1])
        if kind == "open":  # what the Android app keeps to itself, and the iPhone's screens use from another module
            hit = [r for r in texts if r.endswith("/" + a[0])]
            if len(hit) != 1 or "\ninternal " not in texts[hit[0]]: bad.append(f"{name}:{n}: {a[0]} keeps nothing to itself"); continue
            texts[hit[0]] = texts[hit[0]].replace("\ninternal ", "\n")
    if "--tests" in sys.argv:  # Kotlin for iPhone allows fewer signs in a name than the JVM does
        for r in texts: texts[r] = re.sub(r"fun `([^`]+)`", lambda m: "fun `" + re.sub(r"[.;,()\[\]{}/<>:\\$&~*?#|§%@\"]", " ", m[1]) + "`", texts[r])
    else:  # "this phone" is an iPad now and then
        for r in texts: texts[r] = "\n".join(l if "const val" in l or l.lstrip()[:2] in ("//", "/*", "* ") else HERE_WORDS.sub(lambda m: re.sub(r"\b([Tt]his) phone\b", r"\1 ${dev.fonebrew.portable.Here.kind}", m[0]), l) for l in texts[r].split("\n"))
        # Git access has a page of its own on Android, and is a part of the settings here.
        for r in texts: texts[r] = texts[r].replace("under Git access", "under Settings, Git")
    if js:  # Kotlin's Node library already has an org.w3c.dom, the browser's
        for r in texts: texts[r] = texts[r].replace("org.w3c.dom", "org.w3c.domx")
    if bad:
        sys.exit("\n".join(bad))
    keep = set()
    for r, t in texts.items():
        p = os.path.join(dest, r); keep.add(os.path.abspath(p)); os.makedirs(os.path.dirname(p), exist_ok=True)
        if not os.path.exists(p) or open(p, encoding="utf-8").read() != t:
            open(p, "w", encoding="utf-8").write(t)
    for d, _, fs in os.walk(dest):
        for f in fs:
            p = os.path.abspath(os.path.join(d, f))
            if p not in keep: os.remove(p)
    print(f"{len(texts)} files")

main()
