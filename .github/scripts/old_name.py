#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Keeps the app's old name out. Fonebrew was once called Aarso; that is now only the name of the mirror.

  old_name.py                      reads every file in the repository
  old_name.py <apk|aab> [...]      reads finished builds: the file's name, the app's label and id, and all
                                   the text inside. Needs aapt2 on the path, or ANDROID_HOME, for an APK.

A use is fine when it is one of the mirror's own names below, or is in a file listed with a reason. If this
fails on something you wrote, the app's name is Fonebrew. Add to the lists only for the mirror itself, or to
read what an old version saved.
"""
import os
import re
import subprocess
import sys
import zipfile

OLD = re.compile(r"aarso", re.I)

# The mirror's own names, fine anywhere. Longest first, so that none is cut short.
MIRROR = re.compile(
    r"Aarso(?:EventLog|EventKind|EventSink|Event|CaptureSettings|FileEventSink)(?:Test|Kt)?"
    r"|(?:get)?[Aa]arso(?:EventLog|CaptureSettings)"
    r"|aarso/events\.jsonl|aarso-drift"
    r"|\bAarso (?:mirror|drift|data|event log|lens)\b"
)

# How many other uses a file may hold, and why. The number is exact, so a new one is noticed.
MIRROR_TEXT = "says what the mirror is"
OLD_DATA = "reads what was saved before the rename, and is never written"
FILES = {
    "CLAUDE.md": (7, MIRROR_TEXT),
    "HANDOFF_STATE.md": (2, MIRROR_TEXT),
    "README.md": (1, MIRROR_TEXT),
    "TRADEMARKS.md": (1, MIRROR_TEXT),
    "settings.gradle.kts": (1, MIRROR_TEXT),
    "core-engine/src/main/java/dev/fonebrew/data/AarsoFileEventSink.kt": (2, MIRROR_TEXT),
    "core-engine/src/main/java/dev/fonebrew/domain/mirror/AarsoEvent.kt": (1, MIRROR_TEXT),
    "core-engine/src/main/java/dev/fonebrew/domain/mirror/MirrorLens.kt": (2, MIRROR_TEXT),
    "core-engine/src/main/java/dev/fonebrew/ui/rooms/SettingsRoom.kt": (1, MIRROR_TEXT),
    "core-engine/src/main/res/drawable/ic_launcher_foreground.xml": (1, MIRROR_TEXT),
    "core-engine/src/main/res/values/strings.xml": (1, MIRROR_TEXT),
    "core-engine/src/test/java/dev/fonebrew/data/AarsoFileEventSinkTest.kt": (1, MIRROR_TEXT),
    "docs/HANDOFF-CURRENT.md": (1, MIRROR_TEXT),
    "docs/HANDOFF.md": (2, MIRROR_TEXT),
    "docs/STATE.md": (2, MIRROR_TEXT),
    "docs/WP2_GATE_REPORT.md": (3, MIRROR_TEXT),
    "docs/brand/README.md": (1, MIRROR_TEXT),
    "docs/brand/archive/mirror-seam-logo.svg": (1, MIRROR_TEXT),
    "docs/build-plan.md": (4, MIRROR_TEXT),
    "docs/design/aarso-drift.md": (4, MIRROR_TEXT),
    "docs/design/platforms.md": (2, MIRROR_TEXT),
    "docs/status.md": (1, MIRROR_TEXT),
    "core-engine/src/main/java/dev/fonebrew/data/WidgetPrivacyStore.kt": (1, OLD_DATA),
    "core-engine/src/main/java/dev/fonebrew/domain/bpmn/BpmnArchive.kt": (2, OLD_DATA),
    "core-engine/src/main/java/dev/fonebrew/domain/sync/TreeArchive.kt": (6, OLD_DATA),
    "core-engine/src/main/java/dev/fonebrew/domain/sync/TreeSync.kt": (1, OLD_DATA),
    "core-engine/src/test/java/dev/fonebrew/domain/bpmn/BpmnArchiveTest.kt": (6, OLD_DATA),
    "core-engine/src/test/java/dev/fonebrew/domain/sync/TreeArchiveTest.kt": (7, OLD_DATA),
    "core-engine/src/test/java/dev/fonebrew/domain/sync/TreeSyncTest.kt": (1, OLD_DATA),
    "docs/design/bpmn-dialect.md": (1, OLD_DATA),
    "docs/design/tree-sovereignty.md": (1, OLD_DATA),
}
# Records of a day, where the old name is part of what was found. Each says so at its top or in its README.
RECORDS = ("docs/WP0_SURVEY.md", "docs/plans/desktop-replacement/")
SELF = (".github/scripts/old_name.py", ".github/scripts/test_old_name.py")


def left(text):
    """The lines that still hold the old name once the mirror's own names are taken out."""
    return [(n, line) for n, line in enumerate(text.splitlines(), 1) if OLD.search(MIRROR.sub("", line))]


