# Fonebrew — Execution Brief (supersedes CODEX_BRIEF.md where they differ)

Repository: `mbaliga/Android-IDE-core`. Plan of record: `docs/plans/desktop-replacement/` on branch `codex/desktop-replacement-plan` (README, BRANCH_AUDIT, TASKS.md, tasks.json, VALIDATION, PROGRESS, SOURCES). Task IDs below (F01, I02, H04 …) refer to that plan. Commit this file next to it as `EXECUTION_BRIEF.md`.

## 1. What we are building toward

Fonebrew should replace a desktop for most of its owner's daily work. Concretely, on one Android phone with no other owned computer involved, a user can:

1. Clone a repository, browse and edit it, commit, pull, resolve a conflict and push.
2. Use a correct interactive terminal (local shell, Termux, SSH).
3. Run and test a Python, Node/TypeScript or C/Rust project in the project's own directory, watch live output, cancel it, and come back to it after leaving the app.
4. Have the agent do 1–3 through the same guarded paths a human uses.
5. Trigger a cloud build for work the phone cannot do, get back the artifact for exactly the requested commit, and install it — including Fonebrew's own APK.
6. Build a Flipper Zero app, install it over USB, launch it and read its output.
7. Do all of this with a hardware keyboard, mouse and external display as comfortably as with touch.

That list is the target. The plan's four-milestone, 67-package programme is a superset; this brief selects the part that reaches the target and orders it so each wave leaves the app more usable than the last.

## 2. Read first

1. Root `CLAUDE.md`, `CONTRIBUTING.md`, `docs/STATE.md`, `HANDOFF_STATE.md`.
2. Plan `README.md` (architecture decisions) and `BRANCH_AUDIT.md` in full. The audit's defect tables are accurate and specific; treat every row as a requirement for the task that touches that code.
3. `TASKS.md` entries for the wave you are working on.
4. `PROGRESS.md`, to see where the previous session stopped.

## 3. Where this brief overrides the plan

The audit and the per-task defect lists stand. These points change scope and order.

**A. Fylz is not on the critical path.** The plan makes the unfinished Fylz operation service (I01, a second repository) a prerequisite for editing, Git, running and artifacts. Instead: define one small `ProjectWorkspace` port in Fonebrew (open/read/write/list/stat/rename/delete inside a project root, plus revision check on save) and implement it now over an app-private POSIX directory. Git working trees belong on a real filesystem anyway — the Storage Access Framework has no symlinks or file modes and is too slow for a worktree. Import and export to shared storage use the system file picker. A Fylz-backed adapter for the same port is backlog. This is a project workspace, not a file manager: do not expose development's general `FileOperations`/Trash UI, and do not request all-files access.

**B. Merge development, don't re-audit it.** `claude/fonebrew-development-clzu43` is 11 commits behind main with passing CI. Do F02 as an ordinary merge with the 12 conflicts resolved by the audit's preservation rules. Skip the per-commit imported/superseded/excluded ledger; record the conflict resolutions only.

**C. Git and editor come before execution-fabric.** I02, I04, I03 and S03 need only F02 once (A) removes the Fylz dependency. Do them before the F03 port so the app becomes a usable editor/Git client early.

**D. Port execution-fabric by value.** From PR #21, port the runtime pieces (Termux bridge, result service/store, runtime registry/broker, workspace mirror, coordinator) properly, with every defect in the audit fixed. Port Kindle/Workdeck only as far as compiling cleanly under `dev.fonebrew` in both flavors; no new work on them (I10 is backlog).

**E. The agent is first-class, not last.** As soon as a primitive works for a human (edit, Git, run, deploy), expose it as an agent/Loop tool through the same authority gate and receipt path (F05). Do not leave this to S09.

**F. Keep the laptop route.** SSH hosts and a self-hosted runner are a supported optional provider. "No owned desktop" is an acceptance condition for the target list, not a reason to remove or neglect SSH execution. Remote execution stays an explicit, visible, per-run choice and never a silent fallback.

**G. Flipper recovery is separate from the target.** The Flipper app loop (target item 6) and normal firmware update (H07) are in scope. DFU/DfuSe recovery (H08–H10, including the 20 destructive cycles) is backlog and does not gate anything here. Until it exists, the UI says recovery needs the official tools.

**H. Evidence is lightweight.** Keep the plan's honesty rules: nothing is called working because a stub, enum, probe or test-only path exists, and no physical result is claimed without a physical run. Drop the machinery: no Assay import/export (R02), no acceptance report (R04), no toolchain-lock schema ceremony beyond what a recipe needs to run. Use the statuses `implemented_unverified`, `owner_verified`, `blocked` in PROGRESS.md.

