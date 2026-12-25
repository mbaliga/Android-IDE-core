# Fonebrew on Ubuntu Touch

The whole app on the phone, with no second computer. Two programs in one click package:

- `app/`: the window, in Qt 5 and QML. It draws the rooms: Chat in the middle, with Chats, Settings, To-do
  and Develop around it, and Loops, the tree and search on top.
- `core/`: everything behind it. This is the Kotlin that also runs on Android, compiled where it is
  (`core/files.txt` lists the files) for a small Java runtime that comes inside the package. What Android
  gives an app (settings, files, the main thread) comes from a few small classes in `core/src/phone`.

They exchange JSON lines through a pipe: [PROTOCOL.md](PROTOCOL.md). Models on the phone run in llama.cpp,
the same pinned version and the same two files on top of it as on Android (`native/`).

## Build it

```bash
./gradlew -p ubuntu-touch/core jars test   # the core and its tests; JDK 21
ubuntu-touch/package/parts.sh              # the Java runtime, the jars, a shell with tools
cd ubuntu-touch && clickable build         # the window, the model library and the package
```

`parts.sh` builds for the processor it runs on, so an arm64 package is made on an arm64 machine. CI does
that (`.github/workflows/ubuntu-touch.yml`) and keeps the package with each run. For a phone on 20.04, put
`CLICKABLE_FRAMEWORK=ubuntu-sdk-20.04.1` before `clickable build`.

To see the window without a phone or a model: `tools/look.sh <program> <folder>` opens it against a
stand-in core and saves a picture of every room.

## Inside the confinement

The package asks for `networking`, `content_exchange`, `content_exchange_source` and `keep-display-on`,
which the OpenStore accepts without a person looking at it first. What follows from that:

- An app may run only programs from its own package or its own data folder. So the package brings a shell
  and BusyBox's tools. The terminal and the agent's tests use those.
- There is no terminal device. The terminal takes a line at a time, and programs that draw on the whole
  screen don't work in it.
- Ubuntu Touch pauses an app when you leave it or the screen goes off. Fonebrew keeps the screen on while
  it is working. Loops that were due while it was closed run when it is open again.

## Not here yet

Speaking and listening, words in photos, videos, making pictures, and USB. They use Android's own parts, or
libraries that haven't been built for this phone.

The Android app also has these, which the window doesn't show yet: colour in the editor,
choosing several chats at once, copies of chats in a Git repository, and theme files of your own. One file with a
copy of everything works both ways between the two.

Nothing here has run on a real Ubuntu Touch phone yet.
