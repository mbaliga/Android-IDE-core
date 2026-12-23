# Reproducible builds

The same commit should give the same APK, whoever builds it. Then anyone can check that a download was made
from the public source and nothing else.

## Check a download yourself

You need Linux, Java 17, Python 3 and the Android SDK with `platforms;android-36`, `build-tools;36.0.0`,
`ndk;28.2.13676358` and `cmake;3.31.6`. Allow 16 GB of memory (with swap) and 20 GB of disk.

```
git clone --recurse-submodules https://github.com/mbaliga/Android-IDE-core.git
cd Android-IDE-core
git checkout <the commit the release names>
git submodule update --init --recursive
./gradlew --no-build-cache :app:assembleFossRelease
python3 .github/scripts/compare_apks.py app/build/outputs/apk/foss/release/fonebrew-foss-release-unsigned.apk the-one-you-downloaded.apk
```

It compares the two file by file: which files there are, their order, contents, packing and dates. The
signature is left out, because only the publisher can make that. "The same build" means everything else
matched.

## How it is tested

`.github/workflows/reproducible.yml` builds the foss release twice from one commit, on two machines, in two
folders, with different time zones and languages, native engines included and the build cache off. It then
runs the same script and puts the hashes in the run's summary. It runs when a build file changes and when
started by hand.

It covers the foss release APK. The other two builds use the same code and settings but aren't compared.
The Play bundle can't be: Google re-signs it and adds its own list of dependencies.
It also shows only that two GitHub machines agree. A third person's build is the stronger proof.

## What had to be pinned

- Tools: Gradle, Android plugin, Kotlin, NDK, CMake and every library have exact versions.
- Native code: no path from the build machine and no build id in the libraries (`-ffile-prefix-map`,
  `--build-id=none`), in all three native modules.
- `dependenciesInfo.includeInApk = false`: that block is encrypted for Google with a new key every time.
- `vcsInfo.include = false`: it depends on whether the source came with its `.git` folder.
- `isCrunchPngs = false`: the crunched pictures can differ between machines.
- No build time, user name or machine name goes into the app.
