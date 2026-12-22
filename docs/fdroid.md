# Fonebrew on F-Droid

The `foss` build exists for F-Droid: `./gradlew :app:assembleFossRelease`, application id `dev.fonebrew.foss`.

It is the sideload build without the two things that need a closed Google library:

- Gemini Nano (Google's AICore library). Models you download run the same as in the other builds.
- The link to the watch app (Google Play services).

Settings, About, What leaves this phone says so. Everything else is the same code. Google's code is in
`core-engine/src/google`, which only `full` and `play` compile; `core-engine/src/foss` has the stand-ins.

## What keeps it that way

- `:app:checkNoTrackers` walks everything each build depends on, and fails if `foss` has a closed Google
  library or if any build has an analytics or crash-reporting kit.
- `FossBuildTest` runs inside the foss build and checks those classes can't be loaded.
- `ClosedLibrariesTest` fails if code outside `src/google` names one.
- `.github/scripts/no_closed_google.py some.apk` reads the finished APK. It runs in CI and needs only Python.

CI runs the first three on every push.

## The recipe

`docs/fdroid/dev.fonebrew.foss.yml` is a draft of the file F-Droid builds from. The store text is in
`fastlane/metadata/android/en-US`.

## What is left, and who can do it

| What | Who |
|---|---|
| Decide the licence before the first release there, and match it in the recipe (`License:`) | Owner |
| Tag a release (`v0.4.1` style). The repository has no version tags yet, and F-Droid builds from one | Owner |
| Merge the stack to `main`, so the tag points at a commit with the foss build in it | Owner |
| Run `fdroid build` and `fdroid scanner` on the recipe. Neither has been run: they need F-Droid's own build server image | Anyone with a Linux machine |
| Open the merge request on fdroiddata, under the owner's GitLab account | Owner |
| Accept it, and choose the warning labels. `NonFreeNet` is my reading of their rules; they may add one for models with their own terms | F-Droid's reviewers |
| Screenshots from a real phone | Owner |

Things a reviewer is likely to ask about:

- All submodules are public: `Hyle-Design-System`, `Shared-Libraries-asoc`, llama.cpp, stable-diffusion.cpp,
  Tesseract and Leptonica. The comments in the workflows that call the first two private are out of date.
- The chat map uses AntV G6, checked in as a minified file (`third_party/g6`). F-Droid may ask for it to be
  built from source. The page it runs in can't reach the network.
- `REQUEST_INSTALL_PACKAGES` is there to install builds from the user's own Git host, on their tap. The app
  never looks for its own updates.
- The build needs about 12 GB of memory for the two model engines.
