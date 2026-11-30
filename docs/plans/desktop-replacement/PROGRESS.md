# Implementation progress and continuation ledger

Snapshot: **28 November 2026**. Plan branch: `codex/desktop-replacement-plan`.

## Completed in this planning change

- Inventoried all 31 remote branch heads and PR associations, with full pins and reuse decisions.
- Reviewed the primary development/runtime donors, main integration defects and companion contracts.
- Inspected exact-head CI and real failing logs; separated source/host/emulator evidence from device claims.
- Defined the four milestone scopes, 67 work packages, dependencies, validation matrices and Codex handoff.
- Reviewed the task graph independently and corrected missing CLI/debug acceptance dependencies and partial-report semantics.

This is documentation-only work. It does not integrate the donor branches, fix their runtime code, rebuild the Android app or perform physical device acceptance.

## Milestone state

| Milestone | State | Closure |
|---|---|---|
| M1 Desktop independence | Planned; existing components partial | `I12` and all M1 matrix rows |
| M2 Local execution parity | Planned; provider/toolchain feasibility remains | `L17` and all M2 matrix rows |
| M3 Hardware parity | Planned; no Flipper-specific implementation identified | `H15` and all M3 matrix rows |
| M4 Desktop software/workflows | Planned; engines and probes are insufficient | `S11` and all M4 matrix rows |

## Next execution

Begin `F00`: refresh refs/CI, reconcile any movement since the snapshot and create or resume the implementation branch. Then `F01` restores main's checkout and isolated host fixture; `F02` consolidates development; `F03` ports and compiles execution-fabric. Follow the task DAG for later work rather than completing every printed milestone section sequentially.

Known baseline blockers: main's submodule URL failure; host `ThemePackTest` fixture failure; PR21 Android compile errors; unimplemented Fylz operation endpoint at its pinned contract head; unwired provider/coordinator/editor/Git/layout paths; unverified local host toolchains; missing Flipper device workflows. See the audit for exact sources and CI.

## Work-package ledger

All packages below are planned. `optional-extension` means outside the required milestone reference scope; priority alone does not make a task optional.

| Task | Milestone | Scope | State | Implementation/evidence |
|---|---|---|---|---|
| `F00` | Foundation | required-reference-scope | planned | — |
| `F01` | Foundation | required-reference-scope | planned | — |
| `F02` | Foundation | required-reference-scope | planned | — |
| `F03` | Foundation | required-reference-scope | planned | — |
| `F04` | Foundation | required-reference-scope | planned | — |
| `F05` | Foundation | required-reference-scope | planned | — |
| `F06` | Foundation | required-reference-scope | planned | — |
| `F07` | Foundation | required-reference-scope | planned | — |
| `I01` | M1 | required-reference-scope | planned | — |
| `I02` | M1 | required-reference-scope | planned | — |
| `I03` | M1 | required-reference-scope | planned | — |
| `I04` | M1 | required-reference-scope | planned | — |
| `I05` | M1 | required-reference-scope | planned | — |
| `I06` | M1 | required-reference-scope | planned | — |
| `I07` | M1 | required-reference-scope | planned | — |
| `I08` | M1 | required-reference-scope | planned | — |
| `I09` | M1 | required-reference-scope | planned | — |
| `I10` | M1 | required-reference-scope | planned | — |
| `I11` | M1 | required-reference-scope | planned | — |
| `I12` | M1 | required-reference-scope | planned | — |
| `L01` | M2 | required-reference-scope | planned | — |
| `L02` | M2 | required-reference-scope | planned | — |
| `L03` | M2 | required-reference-scope | planned | — |
| `L04` | M2 | required-reference-scope | planned | — |
| `L05` | M2 | required-reference-scope | planned | — |
| `L06` | M2 | required-reference-scope | planned | — |
| `L07` | M2 | required-reference-scope | planned | — |
| `L08` | M2 | required-reference-scope | planned | — |
| `L09` | M2 | required-reference-scope | planned | — |
| `L10` | M2 | required-reference-scope | planned | — |
| `L11` | M2 | required-reference-scope | planned | — |
| `L12` | M2 | required-reference-scope | planned | — |
| `L13` | M2 | required-reference-scope | planned | — |
| `L14` | M2 | required-reference-scope | planned | — |
| `L15` | M2 | required-reference-scope | planned | — |
| `L16` | M2 | required-reference-scope | planned | — |
| `L17` | M2 | required-reference-scope | planned | — |
| `H01` | M3 | required-reference-scope | planned | — |
| `H02` | M3 | required-reference-scope | planned | — |
| `H03` | M3 | required-reference-scope | planned | — |
| `H04` | M3 | required-reference-scope | planned | — |
| `H05` | M3 | required-reference-scope | planned | — |
| `H06` | M3 | required-reference-scope | planned | — |
| `H07` | M3 | required-reference-scope | planned | — |
| `H08` | M3 | required-reference-scope | planned | — |
| `H09` | M3 | required-reference-scope | planned | — |
| `H10` | M3 | required-reference-scope | planned | — |
| `H11` | M3 | required-reference-scope | planned | — |
| `H12` | M3 | required-reference-scope | planned | — |
| `H13` | M3 | required-reference-scope | planned | — |
| `H14` | M3 | optional-extension | planned | — |
| `H15` | M3 | required-reference-scope | planned | — |
| `S01` | M4 | required-reference-scope | planned | — |
| `S02` | M4 | required-reference-scope | planned | — |
| `S03` | M4 | required-reference-scope | planned | — |
| `S04` | M4 | required-reference-scope | planned | — |
| `S05` | M4 | required-reference-scope | planned | — |
| `S06` | M4 | required-reference-scope | planned | — |
| `S07` | M4 | optional-extension | planned | — |
| `S08` | M4 | required-reference-scope | planned | — |
| `S09` | M4 | required-reference-scope | planned | — |
| `S10` | M4 | required-reference-scope | planned | — |
| `S11` | M4 | required-reference-scope | planned | — |
| `R01` | Release | required-reference-scope | planned | — |
| `R02` | Release | required-reference-scope | planned | — |
| `R03` | Release | required-reference-scope | planned | — |
| `R04` | Release | required-reference-scope | planned | — |