**I. Backlog — do not start unless asked:** I01, I10 (beyond compile), I12, H05's Fylz gateway, H08–H15, L10–L13, L15–L17, S04–S08, S11, R02–R04, all Assay work, PR #27 OS ports, Hyle-toggle branch, store-listing and doc-scrub branches.

## 4. Ground rules

- Work on `desktop-replacement/integration`, created from `codex/desktop-replacement-plan` after fetching and noting any movement of `main` or the two donor heads (that is all of F00). Rebase onto current `main` first if it has moved. One topic branch and one PR per wave (or per task in the parallel lane) into the integration branch. Never push to `main`, never rewrite a donor branch.
- Small commits. Keep desktop-lane and root-source changes in separate commits (the `check_root_unchanged` gate is real; do not disable it).
- Namespace is `dev.fonebrew`. No `dev.aarso` source tree may reappear; keep legacy identifiers only where a data or wire migration needs them, with a comment saying so.
- Room migrations are additive and tested. No destructive fallback.
- Preserve: main's native PTY, live Loop run/step progress, current JNI/library names, shared Hyle/Shared-Libraries boundaries and pins, the clean-room Git engine (no JGit), minSdk 31 / target 36 / 16 KB alignment, full-vs-play capability differences.
- Termux: internal `err == Activity.RESULT_OK (-1)` means the plugin succeeded and is separate from the process exit code. Do not "fix" it.
- Every task ends with a real user entry point wired, tests that would fail if the behaviour broke (not "class exists" tests), and the gates in section 7 green. Do not disable, skip or retry a failing real test.
- You have no phone, Flipper or Termux install. Build to `implemented_unverified`, cover what you can with JVM, fake-transport and emulator tests, and write the owner check for the wave (section 6). Then move on; do not wait.
- Do not stop to ask "should I continue?" between tasks. Stop only when: a wave's PR is open with green CI; a change would need a destructive migration, a new linked dependency outside `config/allowed-licenses.json`, or a change in another repository; or the same gate has failed three times for a reason you cannot explain. In those cases write what you found and the options in PROGRESS.md.
- If something in this brief conflicts with what the code actually does, trust the code, say so in PROGRESS.md, and choose the option that best serves section 1.

## 5. Waves

**Wave 0 — a buildable base.** F00 (as above), F01, F02 per (B), then the CI part of R01: both flavors compile, the JVM/license gate and isolated host lane pass, a debug APK assembles.
Done when: CI is green on the integration branch and `ThemePackTest` runs against real themes.

**Wave 1 — editor and Git on the phone.** `ProjectWorkspace` port and private adapter per (A) (this replaces F04 for now). I04: the development editor engine behind the existing CodeLens editing surface, one buffer/review/save path for human edits and agent hunks, external-change detection, crash journal. I02: project session UI for clone, status, stage, commit, branch, fetch, push; persisted HTTPS credentials and SSH keys/host trust; recursive pinned submodules (this repo needs them). I03: pull that diverges opens a conflict session with ours/theirs/base, continue/abort, survives process death. S03: terminal renderer and input on the new glyph/width cells, key/paste/mouse encoders. Agent tools for read/edit/Git through the same paths.
Done when: an instrumentation or emulator test clones a fixture remote, edits, commits, pushes, pulls a divergent change, resolves it and pushes again; git CLI oracle tests agree with the result.

**Wave 2 — run things.** F03 per (D). F05: one guarded launch path for Develop Run, terminal tool commands, agent tools and Loops; authority re-checked at dispatch; the direct Termux-in-HOME call in `TerminalFacet` removed. F06 for the new persisted state. L04, L05: Android launch adapter (`/system/bin/sh`, not `/bin/sh`), drain-while-running, bounded spooled output, honest cancel/unknown states, reconnect returns current state. L01, L02: independent capability probes, argv-safe Termux invocation, collision-proof callback correlation. L03: mirror the private workspace into Termux scratch per run, with lease-aware cleanup and conflict-aware write-back. I05: Run UI — pick provider, runs in the project directory, live output, cancel, reattach. Then L07–L09 as saved recipes with small fixture projects (Python with venv and one native wheel; TypeScript build/test/serve with in-app preview; C and Rust build/test/run).
Done when: every compile error from run 36165842318 is gone in both flavors; property tests cover quoting with spaces, newlines, `$` and metacharacters; a test producing more output than a pipe holds does not deadlock; kill-and-relaunch shows the true state of a running job.

