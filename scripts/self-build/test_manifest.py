import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(__file__))
import manifest as m

KEY = "a" * 64
OTHER = "b" * 64


def ident(name, flavor, role, app_id, signers):
    return dict(name=name, flavor=flavor, role=role, application_id=app_id, signers=set(signers))


def good():
    return [
        ident("fonebrew-full-debug.apk", "full", "phone", "dev.fonebrew.full", [KEY]),
        ident("fonebrew-play-debug.apk", "play", "phone", "dev.fonebrew", [KEY]),
        ident("fonebrew-watch-full-debug.apk", "full", "watch", "dev.fonebrew.full", [KEY]),
        ident("fonebrew-watch-play-debug.apk", "play", "watch", "dev.fonebrew", [KEY]),
    ]


class ManifestTest(unittest.TestCase):
    def test_parse_badging(self):
        text = "package: name='dev.fonebrew.full' versionCode='33' versionName='0.4.2' platformBuildVersionName='16'\nsdkVersion:'31'"
        self.assertEqual(m.parse_badging(text), ("dev.fonebrew.full", 33))
        with self.assertRaises(ValueError):
            m.parse_badging("nothing here")

    def test_parse_signers(self):
        text = "Signer #1 certificate DN: CN=x\nSigner #1 certificate SHA-256 digest: " + KEY.upper() + "\nSigner #1 certificate SHA-1 digest: 00"
        self.assertEqual(m.parse_signers(text), {KEY})
        with self.assertRaises(ValueError):
            m.parse_signers("Verifies")

    def test_one_signer_across_all_four_is_accepted(self):
        self.assertEqual(m.check_identities(good()), KEY)

    def test_a_watch_signed_by_another_key_is_refused(self):
        ids = good()
        ids[2]["signers"] = {OTHER}
        with self.assertRaises(ValueError) as e:
            m.check_identities(ids)
        self.assertIn("different certificates", str(e.exception))

    def test_wrong_application_id_and_multi_signer_are_refused(self):
        ids = good()
        ids[1]["application_id"] = "dev.fonebrew.full"
        with self.assertRaises(ValueError):
            m.check_identities(ids)
        ids = good()
        ids[0]["signers"] = {KEY, OTHER}
        with self.assertRaises(ValueError):
            m.check_identities(ids)


if __name__ == "__main__":
    unittest.main()
