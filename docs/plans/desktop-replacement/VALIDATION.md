# Acceptance matrix and validation protocol

Status at plan creation: **no M1–M4 acceptance row has been executed by this planning change**. Source/CI observations in [BRANCH_AUDIT.md](BRANCH_AUDIT.md) are baseline evidence only.

## Evidence levels and status

| Evidence level | What it proves | What it does not prove |
|---|---|---|
| Source inspected | A model, algorithm, adapter or caller exists at a named commit. | Successful compilation, a usable UI, or a device result. |
| Host/JVM tests | Named tests ran on the recorded host/runtime and passed. | Android permissions, native ABI, background lifetime or USB behavior. |
| Android emulator | Named UI/IPC/platform cases passed on the recorded image. | Physical ARM64 toolchains, OEM behavior, cable/power characteristics or peripheral recovery. |
| Physical phone | The named workflow ran on an actual phone with recorded app/provider/tool versions. | Another OEM/model, an untested peripheral or an unrelated application. |
| Physical peripheral | The named phone/cable/device/protocol workflow and observed result passed. | Every device in a family or all versions of its firmware. |
| Assay assessed | Assay examined the linked evidence using a named verification method. | Infallibility or permission to omit the evidence itself. |

Use task statuses `planned`, `in_progress`, `implemented_unverified`, `passed`, `failed`, `blocked` or `not_supported`. A blocked hardware step must state what equipment/access is missing and the next exact procedure. “Skipped,” an interface-only test, a mock peripheral, a process exit code, and a transport ACK cannot be promoted to a physical-device pass.

`R04` may publish an assessed partial report while some rows fail or remain pending. Its prerequisites are completed assessment records, not a requirement to conceal the report until all milestones pass. A milestone label itself becomes `passed` only when every mandatory row in its declared scope passes. Scope revisions require an explicit recorded decision; do not silently drop hard rows.

## Reference configuration

`F00` must create a versioned configuration manifest before device testing. Record phone model class, Android/API/build, CPU ABI, app flavor/version/commit, provider package/version/signing identity class, Fylz/Assay contract versions, toolchain locks, peripheral model/firmware/bootloader, USB transport/cable/hub and power arrangement, and selected external-display mode. Store sensitive identifiers and secrets privately; public reports use stable pseudonymous device IDs.

The baseline target is a supported ARM64 Android phone with USB host capability. Validate the user's actual phone before making OEM-specific claims. Full and play have distinct capability envelopes; a full-flavor capability must not appear available in play merely because the class compiles. Preserve minSdk 31, compile/target SDK 36 and current ABI/alignment constraints unless an independently justified project change updates them.

Reference hardware scope:

- One Flipper Zero, with the exact supported official firmware/SDK/API and recovery package pinned.
- One named revision of the Flipper Wi-Fi Developer Board, treated as a separate ESP device.
- One supported SWD/debug-probe route with pinned debugger/server/tool versions.
- One already supported AVR/STK500v1 reference board, one ESP reference and one UF2 reference. The Wi-Fi Developer Board may serve as the ESP reference when its exact transport and operation coverage satisfy both rows.
- The phone plus one supported keyboard/mouse/external-display arrangement for the mandatory workstation surface. Additional OEM display modes and Kindle models are separate certifications.

`H14` BLE and `S07` Windows/AVF are optional extensions. Preserve existing Kindle/Workdeck code and protocol behavior (`I10`, `S10`); unavailable optional Kindle hardware remains a separate pending model certification, not an excuse to regress existing code and not a blocker for a passed phone/display workflow.

## M1 — Desktop independence

Cloud compute is allowed only when selected for that run. No row may rely on an owned desktop, laptop, always-on home server or Pi. A supported official mobile-app handoff is acceptable for a declared helper operation only if it actually completes that operation; it must be recorded as a handoff and cannot prove missing Fonebrew hardware implementation.

