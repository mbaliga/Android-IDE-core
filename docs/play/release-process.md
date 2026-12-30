# Play release process (play flavor)

The Play build is the `play` flavor (`dev.fonebrew`): policy-safe catalog, no
overlay bubble / screen capture, and a way to report an answer in the app. The sideload build
stays `full` (`dev.fonebrew.full`) on the `apk-dist` branch.

## One-time setup (owner)

1. **Upload keystore** (never committed; `keystore.properties` is gitignored):
   ```bash
   keytool -genkeypair -v -keystore fonebrew-upload.keystore -alias fonebrew-upload \
     -keyalg RSA -keysize 2048 -validity 10000
   ```
   Store the file OUTSIDE the repo. Create `keystore.properties` at the repo root:
   ```properties
   storeFile=/absolute/path/fonebrew-upload.keystore
   storePassword=…
   keyAlias=fonebrew-upload
   keyPassword=…
   ```
   (CI alternative: env vars `FONEBREW_KEYSTORE_FILE/_PASSWORD/_ALIAS`, `FONEBREW_KEY_PASSWORD`.)
2. Play Console: create the app (`dev.fonebrew`), **enroll in Play App Signing**
   (Google holds the app key; the keystore above is only the upload key).
3. Fill: Data safety (`data-safety.md`), content rating (`content-rating.md`),
   GenAI declaration (`genai-declaration.md`), privacy policy URL (hosting —
   owner decision; repo is private so raw links won't serve).
4. **Set the output-report email** in
   `core-engine/src/play/java/dev/fonebrew/flavor/InvocationFeatures.kt` (`FLAG_REPORT_EMAIL`).

## Console declarations needed

- **Foreground service, dataSync**. Three services in the Play build declare it:
  - `GenerationService`: keeps an answer going while the app is in the background,
    whether a model on the phone or one in the cloud is writing it.
  - `DownloadService`: keeps a model download that the person started going, with its
    progress in a notification.
  - `WorkdeckService`: shows Fonebrew on a Kindle that the person has paired, over
    their own Wi-Fi. It is declared, but no screen of the Play build opens its set-up
    today. Before filling in the declaration, either give it a way in and show that in
    the video Google asks for, or take the service out of the Play manifest.
  The Play flavor has **no** specialUse, mediaProjection or SYSTEM_ALERT_WINDOW
  (`WorkdeckService` adds mediaProjection in the `full` manifest only).
- Note: Android 15+ budgets dataSync (~6h/day). Downloads resume from `.part`
  via Range requests, so interruption is cheap.

## Build & sign in CI (GitHub Actions — chosen path)

The signed AAB is built by `.github/workflows/release-play.yml`. The upload key
lives ONLY in repository Secrets (never committed); the workflow base64-decodes it
to an ephemeral file and points the build's `FONEBREW_KEYSTORE_*` env vars at it.

**One-time — add these repository secrets** (Settings → Secrets and variables →
Actions → New repository secret), on the **core** repo (`Android-IDE-core`), which
is what produces the AAB — Studio is not part of this build:

| Secret | Value |
|---|---|
| `FONEBREW_KEYSTORE_BASE64` | `base64 -w0 fonebrew-upload.keystore` (the upload keystore, encoded) |
| `FONEBREW_KEYSTORE_PASSWORD` | store password |
| `FONEBREW_KEYSTORE_ALIAS` | key alias (e.g. `fonebrew-upload`) |
| `FONEBREW_KEY_PASSWORD` | key password |

The same four secrets sign trial builds (Actions → CI → Run workflow). With them, each "Fonebrew
trial" installs over the last one and keeps its data. Without them every trial has a new key, so
Android asks for the old one to be removed first.

Constraints, up front: the native cross-compile is memory-heavy (the job adds 12 GB
swap, same as CI's native-assemble canary); and on this **private** repo the job
won't start at all if Actions minutes / the spending limit are exhausted (runs die
in ~3-6 s with no runner assigned — an account-level billing block, not a code
error; see `docs/STATE.md` §9). Resolve minutes before expecting a green run.

Automated Play upload (service-account JSON + `r0adkll/upload-google-play`) is
deliberately not wired yet — no Play service account exists. The workflow produces
the AAB as a downloadable artifact; upload it by hand for now.

## Each release

1. Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts`, commit.
2. Tag it: `git tag v0.1.0 && git push origin v0.1.0` (or run the workflow via
   **Actions → Release (Play AAB) → Run workflow**). The workflow runs the gate
   (`testFullDebugUnitTest testPlayDebugUnitTest checkLicense`), builds
   `:app:bundlePlayRelease`, verifies the AAB is signed, and uploads it.
3. Download the `fonebrew-play-release-aab` artifact from the run summary →
   `fonebrew-play-release.aab`.
4. Upload to **closed testing** first (new personal accounts: Play requires a
   closed test with ≥12 testers for 14 days before production — verify current
   requirement in the Console).
5. Screenshots for the listing come from the owner's phone (no emulator exists
   in the build environment); see `store-listing.md`.

### Local alternative (no CI)

`keystore.properties` at the repo root (gitignored) + `./gradlew :app:bundlePlayRelease`
produces the same signed AAB on your machine. Same output path:
`app/build/outputs/bundle/playRelease/fonebrew-play-release.aab`.
