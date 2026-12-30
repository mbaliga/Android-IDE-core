# Execution Fabric

Fonebrew owns execution orchestration, not files and not test truth.

## Ownership

- **Files**: for the phone-only workflow, projects are Git working trees in this app's private storage reached through the small `ProjectWorkspace` port (see STATE §14). A Fylz-backed adapter for the same port is backlog; Fylz still owns user-file browsing and storage providers.
- **Fonebrew** owns runtime selection and execution orchestration. `RuntimeBroker` routes capability requests to truthful runtime profiles and then existing `ExecutionProvider` implementations do the actual work.
- **Assay** owns test/proof semantics. Fonebrew may execute an Assay-requested workload, but only Assay may decide that the resulting artifacts constitute proof/evidence.

## Runtime families

The broker can model Android native, local Linux userspace, JVM, headless browser/Selenium, Windows compatibility, isolated VM, SSH/user-owned remote and ephemeral CI.

A runtime is selectable only when its profile is `READY`. Planned providers remain `NEEDS_SETUP`; the broker fails closed rather than pretending they work.

## Current reality

Ready today: Android-native orchestration substrate, SSH execution when a trusted host is configured, and CI dispatch when a Git/CI host is configured.

Concrete local runtimes (Wave 2, **implemented_unverified** — nothing here has run on a phone):

- **This phone** (`LocalProcessExecutionProvider`): the system shell (`/system/bin/sh`) in a project directory, output drained while it runs into a bounded spool, argv-safe, cancel confirmed by an observed exit, an honest `TARGET_STATE_UNKNOWN` for a run that was in flight when the app died.
- **Termux** (`TermuxExecutionProvider` over `TermuxJobRunner`): a supervised background job whose state lives in files inside Termux (`out`, `err`, `pid`, `exit`), so output is live, cancel is confirmed, and a relaunched app reattaches to the true state through the run journal. The project is mirrored into a per-run scratch directory (`WorkspaceMirror`: bounded, checksummed, conflict-aware write-back, lease-aware cleanup, executable bits kept both ways). What a run installs for the project (`node_modules`, `.venv`, `venv`) is moved into the project's own place in Termux when the command ends and into the next run's copy before it starts; `node_modules` is dropped when the lock file it came from has changed. A run that lacked a program is reported as that (`MissingTool`), with the line to paste, and not as failed tests. Capabilities come from independent probes (`TermuxProbe`), not from `command -v`.
- Every start — Run panel, agent `run_command`, Loop `run_command` — goes through `GuardedLauncher`, which evaluates authority at dispatch under the caller's own principal (user / agent / loop), records the receipt itself, and accepts no grant id from callers.

Still not implemented: Windows compatibility pack and isolated VM/AVF provider.

## Next provider work

1. Linux capsule provider: arm64 shell + Git + JDK + Gradle + Python/Node + Chromium/WebDriver, with signed/pinned runtime assets and bounded storage.
2. Browser session provider: headless Chromium, WebDriver/Selenium, screenshots/traces/artifact export.
3. Windows compatibility pack: separately installable/licensed Wine + translation runtime.
4. Isolated-VM provider: probe Android virtualization support and expose only when actually permitted.
5. Runtime capability probing: SSH/CI hosts gain JVM/browser/etc. capabilities only after an explicit probe proves them.

## Security invariants

- no downloaded binary is executed merely because it exists;
- capabilities are explicit and authority-gated;
- secrets remain opaque handles;
- remote/cloud location and data boundary stay visible;
- a clean process exit is not equivalent to verified test evidence;
- runtime/provider receipts remain append-only and attributable.

## Workspace handoff (backlog)

The Fylz `OPEN_WORKSPACE` handoff, the SAF-tree mirror and the workspace coordinator from the first port were removed in favour of the project mirror above; they return only with the Fylz adapter (task I01, backlog).

## Isolation and compatibility status

- Termux Linux is the first concrete on-device execution provider.
- Selenium/browser capture and the Wine/translation probe from the first port are **not** carried over (backlog: the old Windows probe printed availability before a successful run, and the browser harness depended on the removed bridge). The capability probe still reports browser/webdriver/selenium honestly.
- AVF support is detected through the Android virtualization-framework system feature, but Fonebrew does not advertise `VM_ISOLATION` until a permitted VM provider actually exists.
