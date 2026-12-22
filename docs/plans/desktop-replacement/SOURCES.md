# Sources, pins and verification provenance

Retrieved/reviewed **28 November 2026**. Branch/commit snapshots are immutable; upstream `dev`, `main`, `master`, wiki and documentation URLs are living references and must be rechecked/pinned during implementation. A reference implementation is a protocol/design source, not automatic permission to copy its code into a project with different dependency/license requirements.

## IDE-core source and integration pins

| Source | Pin / link | Use |
|---|---|---|
| Main | [03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d](https://github.com/mbaliga/Android-IDE-core/tree/03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d) | Current namespace, Android PTY, authority/receipts, device seams, workflows and baseline. |
| Development / PR25 | [e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9](https://github.com/mbaliga/Android-IDE-core/tree/e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9) | Git/editor/terminal/workspace/layout/agent engines and working build/fixture fixes. |
| Execution-fabric / PR21 | [753bf5b0700f765ea1fd6b83b991d5eb17d5a0e8](https://github.com/mbaliga/Android-IDE-core/tree/753bf5b0700f765ea1fd6b83b991d5eb17d5a0e8) | Runtime/Termux/mirror/coordinator, Kindle and Workdeck donor code. |
| Native port proof / PR27 | [14517e5eb4b91b490c9e8b4bcdaafa3072f1ec50](https://github.com/mbaliga/Android-IDE-core/tree/14517e5eb4b91b490c9e8b4bcdaafa3072f1ec50) | Distinguish Fonebrew OS portability from Android application compatibility. |
| Remaining branch heads | [branch-inventory.json](branch-inventory.json) | All 31 exact refs, ancestry/patch metadata and dispositions. |

Exact source-file links and CI run links are adjacent to the relevant findings in [BRANCH_AUDIT.md](BRANCH_AUDIT.md). Important inspected failing jobs: main checkout `140931466747`, main host fixture `140931466670`, and PR21 Android compilation `108173255466`. Their workflow run IDs are `46129539082`, `46129539005` and `36165842318` respectively.

Repository instructions examined: current `CLAUDE.md`, `CONTRIBUTING.md`, `docs/STATE.md`, `HANDOFF_STATE.md`, workflow definitions, dependency/license configuration and shared-component boundaries. No repository `AGENTS.md` was found in the audited branch heads. Current code/module paths outrank stale narrative references to the former app tree.

## Companion repositories

| Source | Pin / link | Finding or required use |
|---|---|---|
| Fylz workspace/operation contract / PR18 | [64f3fb8755a784add84d97d6d85514d881e56c9c](https://github.com/mbaliga/Fyl-Manager/tree/64f3fb8755a784add84d97d6d85514d881e56c9c) | Preserve file ownership; finish actual operation endpoint and correct flavor/package handoff. |
| Fylz transfer engine / PR19 | [33296aa943543c8fbebd7ab09a373ec8e4d9fc70](https://github.com/mbaliga/Fyl-Manager/tree/33296aa943543c8fbebd7ab09a373ec8e4d9fc70) | Continue the working transfer/archive engine; do not replace it with an older contract branch. |
| Assay execution contract | [fd9d6386f45820eb87e322fc482848d9021c8f65](https://github.com/mbaliga/Assay/tree/fd9d6386f45820eb87e322fc482848d9021c8f65) | Carry full request/result identity and independently assess evidence. |

## Official Flipper sources

| Primary source | Engineering implication |
|---|---|
| [Mobile app](https://docs.flipper.net/zero/mobile-app) | The official companion can handle supported mobile management/update operations. It is not evidence that Fonebrew has build/debug/DFU parity. |
| [CLI](https://docs.flipper.net/zero/development/cli) | Implement and validate the actual USB serial/CLI workflow and connection ownership. |
| [Protocol envelope](https://github.com/flipperdevices/flipperzero-protobuf/blob/dev/flipper.proto) | Preserve command identity, status and continuation semantics with bounded protobuf framing. |
| [Storage protocol](https://github.com/flipperdevices/flipperzero-protobuf/blob/dev/storage.proto) | Device storage operations require real request/reply handling and Fylz-owned file semantics. |
| [System protocol](https://github.com/flipperdevices/flipperzero-protobuf/blob/dev/system.proto) | Device information, update/reboot and state-related operations need version-aware handling. |
| [Application protocol](https://github.com/flipperdevices/flipperzero-protobuf/blob/dev/application.proto) | Application launch/control is separate from copying bytes. |
| [uFBT](https://github.com/flipperdevices/flipperzero-ufbt) | Pin SDK/API and real host components; an Android ARM64 build lane needs compatibility proof. |
| [Firmware repository](https://github.com/flipperdevices/flipperzero-firmware) | Official build instructions and supported host configurations; source/submodules and toolchain versions must be captured. |
| [FBT documentation](https://developer.flipper.net/flipperzero/doxygen/fbt.html) | Full firmware build is a separate workflow from external-app compilation. |
| [OTA update specification](https://github.com/flipperdevices/flipperzero-firmware/blob/dev/documentation/OTA.md) | Normal update packages and their staged contents differ from raw DFU restoration. |
| [Firmware recovery](https://docs.flipper.net/zero/basics/firmware-update/firmware-recovery) | The desktop recovery workflow defines functionality Fonebrew must actually replace for complete M1 recovery independence. |
| [Developer Board update](https://developer.flipper.net/flipperzero/doxygen/dev_board_fw_update.html) | The Wi-Fi accessory has its own ESP flashing/toolchain workflow. |
| [Pinned qFlipper reference](https://github.com/flipperdevices/qFlipper/tree/1d26683ff5b751f219a4e40443b7c8355eb39469) | Inspect RPC session startup, DfuSe parser/device operations and recovery sequencing as primary reference; review license before code reuse. |

Useful qFlipper reference paths at that pin: `backend/flipperzero/rpc/startrpcoperation.cpp`, `dfu/dfusedevice.cpp`, `dfu/dfusefile.cpp`, `backend/flipperzero/recovery.cpp`. Protocol generation must pin a specific compatible protobuf schema/firmware API at implementation time; this plan does not claim a universal schema version.

## Android and local runtime sources

| Primary source | Engineering implication |
|---|---|
| [Android UsbManager](https://developer.android.com/reference/android/hardware/usb/UsbManager) | Device permission is temporary through disconnect; re-enumeration requires renewed permission/connection handling. |
| [Android USB host guide](https://developer.android.com/develop/connectivity/usb/host) | Android owns discovery, permission, connection, interface and endpoint operations. |
| [Android execution restrictions](https://developer.android.com/about/versions/10/behavior-changes-10) | Sideloading does not remove app execution restrictions or turn writable downloaded files into a normal desktop install prefix. |
| [Termux RUN_COMMAND contract](https://github.com/termux/termux-app/wiki/RUN_COMMAND-Intent) | Use supported permission/opt-in, executable/argv/cwd and callback semantics. Internal success is `Activity.RESULT_OK (-1)`; shell exit status is separate. |
| [PRoot-Distro](https://github.com/termux/proot-distro) | A userland compatibility route shares the Android kernel and does not confer root/kernel/USB/VM capabilities. |
| [Termux:X11](https://github.com/termux/termux-x11) | GUI integration requires a real installed display/runtime path, input/lifecycle and application workflow tests. |
| [libusb Android guidance](https://github.com/libusb/libusb/blob/master/android/README) | Native USB work needs actual granted device access; `libusb_wrap_sys_device` can use an Android-opened descriptor in an appropriate integration. Cross-process FD transfer must be real. |
| [termux-usb script](https://github.com/termux/termux-api-package/blob/master/scripts/termux-usb.in) | An installed provider route has its own permission/descriptor mechanics; a filesystem path or integer in another app does not grant access. |

## Verification provenance

This planning change performed source/history/call-site/CI review and document consistency checks. A detached PR21 native Kindle-client test passed, and isolated host shell probes reproduced two capability-classification defects. It did not perform a fresh integrated Android build or any physical phone/peripheral acceptance. See [VALIDATION.md](VALIDATION.md) for the tests that implementation must produce.

External references establish platform/protocol requirements. Readiness conclusions are inferences from those requirements combined with the audited repository source and existing CI. They are not vendor certification or a claim of device-tested compatibility.