| Row | Required demonstration | Tasks | Failure/recovery case |
|---|---|---|---|
| M1.1 Fresh setup | Install/connect supported providers, Fylz and Fonebrew from the phone; grant only scoped permissions; reopen a project. | `F07`, `I01`, `L01–L03` | Missing provider, incompatible contract, revoked grant, reinstall. |
| M1.2 Source and review | Clone/open, edit, stage, commit, fetch, resolve a divergent conflict and push. Include the pinned submodule case needed by Fonebrew. | `I02–I04` | Changed SSH key, rejected push, conflict abort, external edit and process death. |
| M1.3 Run/build visibility | Run the selected source in the selected workspace; correlate a cloud run to the exact requested revision; inspect logs and reconnect. | `I05–I06`, `L04–L05` | Concurrent/stale runs, network loss, timeout and unknown termination. |
| M1.4 Normal Flipper development | Edit a benign reference app, commit, explicitly build with pinned uFBT in disposable CI, retrieve via Fylz, verify, install, launch and inspect on Flipper. | `I07–I08`, `H03–H06`, `I11` | Broken source, stale SDK, corrupt artifact, unplug and retry without duplicate deployment. |
| M1.5 Fonebrew self-maintenance | Trigger full/play compile/test gates, build the declared APK, retrieve and upgrade with stable signing; produce a matching watch pair when WatchBrew is included. | `I09` | Wrong certificate, wrong flavor, failed build, rejected install, interrupted download. |
| M1.6 Normal firmware update | Stage the correct update package, update, reconnect and confirm expected installed firmware/state. | `H07` | Missing/insufficient SD, wrong package, transfer interruption, reboot timeout. |
| M1.7 Supported recovery | Recover from the supported failed/unbootable state through DFU and verify the expected device after reconnect. No final step says “use qFlipper on a computer.” | `H08–H10` | Controlled interruption, permission refresh, wrong-device rejection, unknown write state. |

`I11` closes M1.4's normal-operation slice. **M1 closes only at `I12` when M1.1–M1.7 pass.** Unsupported radio/FUS/option-byte failure classes must be explicitly outside the tested recovery scope; do not claim recovery from arbitrary hardware damage or every possible corruption state.

## M2 — Local execution parity

All build/run/test computation in this matrix must execute on the phone. Provisioning may download pinned components initially. The acceptance rerun disables network after all declared inputs, dependencies, SDKs and source submodules are cached. Test that it did not call a remote runner; a UI label is insufficient. Git push and remote collaboration are naturally network operations and are not part of the offline computation assertion.

| Row | Required local reference workflow | Tasks | Evidence |
|---|---|---|---|
| M2.1 Runtime correctness | Launch intended argv/cwd/environment, stream bounded output, supervise a long process, cancel or accurately report loss of control, reconnect and recover work. | `L01–L06` | Actual provider/ABI/tool versions; output before exit; process-group observations; lease lifecycle. |
| M2.2 Python | Provision a locked environment, run unit tests and a small local service/data task, install at least one required native dependency for the selected scientific workflow. | `L07` | Test report, service request/output, deterministic output hashes and offline rerun. |
| M2.3 JS/TS/web | Install locked dependencies, type-check/test/build a TypeScript web app, run its local server, view it on the phone. | `L08` | Type/test/build artifacts, localhost response and on-device UI result. |
| M2.4 C/C++ and Rust | Compile/link/run/test small projects, including a dependency with a native build step. | `L09` | Real compiler/linker/loader execution, tests and target/host architecture distinctions. |
| M2.5 Android and Fonebrew | First build/test/sign/install a small Android reference; then build/test/install the declared full Fonebrew flavor, including required native components and stable upgrade signing. | `L10` | Toolchain manifest, actual resource/DEX/native/package stages, installed APK/certificate and retained data. Reference-only success is partial. |
| M2.6 Flipper application | Use pinned local uFBT/SDK/toolchain to build `.fap`, then install and launch it on the reference Flipper. | `L11`, `H06` | Source/API/toolchain identities, artifact hash and device observation. |
| M2.7 Flipper full firmware | Locally build pinned firmware/update artifacts with fbt, then apply the supported update and verify. | `L12`, `H07` | All required host tools actually execute; build manifest, artifact hashes and installed-state evidence. |
| M2.8 Language/debug tools | Complete an editor language-server interaction and a software debugger breakpoint/step/inspect flow in a named reference project. | `L14` | Real sessions, source correspondence, error recovery and UI result. |
| M2.9 Browser execution | Start the selected local browser/driver, load the local reference app, assert a visible behavior and capture bounded diagnostic artifacts. | `L15` | Actual browser/driver compatibility, DOM/assertion/screenshot handles and failure cleanup. |
| M2.10 Mobile endurance | Repeat selected build/runtime workflows during background/resume and controlled resource pressure; preserve accurate status and user control. | `L16` | Wall time, peak memory/storage, thermal observations, service lifecycle and no silent remote fallback. |

Record performance rather than invent a desktop-equivalence threshold. `F00/L16` should set concrete project-specific budgets after measuring the reference phone. No foreground ANR, unbounded log buffering, silent data loss, or false completion is acceptable. A provider that cannot safely cancel a job must say so; cancellation capability cannot be advertised until the required supervised route proves it.