## Update format

After each implementation session, append a dated entry containing:

1. Working branch and exact head; task IDs attempted and their final state.
2. Donor changes imported/superseded/excluded and conflict-resolution decisions.
3. Concrete production behavior implemented and actual callers wired.
4. Commands/checks run with results and exact CI/artifact/evidence references.
5. Regressions, unresolved failures, unavailable equipment and precise pending procedures.
6. Companion-repository versions/PRs needed and the next dependency-ready tasks.

Maintain a per-donor-commit ledger during `F02/F03`; do not replace the immutable branch snapshot. Record subsequent remote changes as a dated delta. Never mark a physical gate passed based on host tests or write an “all done” summary while mandatory rows remain pending.

`R04` records completed assessments even for partial milestones. It may publish a partial report without converting blocked tasks into passed tasks. Keep sensitive data out of public progress records and store evidence artifacts through the defined Fylz path.

---

## Session 2026-11-29 (main lane) — Wave 0

Brief: `EXECUTION_BRIEF.md` (supersedes `CODEX_BRIEF.md` where they differ). Status vocabulary from here: `implemented_unverified`, `owner_verified`, `blocked`.

**Branches.** `desktop-replacement/integration` created from `codex/desktop-replacement-plan` (`20fb47d`) plus the brief commit. Wave 0 topic branch `desktop-replacement/wave-0` → PR #28 into integration.

