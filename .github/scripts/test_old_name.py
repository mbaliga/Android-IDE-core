#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import old_name as o

GOOD = """package: name='dev.fonebrew.full.trial' versionCode='32' versionName='0.4.1'
application-label:'Fonebrew trial'
application-label-en-GB:'Fonebrew trial'
application: label='Fonebrew trial' icon='res/a.xml'
launchable-activity: name='dev.fonebrew.ui.MainActivity'  label='' icon=''
"""


class OldName(unittest.TestCase):
    def test_the_mirrors_names_are_fine_and_the_apps_are_not(self):
        self.assertIsNone(o.judge("a.kt", "val aarsoEventLog = AarsoEventLog(AarsoFileEventSink.forContext(c))"))
        self.assertIsNone(o.judge("a.md", "The Aarso mirror is separate. See aarso-drift.md."))
        for wrong in ["Open with Aarso", "package dev.aarso.app", "aarso-sd.apk", "AARSO"]:
            self.assertIn("1 where 0", o.judge("a.kt", wrong), wrong)

    def test_a_listed_file_holds_its_number_and_no_more(self):
        path, (n, _) = next((p, v) for p, v in o.FILES.items() if v[1] == o.OLD_DATA)
        self.assertIsNone(o.judge(path, "aarso/x\n" * n))
        self.assertIn("%d where %d" % (n + 1, n), o.judge(path, "aarso/x\n" * (n + 1)))
        self.assertIn("lower its number", o.judge(path, ""))

    def test_a_file_can_not_be_called_it(self):
        self.assertIn("own name", o.judge("src/dev/aarso/A.kt", ""))

    def test_a_build_says_fonebrew(self):
        self.assertEqual(o.identity("out/fonebrew-full-debug.apk", GOOD)[0], [])
        for path, text in [("app-full-debug.apk", GOOD), ("fonebrew.apk", GOOD.replace("Fonebrew trial'\napplication-label-en", "Aarso'\napplication-label-en")),
                           ("fonebrew.apk", GOOD.replace("dev.fonebrew.full.trial", "dev.aarso.full")), ("fonebrew.apk", "")]:
            self.assertTrue(o.identity(path, text)[0], path)

    def test_text_inside_a_build(self):
        self.assertEqual(o.inside("classes.dex", b"\x0daarso/nodes/\x00\x20Ldev/fonebrew/domain/mirror/AarsoEventLog;\x00"), [])
        self.assertEqual(len(o.inside("lib/x.so", b"\x00aarso-sd\x00")), 1)
        self.assertEqual(len(o.inside("resources.arsc", "Aarso".encode("utf-16-le"))), 1)


if __name__ == "__main__":
    unittest.main()
