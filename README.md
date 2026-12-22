# **Fonebrew** — the open core (android-ide-core)

**Fonebrew is a coding agent for your phone that you can check.** It works from your phone, shows
what ran on the phone and what went to the cloud, and changes your code only after you approve it.

It's an Android app in beta. The latest build is 0.4.1 (32), on the
[`apk-dist`](https://github.com/mbaliga/Android-IDE-core/tree/apk-dist) branch. It isn't on Google
Play or F-Droid yet.

## What is here today
"Built" means that the code is on `main` and its tests run without a phone. How it behaves on a
phone is for the owner to check, and this list doesn't claim it.

| Part | State |
|---|---|
| Chat with models on the phone (GGUF files) or with cloud providers through your own key | Built |
| Every chat is a tree: branch from any message, go back, export it, back it up to your own Git host | Built |
| Give a message more or less weight, and compact the chat again from any point | Built |
| A **Council**: put one question to several models | Built |
| An agent that reads a repo, proposes changes and commits only the parts you approve | Built. It works through GitHub or Gitea, so it needs the internet, and it can't run commands or tests |
| Loops: agent steps drawn as a graph and saved as BPMN 2.0 | Built. Step, time and spending limits are optional and set for each run |
| How sure the model was of each word | Built for GGUF models on the phone. Not for cloud models or Gemini Nano |
| Raspberry Pi, Arduino, ESP and USB devices | Built, not checked on real boards |
| Noticing when an agent drifts off course | Not built. The hook for it is switched off |
| A model on the phone that picks which model does what | Not built |

## Binding rules (do not relax)
1. **No telemetry, analytics, or phoning home. Ever.** Fonebrew has no server and no analytics code.
   The builds that carry Google's own libraries (`full` and `play`) use them for the watch link and
   Gemini Nano. The `foss` build carries none. `docs/network.md` lists every connection the app makes.
2. **On-device is the default**; cloud is opt-in per use and visibly a **watched object**.
3. The council is a **Council** (mixture-of-agents), never "MoE".
4. **API keys** are encrypted in the Android Keystore, never logged, never sent anywhere
   but the provider they belong to.
5. Plan before code; small legible commits; **never claim on-device behaviour works** —
   the build env has no device; the owner verifies on the phone.

## The constellation
This is the **open core** of a family. The **design system** is open in
[`Hyle-Design-System`](https://github.com/mbaliga/Hyle-Design-System) (consumed via the
token contract). The **self-reflection lens** is the private `Aarso` repo (a real lens
installs into the core's inert `MirrorSeam`). The paid **Studio** layer (project-management
UX, the store-publish pipeline) attaches above core through clean seams (`DevelopTabs`,
`ProjectRoomSlot`) — so the open core ships free and complete on its own.

> Extracted from the Fonebrew monorepo per its `docs/EXTRACTION_PLAN.md`. Public-core history
> begins fresh here (orphan-start), so no proprietary code or history is carried in.

## Build
```
./gradlew :core-engine:testFullDebugUnitTest :core-engine:testPlayDebugUnitTest \
  :core-engine:checkLicense :watch-bridge:test \
  :watchbrew:testFullDebugUnitTest :watchbrew:testPlayDebugUnitTest   # the JVM gate, as in CI
```
JDK 17, Android SDK (`local.properties` → `sdk.dir`), NDK `28.2.13676358`, CMake `3.31.6`.
`git submodule update --init --recursive` for the native (llama.cpp / stable-diffusion.cpp)
assemble; the unit-test gate above does not require the native build.

## Licence
The app is free software under **GPL-3.0-or-later**, so anyone who passes on a changed copy has to
offer its source too. The open formats (`contracts/`, `schemas/`, `fixtures/`, `docs/ratified/`) are
under **Apache-2.0**, so any tool can read and write them. [`LICENSING.md`](LICENSING.md) has the
full map, and [`TRADEMARKS.md`](TRADEMARKS.md) covers the name.