`L17` closes only when all mandatory rows pass. A supported local Android/Flipper host toolchain port may be substantial work. A Linux ARM64 archive, successful `--version`, PRoot launch or cached cloud artifact is not a substitute.

## M3 — Hardware parity

| Row | Required physical workflow | Tasks | Essential failure case |
|---|---|---|---|
| M3.1 USB session and console | Grant/claim, use a lossless bounded serial console, close, detach/reconnect and regain permission for the selected device. | `H01–H03` | Split/coalesced packets, partial/zero writes, denied permission, failed interface claim and detach. |
| M3.2 RPC and storage | Negotiate a pinned Flipper protocol, frame bounded messages, correlate replies/status/continuations, and perform a Fylz-owned device-storage operation. | `H04–H05` | Malformed/truncated/oversized frames, unexpected IDs, concurrent access and file conflict. |
| M3.3 Application lifecycle | Validate target/API compatibility, install `.fap`, launch and inspect expected behavior. | `H06` | Wrong SDK, bad package, interrupted transfer and launch failure. |
| M3.4 Firmware update | Use the normal supported update package; verify post-boot identity and firmware. | `H07` | Missing stage/SD, bad package, interrupted transfer, reconnect timeout. |
| M3.5 DFU recovery | Validate DfuSe, operate allowed alternate settings/regions, erase/write/status/readback as supported, leave DFU and verify booted result. | `H08–H10` | Wrong target/region, CRC/size errors, stalls, bad status, transfer loss and uncertain write. |
| M3.6 Wi-Fi accessory | Identify, program, verify and recover the named Developer Board revision. | `H11` | Failed sync, wrong image, serial-driver mismatch and accessory reconnect. |
| M3.7 Real debugging | Attach the selected probe/server to matching symbols/firmware; set breakpoint, step, inspect a known variable and detach. | `H12` | Symbol mismatch, probe loss and target reconnect. Serial logs do not count. |
| M3.8 Broader board references | Complete the named AVR/STK500, ESP and UF2 routes through the common operation model and Fylz ownership where storage applies. | `H13` | Wrong board, transport mismatch, readback failure and interrupted operation. |

Flipper USB VID/PID alone is not sufficient identity, particularly in generic STM32 DFU mode. Persist the expected device/transition, show ambiguity and require selection/reconfirmation when it cannot be resolved. An old USB permission does not survive disconnect by assumption. Recovery must not depend on the normal firmware/RPC endpoint staying healthy.

### Repeated-cycle and destructive-test procedure

Before flash testing, use a reference unit with known firmware/recovery artifacts and an agreed device session. Establish parser and protocol replay tests first. Record the expected recovery path and immutable artifacts before the first erase. Never automatically replay an uncertain destructive request after process death.

For `H10`, record **20 clean reference recovery cycles** plus the controlled interruption/reconnect cases in the repository's device gate. Each cycle must include mode/identity detection, renewed permission where required, programming result, supported verification, reboot and functional/version observation. Stop and investigate unexpected behavior; repeated attempts are not a way to hide failures. Fault injection happens only at explicitly planned stages on the reference hardware.

Readback/hash verification is required when supported and must state its scope. Where a protected/unsupported region cannot be read, report the limited method and require an appropriate independent post-boot check. An ACK or successful USB transfer is never labeled full flash verification. Radio stack/FUS/option-byte sequences need their own supported-state matrix; do not improvise them as a generic “repair everything” button.

`H15` requires M3.1–M3.8. BLE/mobile companion interoperability remains a separately labeled optional route and cannot stand in for the missing USB/DFU/debug rows.

## M4 — Desktop software and workflow catalogue

The initial catalogue below defines required workflows and concrete fixture shapes. `S01` selects and pins the actual provider/application versions and fixtures. Alternatives must satisfy the same outcome; replacing a rich workflow with a trivial launch requires a scope decision, not a silent pass.

