#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Checks a Fonebrew run record: python3 check_run_record.py FILE [FILE ...]

Uses only Python's standard library, and shares no code with the app on purpose. It checks that every
line follows from the one before, that kept text matches its hash, and that each line has the fields its
type needs. It can't tell who made a file: see "What the chain proves" in run-record.md.
"""
import hashlib
import json
import os
import sys

NEEDS = {
    name: spec.get("required", [])
    for name, spec in json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "run-record.schema.json")))["$defs"].items()
}
TYPES = {"run", "model", "context", "tool", "approval", "file", "commit", "choice", "check", "note", "end", "seal"}


def words(value):
    if isinstance(value, dict):
        if "sha256" in value and "text" in value:
            yield value
        for inner in value.values():
            yield from words(inner)


def check(path):
    problems, prev, last, count = [], "0" * 64, None, 0
    with open(path, "rb") as f:
        for raw in f:
            raw = raw.rstrip(b"\r\n")
            if not raw.strip():
                continue
            count += 1
            try:
                line = json.loads(raw)
            except ValueError:
                problems.append(f"line {count}: not JSON")
                prev = hashlib.sha256(raw).hexdigest()
                continue
            if line.get("prev") != prev or line.get("seq") != count - 1:
                problems.append(f"line {count}: doesn't follow from the line before")
            prev = hashlib.sha256(raw).hexdigest()
            last = line.get("type")
            if count == 1 and (last != "run" or line.get("format") != "fonebrew.run"):
                problems.append("line 1: not the start of a run record")
            if last in TYPES:
                problems += [f"line {count}: {last} without {n}" for n in NEEDS[last] if n not in line]
            for w in words(line):
                if not w.get("cut") and hashlib.sha256(w["text"].encode("utf-8", "surrogatepass")).hexdigest() != w["sha256"]:
                    problems.append(f"line {count}: text doesn't match its hash")
    if last != "seal":
        problems.append("never closed: the run didn't end, or the last lines are missing")
    return count, problems


def main():
    bad = False
    for path in sys.argv[1:]:
        count, problems = check(path)
        print(f"{path}: {count} lines, " + ("sound" if not problems else f"{len(problems)} problems"))
        for p in problems:
            print("  " + p)
        bad = bad or bool(problems)
    if len(sys.argv) < 2:
        print(__doc__)
    return 1 if bad or len(sys.argv) < 2 else 0


if __name__ == "__main__":
    sys.exit(main())