**Wave 3 — cloud builds and self-maintenance.** I06: nonce-correlated dispatch, no `firstOrNull`, no fallback to latest run, checkout SHA pinned in the workflow, unresolved correlation blocks install. I08: typed artifacts (.apk, .fap, update package, symbols, logs) with manifest and SHA-256 checks, stored in app storage with export via the system picker. I09: trigger this repo's build from the phone, stable signing identity, verify certificate before install, upgrade in place. Keep SSH/self-hosted runner as a selectable provider per (F).
Done when: fixtures for simultaneous dispatch, stale success, moving branch and delayed visibility all resolve to the right run or to "unknown".

**Wave 4 — Flipper loop.** H01: lossless CDC transport (buffer excess bytes, bounded zero-progress writes, checked claims, permission re-requested after every re-enumeration). H03: Flipper identification that does not trust VID/PID alone. H02: serial console on the existing terminal surface, one device lease. H04: pinned protobuf RPC with framing, command IDs, `has_next`, status. Storage RPC inside Fonebrew for staging (the Fylz-facing half of H05 is backlog). I07: `flipper-build.yml` with pinned uFBT building a reference `.fap`, plus manifest. H06: compatibility check, stage, verify, launch, stop, read errors. H07: normal update package flow with post-reboot verification. One Loop recipe: build → fetch → validate → deploy → launch (the useful core of S09).
Done when: golden-vector and fake-transport tests cover fragmented varints, coalesced frames, bad lengths, out-of-order IDs and dropped replies; the CI lane produces a `.fap` with a matching manifest.

**Wave 5 — workstation surface.** S02: real panes (editor, terminal, diagnostics), resizable, persisted, with keyboard and pointer focus routing; one layout model (fold in the useful part of PR #22, do not keep two). S10 for phone plus external display only: keyboard-only operation, context menus, TalkBack labels, state preserved on display attach/detach. L14: LSP sessions for TypeScript and Python through the Wave 2 provider — diagnostics, completion, restart; debugger is backlog. A plain capability screen showing what works, where it runs and what is unverified (the useful core of S01/R03); update `docs/STATE.md` to match.

## 6. Owner checks

At the end of each wave, add to PROGRESS.md a numbered on-phone checklist of at most ten steps that a person can run in fifteen minutes on the debug APK, each with the expected visible result. Mark the wave `implemented_unverified` until the owner reports back. Wave 4's list needs a Flipper Zero and cable; list firmware version requirements at the top.

## 7. Gates

From the repo root:

```sh
./gradlew --no-daemon :core-engine:testFullDebugUnitTest :core-engine:testPlayDebugUnitTest \
  :core-engine:checkLicense :watch-bridge:test \
  :watchbrew:testFullDebugUnitTest :watchbrew:testPlayDebugUnitTest
```

From `desktop/`:

```sh
env -u ANDROID_HOME -u ANDROID_SDK_ROOT -u ANDROID_NDK_ROOT -u ANDROID_NDK_HOME \
  ./gradlew --no-daemon :core-host:test
```

After Wave 2 also `make -C kindle-client test`, and assemble both flavors. Toolchain: JDK 17, SDK 36, NDK 28.2.13676358, CMake 3.31.6. Fix submodule URLs (F01) rather than enabling `file` transport.

## 8. Two lanes

**Main lane (Claude Code, Sonnet):** Waves 0, 1, 2 and 5 in order. These are merges, conflict resolution and UI wiring across shared files, and must be done by one agent at a time.

**Parallel lane (Codex):** starts only after Wave 0 is merged into the integration branch, and touches only `data/device/`, `domain/device/`, `domain/builds/`, `domain/execution/CiActionsExecutionProvider.kt`, `data/BuildsRepo.kt`, `.github/workflows/` and `fixtures/`. Order: H01 → H03 → H04 → I06 → I07 → I08. One PR per task. H02, H06, H07, I09 and the Loop recipe are done by the main lane after Waves 1–2, because they depend on the terminal surface and the launch path.

If only one agent is used, run the waves in numeric order.

## 9. End of every session

Append a dated entry to PROGRESS.md: branch and head; tasks touched and their status; what a user can now do that they could not before; commands run and results; anything blocked and the exact next step; the next ready tasks. Keep `tasks.json` status in sync. Leave the branch compiling.

## 10. Kickoff lines

Main lane, first session:
> Read `docs/plans/desktop-replacement/EXECUTION_BRIEF.md` and the files it lists. Do Wave 0 and open its PR. If CI is green, continue into Wave 1.

Main lane, later sessions:
> Read `EXECUTION_BRIEF.md` and the last PROGRESS.md entry. Continue from the next ready task in the current wave.

Parallel lane:
> Read `EXECUTION_BRIEF.md` sections 3, 4, 7 and 8 and BRANCH_AUDIT.md. You are the parallel lane. Branch from `desktop-replacement/integration`, do the next unstarted task in the lane's order, and open one PR for it. Do not edit files outside the lane's paths.
