#!/usr/bin/env python3
"""Emit the I08 artifact manifest for a phone-triggered self-build, or fail.

Identity is read from each APK with the Android build tools (aapt2 + apksigner), never from a file
name. The run fails unless every APK -- both flavors, phone and watch -- is signed by ONE certificate:
that is the stable-signing-identity rule (I09), and it is what lets the Wearable Data Layer deliver
between a built phone/watch pair. The phone re-reads every APK itself before installing; this
manifest is a claim it cross-checks, not something it trusts.
"""
import hashlib
import json
import os
import re
import subprocess
import sys

# (output file name, gradle output path, flavor, role)
APKS = [
    ("fonebrew-full-debug.apk", "app/build/outputs/apk/full/debug", "full", "phone"),
    ("fonebrew-play-debug.apk", "app/build/outputs/apk/play/debug", "play", "phone"),
    ("fonebrew-watch-full-debug.apk", "watchbrew/build/outputs/apk/full/debug", "full", "watch"),
    ("fonebrew-watch-play-debug.apk", "watchbrew/build/outputs/apk/play/debug", "play", "watch"),
]
EXPECTED_ID = {"full": "dev.fonebrew.full", "play": "dev.fonebrew"}
SHA256 = re.compile(r"^[a-f0-9]{64}$")


def parse_badging(text):
    """(package name, version code) from `aapt2 dump badging` output."""
    m = re.search(r"package: name='([^']+)' versionCode='(\d+)'", text)
    if not m:
        raise ValueError("no package line in aapt2 badging output")
    return m.group(1), int(m.group(2))


def parse_signers(text):
    """Set of SHA-256 certificate digests from `apksigner verify --print-certs` output."""
    digests = set(d.lower() for d in re.findall(r"certificate SHA-256 digest: ([0-9a-fA-F]{64})", text))
    if not digests:
        raise ValueError("no signer certificate in apksigner output")
    return digests


def check_identities(identities):
    """identities: list of dicts with name, flavor, role, application_id, signers. Returns the one signer digest."""
    all_signers = set()
    for i in identities:
        if len(i["signers"]) != 1:
            raise ValueError("%s is not signed by exactly one certificate" % i["name"])
        if i["application_id"] != EXPECTED_ID[i["flavor"]]:
            raise ValueError("%s has application id %s, expected %s" % (i["name"], i["application_id"], EXPECTED_ID[i["flavor"]]))
        all_signers |= i["signers"]
    if len(all_signers) != 1:
        raise ValueError("APKs are signed by %d different certificates; a stable identity needs exactly one" % len(all_signers))
    return next(iter(all_signers))


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def run(cmd):
    return subprocess.run(cmd, check=True, capture_output=True, text=True).stdout


def build(out_dir, build_tools, env):
    aapt2 = os.path.join(build_tools, "aapt2")
    apksigner = os.path.join(build_tools, "apksigner")
    os.makedirs(out_dir, exist_ok=True)
    identities, artifacts = [], []
    for name, folder, flavor, role in APKS:
        found = [f for f in os.listdir(folder) if f.endswith(".apk")]
        if len(found) != 1:
            raise ValueError("expected exactly one APK in %s, found %s" % (folder, found))
        src = os.path.join(folder, found[0])
        pkg, code = parse_badging(run([aapt2, "dump", "badging", src]))
        signers = parse_signers(run([apksigner, "verify", "--print-certs", src]))
        identities.append(dict(name=name, flavor=flavor, role=role, application_id=pkg, version_code=code, signers=signers))
        dest = os.path.join(out_dir, name)
        with open(src, "rb") as a, open(dest, "wb") as b:
            b.write(a.read())
    signer = check_identities(identities)
    for i in identities:
        dest = os.path.join(out_dir, i["name"])
        artifacts.append({
            "name": i["name"], "type": "apk", "size": os.path.getsize(dest), "sha256": sha256_file(dest),
            "application_id": i["application_id"], "version_code": i["version_code"],
            "signer_sha256": signer, "flavor": i["flavor"], "role": i["role"],
        })
    log = os.path.join(out_dir, "self-build-tests.log")
    if os.path.exists(env["TEST_LOG"]):
        with open(env["TEST_LOG"], "rb") as a, open(log, "wb") as b:
            b.write(a.read()[-200000:])
        artifacts.append({"name": "self-build-tests.log", "type": "log", "size": os.path.getsize(log), "sha256": sha256_file(log)})
    manifest = {
        "schema_version": 1,
        "run_id": int(env["GITHUB_RUN_ID"]),
        "run_attempt": int(env["GITHUB_RUN_ATTEMPT"]),
        "repository": env["GITHUB_REPOSITORY"],
        "workflow": "self-build.yml",
        "request_nonce": env["FONEBREW_NONCE"],
        "source_sha": env["FONEBREW_SOURCE"],
        "target": "android",
        "recipe": "self-build",
        "toolchain": "jdk17-sdk36-ndk28.2.13676358-cmake3.31.6",
        "artifacts": artifacts,
    }
    with open(os.path.join(out_dir, "manifest.json"), "w") as f:
        json.dump(manifest, f, indent=2, sort_keys=True)
    return manifest


if __name__ == "__main__":
    try:
        build(sys.argv[1], sys.argv[2], os.environ)
    except (ValueError, subprocess.CalledProcessError, KeyError, OSError) as e:
        print("::error::self-build manifest refused: %s" % e)
        sys.exit(1)
