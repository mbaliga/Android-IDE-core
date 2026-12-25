#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Writes ../files.txt: the Android app's Kotlin files that this build compiles in place.

It starts from every dev.fonebrew name that ubuntu-touch/core's own code uses and follows the names those
files use in turn. A file whose declarations src/phone replaces is left out. `--check` only says whether
files.txt is current.
"""
import collections, pathlib, re, sys

here = pathlib.Path(__file__).resolve().parent.parent
repo = here.parent.parent
ROOTS = ["core-engine/src/main/java", "core-engine/src/foss/java", "contracts/kotlin", "shared-libraries/interaction-mode/src/main/java"]
# Room writes other code when it can see an Android Context, so its files are compiled by themselves.
STORE = "dev.fonebrew.data.AppDatabase"
DECLARES = re.compile(
    r"^(?:@[\w.()\"', ]+\s+)*(?:(?:internal|public|data|sealed|abstract|open|enum|value|inline|fun|suspend|const|operator|infix|tailrec|annotation|lateinit)\s+)*"
    r"(?:class|object|interface|typealias|fun|val|var)\s+(?:<[^>]*>\s*)?(?:[\w<>?,. *]+\.)?`?(\w+)")

# Whichever starts first wins, so a path like contracts/*.kt in a line comment doesn't open a block.
NOT_CODE = re.compile(r'"""[\s\S]*?"""|"(?:\\.|[^"\\\n])*"|//[^\n]*|/\*[\s\S]*?\*/')


class Source:
    def __init__(self, path):
        text = path.read_text(encoding="utf-8")
        self.path, self.text = path, NOT_CODE.sub(lambda m: m[0] if m[0][0] == '"' else "", text)
        self.package = (re.search(r"^package ([\w.]+)", self.text, re.M) or [0, ""])[1]
        self.words = set(re.findall(r"\b\w+\b", self.text))
        self.declares = {m[1] for line in self.text.split("\n") if line[:1] not in (" ", "\t", "}") and (m := DECLARES.match(line))}
        self.names = set(re.findall(r"(?:dev\.fonebrew|com\.asystemofcells)(?:\.\w+)+", self.text))
        self.stars = set(re.findall(r"^import ([\w.]+)\.\*", self.text, re.M))


shared = [Source(p) for r in ROOTS for p in sorted((repo / r).rglob("*.kt"))]
own = [Source(p) for s in ("phone", "main") for p in sorted((here / "src" / s).rglob("*.kt"))]
replaced = {(o.package, d) for o in own for d in o.declares}
packages = collections.defaultdict(lambda: collections.defaultdict(list))
for s in shared:
    if any((s.package, d) in replaced for d in s.declares):
        continue
    for d in s.declares:
        packages[s.package][d].append(s)


def uses(s):
    for name in s.names:
        parts = name.split(".")
        for i in range(len(parts) - 1, 1, -1):
            p = ".".join(parts[:i])
            if p in packages and parts[i] in packages[p]:
                yield from packages[p][parts[i]]
                break
    for p in s.stars | {s.package}:
        if p in packages:
            for w in s.words & packages[p].keys():
                yield from packages[p][w]


def follow(first):
    seen, todo = {}, list(first)
    while todo:
        s = todo.pop()
        if s.path not in seen:
            seen[s.path] = s
            todo.extend(uses(s))
    return seen


package, name = STORE.rsplit(".", 1)
store = follow(packages[package][name])
rest = follow([u for o in own for u in uses(o)])
rel = lambda p: p.relative_to(repo).as_posix()
lines = ["# Written by scripts/core_files.py. The Android app's files that this build compiles where they are."]
lines += ["store " + rel(p) for p in sorted(store)] + ["main " + rel(p) for p in sorted(rest) if p not in store]
text = "\n".join(lines) + "\n"
out = here / "files.txt"
if "--check" in sys.argv:
    if not out.exists() or out.read_text() != text:
        sys.exit("files.txt is out of date. Run ubuntu-touch/core/scripts/core_files.py.")
else:
    out.write_text(text)
    print(len(store), "store,", len(lines) - 1 - len(store), "main")
