#!/usr/bin/env python3
"""Compares two APKs file by file and says whether they are the same build.

    python3 compare_apks.py one.apk two.apk

A signature is the one thing two honest builds of the same source can't share, so signature files are left
out, and so is the signing block that sits outside the files. Everything else has to match: which files are
there, their order, their contents, how they are packed and their dates. Only the standard library is used.
"""
import hashlib
import os
import re
import sys
import zipfile

SIGNATURE = re.compile(r"META-INF/(.*\.(SF|RSA|DSA|EC)|MANIFEST\.MF)$")


def contents(path):
    with zipfile.ZipFile(path) as z:
        return [
            (i.filename, hashlib.sha256(z.read(i)).hexdigest(), i.file_size, i.compress_type, i.compress_size, i.date_time)
            for i in z.infolist() if not SIGNATURE.match(i.filename)
        ]


def whole(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def main(a, b):
    one, two = contents(a), contents(b)
    if len(one) < 10:
        sys.exit(f"{a} holds {len(one)} files. That isn't an app.")
    first, second = {e[0]: e for e in one}, {e[0]: e for e in two}
    out = []
    out += [f"only in the first: {n}" for n in first if n not in second]
    out += [f"only in the second: {n}" for n in second if n not in first]
    for n in first:
        if n in second and first[n] != second[n]:
            x, y = first[n], second[n]
            why = [w for w, i in (("contents", 1), ("size", 2), ("packing", 3), ("packed size", 4), ("date", 5)) if x[i] != y[i]]
            out.append(f"differs ({', '.join(why)}): {n}")
    if not out and [e[0] for e in one] != [e[0] for e in two]:
        out.append("the same files in a different order")
    # One number for the contents, the same for a signed and an unsigned copy of a build.
    digest = hashlib.sha256("".join(f"{e[0]}\0{e[1]}\n" for e in one).encode()).hexdigest()
    lines = [
        f"## {'The same build' if not out else 'Not the same build'}", "",
        f"{len(one)} files compared, {len(out)} differences.", "",
        f"- First: `{whole(a)}`", f"- Second: `{whole(b)}`", f"- Contents without the signature: `{digest}`", "",
    ] + [f"- {l}" for l in out[:200]]
    text = "\n".join(lines) + "\n"
    print(text)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write(text)
    return 1 if out else 0


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    sys.exit(main(*sys.argv[1:]))