def uses(text):
    return len(OLD.findall(MIRROR.sub("", text)))


def judge(path, text):
    """What is wrong with one file, in words, or None."""
    if path in SELF or path.startswith(RECORDS):
        return None
    if OLD.search(MIRROR.sub("", path)):
        return "%s: the file's own name has it" % path
    allowed, _ = FILES.get(path, (0, ""))
    found = uses(text)
    if found == allowed:
        return None
    if found < allowed:
        return "%s: has %d now, so lower its number from %d" % (path, found, allowed)
    return "\n".join(["%s: %d where %d may be" % (path, found, allowed)] + ["  %d: %s" % (n, line.strip()[:160]) for n, line in left(text)])


def repository():
    names = subprocess.run(["git", "ls-files", "-z"], capture_output=True, check=True).stdout.decode().split("\0")
    bad, seen = [], set()
    for path in filter(None, names):
        seen.add(path)
        if not os.path.isfile(path):  # a submodule, which has a repository of its own
            continue
        with open(path, "rb") as f:
            raw = f.read()
        said = judge(path, raw.decode("latin-1" if b"\0" in raw[:8000] else "utf-8", "replace"))
        if said:
            bad.append(said)
    bad += ["%s is on the list but isn't here any more" % p for p in FILES if p not in seen]
    return bad


# In a finished build everything the code says is one long run of text, so the uses are named, not counted.
IN_A_BUILD = re.compile(
    MIRROR.pattern
    + r"|aarso/nodes|aarso/objects3d|https://aarso\.dev/bpmn"  # reads what was saved before the rename
    r"|aarso\.widget\.privacy|Its self-reflection lens is Aarso"
)


def inside(name, raw):
    """The old name anywhere in one part of a build, in either of the ways a build writes text."""
    found = []
    for text in (raw.decode("latin-1"), raw.decode("utf-16-le", "replace") if name.endswith((".arsc", ".xml")) else ""):
        for m in OLD.finditer(IN_A_BUILD.sub(lambda k: "\1" * len(k.group()), text)):
            around = text[max(0, m.start() - 40) : m.end() + 40]
            found.append("%s: %s" % (name, re.sub(r"[^\x20-\x7e]+", " ", around).strip()))
    return found


def badging(path):
    home = os.environ.get("ANDROID_HOME", "")
    tools = sorted(os.listdir(os.path.join(home, "build-tools"))) if home else []
    aapt = os.path.join(home, "build-tools", tools[-1], "aapt2") if tools else "aapt2"
    return subprocess.run([aapt, "dump", "badging", path], capture_output=True, text=True, check=True).stdout


def identity(path, text):
    """An app's label, id and file name all have to say fonebrew."""
    bad = []
    if "fonebrew" not in os.path.basename(path).lower():
        bad.append("the file is called %s" % os.path.basename(path))
    ids = re.findall(r"^package: name='([^']*)'", text, re.M)
    if len(ids) != 1 or not re.fullmatch(r"dev\.fonebrew(\.\w+)*", ids[0]):
        bad.append("its id is %s" % ids)
    labels = re.findall(r"^application(?:-label[^:]*)?:(?:.*?label=)?'([^']*)'", text, re.M)
    if not labels or any("fonebrew" not in l.lower() for l in labels):
        bad.append("its label is %s" % sorted(set(labels)))
    return bad, (ids or ["?"])[0], sorted(set(labels))


def build(path):
    bad = []
    if path.endswith(".aab"):  # a bundle has no plain list of labels; the APKs made from the same code do
        if "fonebrew" not in os.path.basename(path).lower():
            bad.append("the file is called %s" % os.path.basename(path))
        print("%s" % os.path.basename(path))
    else:
        bad, app_id, labels = identity(path, badging(path))
        print("%s  id %s  label %s" % (os.path.basename(path), app_id, ", ".join(labels)))
    with zipfile.ZipFile(path) as z:
        for part in z.namelist():
            if OLD.search(part):
                bad.append("it holds a file called %s" % part)
            bad += inside(part, z.read(part))
    return ["%s: %s" % (os.path.basename(path), b) for b in bad]


def main(args):
    bad = [b for p in args for b in build(p)] if args else repository()
    if bad:
        print("The old name is where it shouldn't be:\n" + "\n".join(bad))
        return 1
    print("No old name where it shouldn't be.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
