#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Reads finished click packages for the app's old name, by the rules of .github/scripts/old_name.py.

  old_name_check.py <click> [...]    the file's name, the package's name and title, the name under its icon,
                                     and all the text inside, that of the jars included
"""
import importlib.util
import io
import json
import os
import re
import sys
import tarfile
import zipfile

RULES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../.github/scripts/old_name.py")
spec = importlib.util.spec_from_file_location("old_name", RULES)
rules = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rules)


def members(raw):
    """The parts of an ar file, which is what a click is."""
    if not raw.startswith(b"!<arch>\n"):
        raise ValueError("this is no click package")
    at = 8
    while at + 60 <= len(raw):
        name, size = raw[at : at + 16].decode().strip().rstrip("/"), int(raw[at + 48 : at + 58])
        yield name, raw[at + 60 : at + 60 + size]
        at += 60 + size + size % 2


def files(raw):
    """Every file in a click by its place in it, those in its jars as well."""
    for part, data in members(raw):
        if ".tar" not in part:
            continue
        with tarfile.open(fileobj=io.BytesIO(data)) as tar:
            for f in tar:
                if not f.isfile():  # a folder or a link: only its name can say something
                    yield f.name + (" -> " + f.linkname if f.linkname else ""), None
                    continue
                body = tar.extractfile(f).read()
                if f.name.endswith(".jar"):
                    with zipfile.ZipFile(io.BytesIO(body)) as jar:
                        for n in jar.namelist():
                            yield f.name + "!" + n, jar.read(n)
                else:
                    yield f.name, body


def check(path):
    name, bad, title, shown, seen, classes = os.path.basename(path), [], None, None, 0, 0
    if not name.startswith("fonebrew"):
        bad.append("the file is called %s" % name)
    with open(path, "rb") as f:
        raw = f.read()
    for place, body in files(raw):
        seen += 1
        if rules.OLD.search(rules.MIRROR.sub("", place)):
            bad.append("it holds a file called %s" % place)
        classes += ".jar!" in place and place.endswith(".class")
        # The Java runtime's own cache of the classes in the jars, which are read here one by one. The gaps
        # between its entries hold scraps of names, so a mirror name can end up cut short there.
        if body is None or place == "./core/fonebrew.jsa":
            continue
        bad += rules.inside(place, body)
        if place in ("./manifest", "manifest"):
            m = json.loads(body)
            title = m["title"]
            if title != "Fonebrew" or not m["name"].startswith("fonebrew"):
                bad.append("it is %s, with the title %s" % (m["name"], title))
        if place.endswith(".desktop") and "!" not in place:
            named = re.search(rb"^Name=(.*)$", body, re.M)
            if named:
                shown = named.group(1).decode()
            if not named or shown != "Fonebrew":
                bad.append("%s has the name %s" % (place, shown if named else "of nothing"))
    if title is None or shown is None:
        bad.append("its title or the name under its icon wasn't found")
    if not classes:
        bad.append("no classes were found in it to read")
    print("%s  title %s  under its icon %s  %d files read, %d of them classes" % (name, title, shown, seen, classes))
    return ["%s: %s" % (path, b) for b in bad]


if __name__ == "__main__":
    wrong = [b for p in sys.argv[1:] for b in check(p)]
    if not sys.argv[1:]:
        sys.exit(__doc__)
    print("The old name is where it shouldn't be:\n" + "\n".join(wrong[:60]) if wrong else "No old name where it shouldn't be.")
    sys.exit(1 if wrong else 0)