| Row | Required outcome | Location classification | Tasks |
|---|---|---|---|
| M4.1 Developer workspace | Open/search/edit multiple project documents, resolve Git conflicts, run tests and use language/debug tooling through a coherent UI. | Phone UI; local or explicitly selected build route; software-debug reference local. | `I02–I05`, `L14`, `S02–S03` |
| M4.2 Web/data/API | Develop the reference local web app/API, issue requests, inspect structured data/SQLite results and export results through Fylz. | Local. | `S04`, `L07–L08` |
| M4.3 Document/media/science | Convert a controlled Markdown report to a shareable rendered document; transform a reference image/media input using a supported tool; run a small numerical analysis and produce a checked table/plot. | Local for the selected reference tools. | `S08`, `L07`, `L09` |
| M4.4 Linux GUI | Use one selected Linux GUI application to open a real document/project, edit, save/export and reopen it. A candidate is an installed Linux office/editor application chosen after the packaging/runtime spike; application availability is not assumed. | Local phone runtime and supported GUI surface. | `S05`, `L13` |
| M4.5 Remote application session | Start an explicitly chosen disposable remote software session, hand off only approved workspace data, obtain/save output through Fylz, revoke/tear down and reconnect or recover accurately. | Remote, always visible. No owned remote machine required. | `S06` |
| M4.6 Workstation input/display | Complete edit, terminal, conflict and device flows on the phone and selected external display using touch, keyboard/mouse and accessible alternatives. Preserve state on attach/detach. | Authority/execution remains on phone; displays are clients. | `S02–S03`, `S10` |
| M4.7 Automation | Run the same verified build → retrieve → validate → deploy → inspect primitives from a typed Loop/agent recipe, with visible approvals/progress/cancellation and no duplicate effects. | Per-step location visible. | `S09` |

A terminal screenshot, application icon, Wine probe, desktop wallpaper or successful process launch does not complete a desktop workflow. Universal Windows/macOS apps, proprietary kernel drivers, arbitrary x86 software and AVF VM execution remain outside M4 unless separately implemented and certified. The native iOS/Ubuntu Touch Fonebrew port branches are not evidence for these Android rows.

## Automated gates and execution commands

Read the reconciled repository instructions and workflow files before running commands. Current baseline tools are JDK 17, Android SDK 36, NDK `28.2.13676358` and CMake `3.31.6`. Restore reviewed submodule URLs/pins in `F01` before recursive checkout. Do not work around broken URLs by enabling arbitrary `file` transport.

From the repository root, the current canonical JVM/license gate is:

```sh
./gradlew --no-daemon \
  :core-engine:testFullDebugUnitTest \
  :core-engine:testPlayDebugUnitTest \
  :core-engine:checkLicense \
  :watch-bridge:test \
  :watchbrew:testFullDebugUnitTest \
  :watchbrew:testPlayDebugUnitTest
```

The isolated host lane uses its own build. Run from `desktop/`:

```sh
env -u ANDROID_HOME -u ANDROID_SDK_ROOT -u ANDROID_NDK_ROOT -u ANDROID_NDK_HOME \
  ./gradlew --no-daemon :core-host:test
```

After porting PR21, run `make -C kindle-client test` from the root and compile both affected Android flavors. Preserve the development emulator-smoke and desktop Linux workflows. For production-native changes, assemble the affected APK/native targets on a runner with adequate resources; a per-push JVM workflow with native assembly disabled cannot prove native packaging. Validate phone/watch signatures and IDs when producing a pair.

Focused automated suites must cover substantive failure modes: framing/bounds, streamed-byte quotas, path containment, lifecycle races, authority revocation, CI correlation, request/source identity, migrations, IPC contract versions and actual UI-to-provider wiring. Use independent Git oracles and upstream protocol fixtures where appropriate. Avoid implementation-mirroring assertions such as “the class exists.” Do not suppress real failures with retries, `continue-on-error`, skipped tests or empty fixture substitutes.

## Evidence record and recovery matrix

Each accepted row links a machine-readable record with:

- Requirement/task IDs, source commit, build ID/hash, test command/procedure and timestamps.
- Phone/provider/toolchain/device configuration and actual execution location.
- Approved request, canonical workload/source/workspace identity, environment/secret references with values redacted.
- Actual exit/termination/status, logs and artifact handles/digests; expected versus observed result.
- Verification method and limits, independent Assay result where implemented, tester and follow-up issue for failures.
- Recovery procedure and the result of the required fault case.

Mandatory cross-cutting fault matrix: missing/revoked URI or USB grant; incompatible/missing companion; wrong signature; spoofed/duplicate/late callback; moving source branch or stale CI run; provider/app process death; output larger than pipe/memory limits; full storage; concurrent workspace edits; USB detach/mode change; wrong device/image; cancellation after possible side effects; and offline operation after provisioning.

Evidence files are Fylz-owned; Fonebrew holds operation/receipt references and Assay assesses evidence. No secrets, access tokens, private keys, personal serial numbers or private business notes belong in the public repository report.
