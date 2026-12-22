"""Validate collected output and write a manifest for the exact Fonebrew workflow run."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import tarfile

FIRMWARE = "1.5.1"
FIRMWARE_SHA = "9e810dc399e027e48ce07751df72168abbb19065"
SDK_API = "88.2"
SDK_SHA = "dfde39df32ba8a9789b26afc1d702579ad8399a1c285770637cfe3287b2e2ffe"

OUTPUTS = {
    "fap": {"fonebrew_reference.fap": "fap", "build.log": "log"},
    "firmware": {
        "flipper-f7-update.tgz": "firmware_update",
        "flipper-f7-firmware.elf": "symbols",
        "build.log": "log",
    },
}


def build_manifest(directory, recipe, source_sha, repository, run_id, attempt, nonce):
    if not re.fullmatch(r"[a-f0-9]{40}", source_sha):
        raise ValueError("A full source SHA is required")
    if nonce and not re.fullmatch(r"[a-f0-9]{32}", nonce):
        raise ValueError("Invalid request nonce")
    if run_id < 1 or attempt < 1:
        raise ValueError("Invalid workflow run")

    files = []
    for name, kind in OUTPUTS[recipe].items():
        path = directory / name
        if path.is_symlink() or not path.is_file() or path.stat().st_size == 0:
            raise ValueError(f"Missing or empty output: {name}")
        with path.open("rb") as stream:
            if kind in {"fap", "symbols"} and stream.read(4) != b"\x7fELF":
                raise ValueError(f"Expected an ELF: {name}")
            stream.seek(0)
            digest = hashlib.sha256()
            for block in iter(lambda: stream.read(64 * 1024), b""):
                digest.update(block)
            sha = digest.hexdigest()
        if kind == "firmware_update":
            with tarfile.open(path, "r:gz") as archive:
                if not any(entry.isfile() and Path(entry.name).name == "update.fuf" for entry in archive):
                    raise ValueError("Missing update.fuf in the firmware package")
        files.append({"name": name, "type": kind, "size": path.stat().st_size, "sha256": sha})
    return {
        "schema_version": 1,
        "repository": repository,
        "workflow": "flipper-build.yml",
        "run_id": run_id,
        "run_attempt": attempt,
        "request_nonce": nonce or None,
        "source_sha": source_sha,
        "recipe": recipe,
        "target": "f7",
        "firmware_version": FIRMWARE,
        "firmware_sha": FIRMWARE_SHA,
        "sdk_api": SDK_API,
        "sdk_sha256": SDK_SHA,
        "toolchain": "ufbt-0.2.6+flipper-39" if recipe == "fap" else "fbt-flipper-39",
        "artifacts": files,
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("directory", type=Path)
    parser.add_argument("recipe", choices=OUTPUTS)
    parser.add_argument("source_sha")
    args = parser.parse_args()
    content = build_manifest(
        args.directory, args.recipe, args.source_sha, os.environ["GITHUB_REPOSITORY"],
        int(os.environ["GITHUB_RUN_ID"]), int(os.environ["GITHUB_RUN_ATTEMPT"]), os.environ.get("FONEBREW_NONCE", ""),
    )
    (args.directory / "manifest.json").write_text(json.dumps(content, indent=2) + "\n", encoding="utf-8")
    for entry in content["artifacts"]:
        print(f'Verified {entry["name"]}: {entry["size"]} bytes, SHA-256 {entry["sha256"]}')


if __name__ == "__main__":
    main()
