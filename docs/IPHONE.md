# Fonebrew for iPhone and iPad

The app's own Kotlin, compiled for iOS where it stands, with screens written in SwiftUI.

| Folder | What is in it |
|---|---|
| `portable/core` | Takes the shared files of `core-engine` as they are. `sources.txt` and `app-sources.txt` say which, and what is swapped where an iPhone has no such thing. `src/commonMain/kotlin/shim` is the part of Java and Android they lean on, written in plain Kotlin. |
| `portable/phone` | One class for each room: plain values to show, and calls to make. `src/iosMain` holds the iPhone's own parts: the Keychain, PDF and photo reading, speech, video, and quiet work. |
| `iphone/App` | The screens. |
| `iphone/Llama` | `llama_jni.cpp`, the same bridge to llama.cpp as on Android, as plain C. |
| `iphone/Tour` | A walk through the app that keeps a picture of each room. |

Nothing in `core-engine` is changed for this. When a file there no longer holds a line that is swapped, the build stops and names it.

## What an iPhone does differently

- iOS lets no app start another program. Commands, builds and tests run on your Git host, and the app says so. There is no terminal.
- Git works over https. SSH, USB boards, the watch, the Kindle and Termux are left out.
- Models run through llama.cpp on the graphics chip. iOS stops that work when the app leaves the screen, so a reply waits and goes on when you come back.
- iOS decides when a closed app may work. A loop with a time of its own may start late, and catches up when Fonebrew opens.
- Making a picture or a video needs a provider with your own key. Stable Diffusion on the phone is left out.
- Keys are in the Keychain, on this device only. Chats, documents and models stay out of iCloud backup.

## Building

On a Mac with Xcode 26, Java 17 and XcodeGen:

```
git submodule update --init core-engine/src/main/cpp/llama.cpp
cd iphone && xcodegen generate && open Fonebrew.xcodeproj
```

The shared code's tests: `cd portable && ./gradlew :phone:iosSimulatorArm64Test :core:iosSimulatorArm64Test`.
GitHub does all of it in `.github/workflows/iphone.yml`.

## Sending it to TestFlight

The `testflight` job signs and sends a build. It runs only when somebody starts it by hand, and only once the
`apple-signing` environment exists with `APPLE_TEAM_ID`, `ASC_KEY_ID`, `ASC_ISSUER_ID` and `ASC_KEY_P8` in it.
Apple makes and keeps the certificate, so none is stored here.