**F00 (baseline).** After `git fetch --prune`: `main` = `03eca8dc` (unchanged since the plan snapshot, so no rebase needed), development donor = `e1c6d1bc`, execution-fabric donor = `753bf5b0`; no movement. Baseline failures (from the audit's logs, then reproduced here): recursive checkout died on the `.git` submodule URLs; `ThemePackTest` could not find bundled themes from `desktop/core-host`.

**F01.**
- `.gitmodules`: Hyle and Shared-Libraries use their real GitHub URLs (taken from development); pins unchanged. Fresh recursive init succeeds locally.
- `ThemePackTest`: the bundled-themes lookup searches upward from the working directory (same approach as the loop-asset tests), so it reads the real `core-engine/src/main/assets/extensions/themes/*.theme.json` in both the Android unit-test lane and the isolated host lane. Assertions unchanged.
- Root and desktop-lane edits are in separate commits; `check_root_unchanged` passes (tree and history).

**F02 (development merge) — conflict resolutions only (per brief B; no per-commit ledger).** 95 commits merged ordinarily. The 12 conflicts:

| File(s) | Resolution |
|---|---|
| `NativePty.kt`, `PtyShellSession.kt` | Development's `NativePtyBackend`-based session (`PtyShellSession` is now a thin wrapper) with main's `libfonebrew_pty` / `fonebrew-pty` names. |
| `LlamaCppEngine.kt`, `SdImageEngine.kt` | Development's `CpuFeatureCheck` / `SdNativeLoader` guards loading `fonebrew_llama` / `fonebrew_sd`. Same rename in `EmbedNative`, `CpuFeatureCheck` docs, CMake (`llama_embed_jni` target), `core-engine`/`app` build comments, the emulator-smoke test and workflow (its "no `libaarso_*`" check would otherwise have passed vacuously), and docs. |
| `GraphRunner.kt`, `LoopRunDriver.kt`, `LoopRoom.kt` | Main's live `RunProgress` stream (RunStarted/NodeEntered/Gateway/Edge/Step*/RunFinished, StepDelta coalescing) plus development's tool nodes, `RunConfirmation` run-start gate, call-time host re-check and gateway-decision records (type renamed `GatewayRecord`; `RunView.GatewayDecision` stays the event-fold type). Tool steps also emit StepStarted/Completed/Failed so the live view shows them. `run(...)` takes both `onEvent` and `confirmation`. |
| `DevelopRoom.kt` | Development's version (facets split into `AgentFacet`, etc.); main only changed Hyle package names in this file. |
| `RegularShell.kt`, `RegularShellPresenter.kt`, `RegularShellPresenterTest.kt` | Development's search landing API, widget-highlight source and focus-aware `RegularSearchShortcut`; main's `BackAction` precedence (one `BackHandler` per action). Both test sets retained; main's `landingFor` enum API dropped as redundant with development's `landingFor*`. |
| `docs/STATE.md` | Development's text with `com.asystemofcells` coordinates. Full truth-up is Wave 5. |

Other semantic fixes: development-line files still importing `dev.aarso.hyle.*` / `dev.aarso.interactionmode` / `dev.aarso:interaction-mode` renamed to `com.asystemofcells.*`. No `dev.aarso` source tree reappears (remaining mentions are historical docs, the `prototypes/` snapshot that already existed on main, and comments about the retired coordinate).

**Commands and results (container, JDK 17, SDK 36, NDK 28.2.13676358, CMake 3.31.6).**
- Root gate: `:core-engine:testFullDebugUnitTest :core-engine:testPlayDebugUnitTest :core-engine:checkLicense :watch-bridge:test :watchbrew:testFullDebugUnitTest :watchbrew:testPlayDebugUnitTest` → BUILD SUCCESSFUL; 4462 tests per flavor, 11 skipped (pre-existing), 0 failures.
- Host lane (`desktop/`, Android env unset): `:core-host:test` → BUILD SUCCESSFUL; 3223 tests, 0 failures; `check_pins`, `reconcile_tests`, `check_root_unchanged tree|history` OK.
- `:app:assembleFullDebug :app:assemblePlayDebug` → BUILD SUCCESSFUL (native llama/sd/pty cross-compile included); both debug APKs produced.
- CI on PR #28 head `27feb88`: Desktop host core ✓, Desktop Linux spikes ✓; main CI and emulator-smoke see the status section below.

**What a user can do now that they could not before.** Nothing new on a phone yet: this wave makes the base build and tests green with the development engines (Git client, editor engine, terminal engine, layout models) merged but still unwired. Wave 1 wires them.

**Not done / not claimed.** No on-device run. `R01` is only partly addressed (both flavors compile, JVM/license and host lanes pass, debug APKs assemble); new integration/migration coverage lands with the waves that add code.

**Owner check — Wave 0** (debug APK `app-full-debug.apk` from CI/local build; mark `implemented_unverified` until reported):
1. Install the debug APK over USB/`adb install`; launch. Expect the normal Chat screen, no crash screen.
2. Send a message with the Echo engine. Expect a reply streamed in.
3. Open Develop → Terminal ("This phone"). Run `echo hi; tty`. Expect `hi` and a `/dev/pts/N` line (real pty).
4. Open Loops, run any saved Loop. Expect the live per-step view (active node highlight, step output streaming).
5. Switch to Regular mode: press Back from Settings → returns to Chat; open search from the Chats tab → overlay opens; Back closes it first.
6. With a hardware keyboard, Ctrl+K toggles search outside text fields and types normally inside them.
7. Home-screen widgets (if added) open the right destination.
8. Settings → About: version line reads `0.4.1`.

**Next ready tasks.** Wave 1: `ProjectWorkspace` port + private adapter, I04, I02, I03, S03, agent tools.

## Session 2026-11-30 (parallel lane) — I08

- Branch `desktop-replacement/i08-artifact-transfer`, implementation commit `67c91facc5fcd997928cee63c7e133a1eb431714`, [PR #35](https://github.com/mbaliga/Android-IDE-core/pull/35). I08 is `implemented_unverified`.
- BuildsRepo can retrieve a typed Actions artifact, revalidate the correlated run, verify its manifest and bytes, publish the complete files in private app storage, and hand off a selected file to the system document picker. Publisher authenticity remains unverified.
- Five focused JVM tests passed for publication, retry, size, hash and SDK mismatch, unsafe paths, redirects, expired artifacts and denied credentials. `git diff --check` and `check_root_unchanged.sh history|tree` passed. Section 7 hosted checks and a live Actions retrieval were started. No Android phone was available.
- The main lane must wire the picker and pass the I06 correlation record and selected recipe. HTTP tests use a loopback socket because MockWebServer would require a dependency change outside lane scope. The first Android gate rejected the JDK HTTP server module during test compilation. The socket fixture uses classes available on the Android test classpath. These are the final tasks in the parallel lane.

### Owner check — I08

Use the full debug APK after the Builds UI is wired and an Actions token with permission to read artifacts. Use the I07 reference FAP build on firmware 1.5.1 if checking Flipper compatibility.

1. Open the successful correlated run and retrieve its output. Expect typed, verified files under the run with the selected source SHA.
2. Export the reference FAP through the system picker to a folder of your choice. Expect a file matching the size and SHA-256 in the manifest.
3. Interrupt a larger transfer, then retry it. Expect no incomplete file to appear as usable and a fresh download to succeed.
4. Try an expired artifact and a build with incompatible metadata. Expect a specific error and no verified artifact or install action.
