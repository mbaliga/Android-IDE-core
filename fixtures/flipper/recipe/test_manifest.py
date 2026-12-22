import hashlib
import tempfile
import unittest
from pathlib import Path
from manifest import build_manifest


class ManifestTest(unittest.TestCase):
    def test_verified_digest_and_source_are_bound_to_the_request(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            data = b"\x7fELF reference app"
            (root / "fonebrew_reference.fap").write_bytes(data)
            (root / "build.log").write_text("successful build\n", encoding="utf-8")
            args = (root, "fap", "b" * 40, "owner/repo", 42, 1, "a" * 32)
            result = build_manifest(*args)
            self.assertEqual("b" * 40, result["source_sha"])
            self.assertEqual("a" * 32, result["request_nonce"])
            self.assertEqual(42, result["run_id"])
            self.assertEqual("88.2", result["sdk_api"])
            self.assertEqual(
                {"name": "fonebrew_reference.fap", "type": "fap", "size": len(data),
                 "sha256": hashlib.sha256(data).hexdigest()},
                result["artifacts"][0],
            )
            (root / "fonebrew_reference.fap").write_bytes(b"broken")
            with self.assertRaisesRegex(ValueError, "Expected an ELF"):
                build_manifest(*args)

    def test_missing_firmware_manifest_fails(self):
        import io
        import tarfile

        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with tarfile.open(root / "flipper-f7-update.tgz", "w:gz") as archive:
                archive.addfile(tarfile.TarInfo("empty"), io.BytesIO(b""))
            with self.assertRaisesRegex(ValueError, "Missing update.fuf"):
                build_manifest(root, "firmware", "b" * 40, "owner/repo", 42, 1, "")


if __name__ == "__main__":
    unittest.main()
