#!/usr/bin/env python3
"""Fails if an APK holds classes, services or files of a closed Google library or a reporting kit.

It reads every string in every .dex (class names are stored there as Lpackage/name/Class;) and the
names of the files in the APK. Only the Python standard library, so anyone can run it on any APK.
"""
import re
import sys
import zipfile

REFUSED = {
    "Google Play services": b"Lcom/google/android/gms/",
    "ML Kit": b"Lcom/google/mlkit/",
    "Firebase": b"Lcom/google/firebase/",
    "Google data transport": b"Lcom/google/android/datatransport/",
    "AICore (Gemini Nano)": b"Lcom/google/ai/edge/",
    "Play Core": b"Lcom/google/android/play/",
    "Play Billing": b"Lcom/android/billingclient/",
    "Install referrer": b"Lcom/android/installreferrer/",
    "Crash and usage reporting kits": rb"L(?:io/sentry|com/bugsnag|com/amplitude|com/mixpanel|com/segment|com/appsflyer|com/datadog|com/newrelic|com/facebook|com/microsoft/appcenter|com/posthog)/",
}

bad = False
for apk in sys.argv[1:]:
    with zipfile.ZipFile(apk) as z:
        dex = [n for n in z.namelist() if n.endswith(".dex")]
        if not dex:
            sys.exit(f"{apk}: no code in it, so nothing was checked")
        data = b"".join(z.read(n) for n in dex)
        if b"Ldev/fonebrew/" not in data:
            sys.exit(f"{apk}: Fonebrew's own classes weren't found, so the check can't be trusted")
        found = [name for name, pattern in REFUSED.items() if re.search(pattern, data)]
        # Libraries with a build stamp leave it as a file even when their classes are gone.
        found += [n for n in z.namelist() if re.search(r"play-services|firebase|mlkit|datatransport|aicore", n)]
    print(f"{apk}: {len(dex)} code files, {'found ' + ', '.join(found) if found else 'none of it there'}")
    bad = bad or bool(found)
sys.exit(1 if bad or len(sys.argv) < 2 else 0)
