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
| `I07` | M1 | required-reference-scope | implemented_unverified | — |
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
| `H01` | M3 | required-reference-scope | implemented_unverified | — |
| `H02` | M3 | required-reference-scope | implemented_unverified | — |
| `H03` | M3 | required-reference-scope | implemented_unverified | — |
| `H04` | M3 | required-reference-scope | implemented_unverified | — |
| `H05` | M3 | required-reference-scope | planned | — |
| `H06` | M3 | required-reference-scope | implemented_unverified | — |
| `H07` | M3 | required-reference-scope | implemented_unverified | — |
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
- CI on PR #28 (head `bdc1133`): CI ✓ (build-test), Emulator smoke ✓ (launch + Echo send on an x86_64 emulator), Desktop host core ✓, Desktop Linux spikes ✓. PR #28 merged into `desktop-replacement/integration`.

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

---

## Session 2026-11-29 (main lane) — Wave 1: editor and Git on the phone

Branch `desktop-replacement/wave-1` (from integration after PR #28 merged), PR into `desktop-replacement/integration`. Status of every item below: **`implemented_unverified`** until the owner reports back on a phone.

**Tasks.** `ProjectWorkspace` port + private adapter (replaces `F04` for now, per brief A; `F04` itself stays planned/backlog), `I04`, `I02`, `I03`, `S03`, agent tools for read/edit/Git (brief E). Not touched: `I01` (backlog), `F05`/`F06` (Wave 2).

**What a user can do now that they could not before** (all through Develop → Project, the new first Develop tab):
1. Clone an HTTPS/SSH repository onto the phone, submodules included (each checked out at the commit the parent pins).
2. Browse files, edit with undo/redo, save with Ctrl+S or the button; an edit made behind the editor's back (terminal, pull, agent) is detected, never overwritten without a choice; unsaved text survives a crash.
3. See changed files, stage/unstage, discard (confirmed), commit (identity required), switch/create branches, fetch, pull, push.
4. Pull a diverged branch: clean merges commit; conflicts open a resolver (mine/theirs/ancestor per region, whole-file choices), continue or abort, and the unfinished merge is still there after the app is killed.
5. Save HTTPS tokens (per exact host) and SSH keys encrypted; unknown/changed SSH host keys are shown with their fingerprints and nothing is sent until the user trusts them.
6. Ask the agent about the project: it reads the working tree, proposes hunks for review, applied through the editor's own save path; its `git_*` tools ask before every write or network call.
7. Type into the terminal with a hardware keyboard (arrows, F-keys, Ctrl-chords), paste with Ctrl+Shift+V, and see wide characters/emoji/combining marks drawn as whole graphemes.

**Design decisions worth knowing.**
- `ProjectWorkspace` (new, ~100 lines) rather than the older heavy `WorkspaceProvider` contract: that one has no containment guard, rename or delete and recomputes digests by reading whole files. Revisions are SHA-256 of content, saves are compare-and-set, `.git` is protected, symlink escapes refused.
- Submodules are nested ordinary repos (`<path>/.git` directory) because the engine refuses `.git` files; the engine treats gitlinks as inert placeholders so the parent's status stays clean. Relative `.gitmodules` URLs resolve against the parent URL.
- A diverged pull uses diff3 markers so the ancestor text is available in the resolver.
- Host-key trust reuses `RemoteHostStore`'s pinned known hosts (one trust record for SSH terminals and Git). The transport refuses an unknown/changed key and the policy records it for the UI.
- Where the audit's rows were concerned: "GitClient is DI-created with no production UI caller", "pull returns NeedsMerge", "SSH defaults to NONE and unpersisted trust", "no UI use of the editor engine", "renderer reads Cell.char", "input encoders have no UI consumers" are each addressed above. Not addressed (later waves): history restoration vs surviving terminal process, docked layout panes.
- Android-dependent mapper (`AndroidKeyMap`) lives under `data/`, and tests that need `data/` live under `test/.../data/`, so the JDK-only host lane (which maps `domain/`) stays green.

**Commands and results (container).**
- Root gate + `:app:assembleFullDebug :app:assemblePlayDebug :app:compileFullDebugAndroidTestKotlin`: BUILD SUCCESSFUL; 4513 tests per flavor (+51 over Wave 0), 0 failures, 11 skipped (pre-existing).
- Host lane (`desktop/`, Android env unset): `:core-host:test` BUILD SUCCESSFUL; 3230 tests, 0 failures; `check_pins`, `check_root_unchanged tree|history` OK.
- New tests: `ProjectGitFlowTest` (real `git http-backend` + git CLI oracle: clone→edit→commit→push→divergent pull→conflict→resolve→continue→push, process-death reopen, abort, clean merge, fast-forward protection, branches, recursive pinned submodule), `PrivateProjectWorkspaceTest`, `DocumentSessionTest`, `ProjectAgentTest`, `GitAccessTest`, `ProjectRegistryTest`, `TerminalRowLayoutTest`, `AndroidKeyMapTest`. Emulator smoke gains the Project-tab render and a workspace+Git-on-Android-runtime test (compiled here; runs in CI).

**Honest gaps.** Nothing ran on a phone. The acceptance flow ran on the JVM against a real git server, not as an instrumentation test (the emulator has no git server to clone from); emulator smoke covers rendering and the engine on the Android runtime. Large-repository performance, IME behaviour in the editor field, TalkBack, real GitHub/SSH hosts are unverified. The agent's consent prompt is a simple per-call dialog; authority/receipt logging for these tool calls arrives with `F05`.

**Owner check — Wave 1** (debug APK; needs a Git remote you can push to — a scratch repo is ideal. ≤15 min):
1. Develop → Project → "Git access": set name and email; save an HTTPS token for your host (or an SSH key). Expect it listed (token never shown again).
2. Clone a small repo you own (try one with a submodule if you have one). Expect progress text, then the project opens on its branch with ↑0 ↓0.
3. Files → open a file, type a change. Expect a ● next to the name; Undo/Redo work; Save → "Saved." and ● disappears.
4. Changes → the file appears under "Not staged"; Stage it; write a message; Commit. Expect "Committed …" and ↑1.
5. Push. Expect "Pushed." and ↑0. Check the commit on your host.
6. On another machine (or the host's web UI) change the SAME line of the same file and push. On the phone, edit that line, commit, then Pull. Expect "Merge stopped: 1 file(s) conflict".
7. Force-quit the app and reopen it → Project: expect the conflict screen again. Choose "Both" (or any) for the region → Apply; then Continue. Expect "Merge committed"; Push.
8. Edit a file in the Terminal (`echo x >> file`, in the project directory shown under Files if you can reach it) while it is open in the editor, then return to the editor. Expect a "changed outside the editor" banner, not a silent overwrite.
9. Project → Agent: ask "summarise this repo and add a line to the README". Expect hunks to review; Apply; the README shows as changed. Ask it to commit: expect an Allow/Refuse prompt before the commit.
10. Terminal tab with a hardware keyboard: tap the grid, press ↑ and Ctrl+C in a running command; run `echo 漢字 😀`. Expect arrow/Ctrl handling and aligned wide characters. Report any misaligned columns.

**Next ready tasks.** Wave 2: `F03` (port execution-fabric by value), `F05`, `F06`, `L04/L05`, `L01/L02`, `L03`, `I05`, `L07–L09`.

---

## Session 2026-12-02 (main lane) — Wave 2: run things

Branch `desktop-replacement/wave-2` (from integration after PR #29 merged). Status of every item: **`implemented_unverified`**. Wave 1 (PR #29) was merged first at the owner's request.

**Tasks.** `F03`, `F05`, `F06` (new state only), `L01`, `L02`, `L03`, `L04`, `L05`, `I05`, `L07`, `L08`, `L09`. Not touched: `L06` (toolchain pinning), `L10–L17`, `I10`.

**What a user can do now that they could not before.**
1. Develop → Audit → Run: pick **This phone** (system shell) or **Termux**, pick a project, run a command in the project's files with live output, **Stop** it, and see which files came back. Close the app mid-run and **Reattach** from "Recent runs": a Termux job still running is found again, a finished one shows its result, one whose contact was lost says so.
2. Run saved **recipes** in Termux — Python (virtualenv + a native package), TypeScript (build, test, serve + in-app preview of the localhost page), C, Rust — starting from an "Create example project" button.
3. Let the **agent** run commands (`run_command`, asks before each call) and let **Loops** have a `Run command` step — only after separate "Allow the agent here" / "Allow Loops here" grants; watched targets still need your own confirmation, which neither can give.

**Design decisions worth knowing.**
- **Termux as a supervised job, not a blocking call.** The old bridge waited for the RUN_COMMAND callback (so cancel was impossible, output arrived at the end, and a timeout was labelled failure while the command ran). The job protocol keeps all state in files inside Termux; the provider polls them. Plugin success (`err == RESULT_OK(-1)`) and the command's exit status stay separate channels, as the brief requires.
- **Honest states.** Unreachable Termux → `TARGET_STATE_UNKNOWN` (and back to running when it answers); wall-clock overrun → `FAILED_SAFE` only after the stop is observed; `CANCELLED` only when the exit is seen; a local run in flight when the app died → unknown after restart; a vanished job → unknown, never success.
- **Authority at dispatch.** `GuardedLauncher` takes no grant id; the agent and loop principals are distinct from the user's; a grant for **This phone** does not cover **Termux** (own target id).
- **Mirror not SAF.** Per brief A, the donor's SAF workspace mirror was replaced by `WorkspaceMirror` over `ProjectWorkspace`. Termux cannot read this app's private storage, so files travel as checksummed, bounded base64 chunks of one tar archive; write-back is compare-and-set on content digests, new files never overwrite, deletes only if asked and unchanged.
- **Real-shell tests found real bugs**, now fixed with regression tests: `kill -TERM -- -pid` is illegal in dash (group kill silently fell back and orphaned children); a cancel raced the supervisor's cleanup and reported "unconfirmed"; the status script could report a freshly started job as `lost` because it read the pid file and then tested whether it existed (a time-of-check race; ~1 in 400 jobs).
- **Dropped from the donor** (recorded, not hidden): SAF mirror, Fylz workspace handoff + coordinator + intent filter (I01, backlog), Windows-compat bridge (its probe printed availability before a successful run — backlog S07), browser harness (L15, backlog), `documentfile` dependency. Kindle/Workdeck are compile-only; the Workdeck accessibility service is declared in the **full** flavor only.
- **F06 scope.** New persisted state (run journal, project list, drafts) is versioned JSON with tolerant readers and tests; Room is unchanged (v11 on main and on the merge), so there is no migration. The PR #9 chat draft/partial-reply recovery (`d3e7b54`) is **not** ported (off the critical path of the target list; still a candidate).

**Commands and results (container: JDK 17, SDK 36, NDK 28.2).**
- Root gate + `:app:assembleFullDebug :app:assemblePlayDebug :app:compileFullDebugAndroidTestKotlin`: BUILD SUCCESSFUL; 4622 tests per flavor (+109 over Wave 1), 0 failures, 11 skipped (pre-existing).
- Host lane (`desktop/`, Android env unset): BUILD SUCCESSFUL; 3306 tests, 0 failures (the real-shell Termux tests run there too); `check_pins`, `check_root_unchanged` OK. `make -C kindle-client test` passes.
- All compile errors from run 36165842318 are gone in both flavors (see commit "port execution-fabric by value").
- Tests of note: `TermuxJobRunnerTest` (hostile argv byte-for-byte over ~100 inputs, env, 40 000-line output, live output, cancel with KILL escalation, lost/missing/starting, 150-job start race), `TermuxExecutionProviderTest` (kill-and-relaunch reattach), `LocalProcessHardeningTest` (100 000 lines through a pipe, argv safety, confirmed cancel, limits, symlink-proof working directory), `WorkspaceMirrorTest`, `GuardedLauncherTest`, `ProjectRunnerTest`, `ProjectCommandServiceTest`, `RecipeEndToEndTest` (all four recipes run for real with the host's python/node/clang/cargo standing in for Termux's, including `pip install` and an HTTP server that is fetched and then cancelled), `NoUnguardedLaunchTest`.

**Honest gaps.** Nothing ran in a real Termux or on a phone. Not verified: that Termux's RUN_COMMAND delivers results to the non-exported result service as designed, that a `nohup`ed job survives Termux's own process management and Android's phantom-process killer (the state machine reports `lost`/unknown if not), `pkg`-provided toolchains, pip building a C extension on bionic, WebView rendering of the localhost preview, TalkBack, thermal/battery behaviour. Authority grants are in memory (as before): after an app restart you re-allow targets. The Loop `Run command` node has a describe-only entry for imported loops but its run-start sheet wording is the generic tool line.

**Owner check — Wave 2** (debug APK; install Termux from F-Droid and set `allow-external-apps=true` in `~/.termux/termux.properties`; in Termux run `pkg install python clang nodejs rust git` once; grant Fonebrew the "Run commands in Termux environment" permission. ≤15 min):
1. Develop → Project: clone or open a small repo. Develop → Audit → Run: choose **This phone**, command `ls -la && echo done`. Expect "Allow this phone?" once, then live output and ✓ succeeded.
2. Same, command `sleep 100`, tap **■ Stop**. Expect "cancelled" within a few seconds (not "unknown").
3. Choose **Termux**, command `uname -a && python --version`. Expect output from Termux and a receipt.
4. Termux, command `for i in 1 2 3 4 5 6 7 8; do echo tick $i; sleep 2; done`. While it runs, leave the app (Home) and come back after ~20 s. Expect all lines, or **Reattach** under Recent runs showing the finished result.
5. Start the command from step 4 again and **force-stop Fonebrew** mid-run, reopen, Run → Recent runs → **Reattach**. Expect the live output to continue (or the finished result) — not a failure. Report what you see.
6. Recipes → C → **Create example project**, select it under Project, then C → Build, Run the test, Run. Expect `Hello, Fonebrew!` and a `build/` folder appearing in the project.
7. Recipes → TypeScript → Install TypeScript, Build, Run the test, then Serve + **Open preview**. Expect the greeting page in the in-app preview; Stop the serve.
8. Recipes → Python → Set up (installs MarkupSafe; first time takes a while), Run the tests, Run the app. Expect `native speedups: True` and an escaped HTML line.
9. In a Termux run that writes a file, edit that same file in Develop → Project meanwhile. Expect the run's result NOT to overwrite your edit ("1 NOT written because you changed them meanwhile").
10. Develop → Project → Agent: ask it to "run the tests". Expect a refusal mentioning "allowed the agent" until you tap **Allow the agent here** in Run; afterwards each run asks you first.

**Next ready tasks.** Wave 3 (cloud builds): `I06`, `I08`, `I09` (Codex lane: `I06`, `I07`, `I08`; `H01` first). Then Wave 5's `S02`, `S10`, `L14`. `L06` (toolchain recipes pinning) if recipes need reproducibility.

## Session 2026-11-30 (parallel lane) — I06

- Branch `desktop-replacement/i06-ci-correlation`, implementation commit `a3eb9ab4f85f9f707e16b4a2942587aff23b2ad4`, [PR #33](https://github.com/mbaliga/Android-IDE-core/pull/33). I06 is `implemented_unverified`.
- GitHub dispatch and observation bind the run to its nonce, actor, repository, workflow, branch and source. Exact-run cancellation and the app-private reconnect journal distinguish accepted cancellation from confirmed termination.
- Four focused JVM fixture tests passed. `git diff --check` and `check_root_unchanged.sh history|tree` passed. Section 7 hosted gates were started. Live disposable dispatch and phone checks remain pending.
- The main lane must route Settings dispatch and RunSessionDriver through the durable BuildsRepo factory. MockWebServer requires a Gradle dependency outside lane scope.
- Next task is I07.

### Owner check — I06

Use a full debug APK with the durable Actions route wired and a GitHub test repository containing the correlated workflow. Use test credentials authorized to run and cancel Actions.

1. Request builds for two known revisions in quick succession. Expect distinct run IDs and the intended source SHA for each.
2. Request a third build while changing the dispatch branch and with an older successful run visible. Expect the requested SHA or an explicit unknown state. No artifact should become available while the run is unknown.
3. Relaunch during a build, reconnect, and request cancellation. Expect the same run ID, followed by a stopped state only after GitHub confirms it.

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

## Session 2026-12-04 (main lane) — Wave 3: cloud builds and self-maintenance

Branch `desktop-replacement/wave-3` (from integration after PR #36 merged at the owner's request). Status: **`I06`, `I08`, `I09` are `implemented_unverified`**. Nothing here has run on a phone or against a real Actions run.

**What came from where.** `I06` ([PR #33](https://github.com/mbaliga/Android-IDE-core/pull/33)) and `I08` ([PR #35](https://github.com/mbaliga/Android-IDE-core/pull/35)) were already built by the parallel lane; their branches were merged here unchanged (only PROGRESS.md conflicted) so `I09` could build on them. Those two PRs stay open and become merged-by-content when this one lands. `I07`, `H01`, `H03`, `H04` (PRs #30–#32, #34) are Wave 4 and were **not** merged.

**Main-lane wiring the parallel lane asked for.** `RunSessionDriver` now uses the durable `FileCiRunJournal` (it used an in-memory one, so a relaunched app lost its CI run). A journaled run is turned into I08's retrieval request from the journal record alone (`SelfBuild.artifactRequest`): the host is only asked *which* artifact of that run, and there must be exactly one, unexpired, named `fonebrew-self-build`. Builds → Self-build fetches, judges and exports through the system picker.

**I09 — what it does.**
1. **Verify before install.** `InstallGate` reads package, version code and signer digests from the APK file itself (platform parse), never from a name or manifest. Upgrade = same package + identical signer set + newer version. Fresh install is labelled fresh, never "upgrade". Signer mismatch, downgrade, same version, wrong package, unsigned, manifest-vs-file disagreement and key-rotation lineage are all blocked, with guidance that never offers "uninstall" as the fix (it destroys the app's data). Another Fonebrew flavor is refused outright. The system installer is launched from exactly one place (`ApkInstaller.startSystemInstaller`) and a source-scan test pins that.
2. **Phone/watch pair.** `SelfBuild.checkPair` requires the same application ID and signing key (the Data Layer rule) and the right roles/flavor, and the Builds screen shows the verdict per flavor.
3. **Stable signing.** `-Pfonebrew.stableSigning=true` signs debug variants of `:app` and `:watchbrew` with the `FONEBREW_KEYSTORE_*` key and **fails if it is missing** — never a runner-minted debug key.
4. **`self-build.yml`.** Dispatched with the I06 nonce + source SHA; pinned checkout; runs the JVM gate; assembles phone and watch in both flavors; `scripts/self-build/manifest.py` (unit-tested) requires ONE signing certificate across all four APKs and writes the I08 manifest with per-APK identity claims; uploads an Actions artifact. It never publishes. Build/test, install and store publication remain three separate operations (`SelfBuildOperation`); nothing starts the third.

**Two real bugs found by the gate and fixed (both mine, from Wave 2).** Each has a test that fails on the old code:
- `LocalProcessExecutionProvider.observe` emitted only the receipt for a run that had already finished, so a fast command attached late reported success with an empty log.
- `conclude()` (local and Termux providers) published the receipt before writing the final state to the journal, so an observer that saw the receipt could reconnect through a fresh provider and find the run "restarted/unknown".

**Commands and results (container: JDK 17, SDK 36, NDK 28.2).**
- Host lane (`desktop/`, Android env unset): BUILD SUCCESSFUL, 3333 tests, 0 failures. `check_root_unchanged history|tree` OK. `make -C kindle-client test` and the manifest script's tests pass.
- Root gate: Full flavor green; the **Play flavor failed once per full run on a different test each time**: the first two were the two real bugs above (fixed). The third, `GitCheckIgnoreInteropTest > matcher agrees with git check-ignore on randomised trees`, failed because `git init` exited **137 (SIGKILL)** inside the 120-tree loop. It passes 3/3 run alone and in two bisected groups (all Termux tests + it; all local-process/project-runner/recipe tests + it), so it needs more of the full suite to appear. **Cause not established**; I have not claimed it is an environment fault. See "Open" below. CI's `build-test` on the same head is the independent check.
- Not run here: `:app:assemble*Debug` after the I09 Gradle edits, and nothing exercises `self-build.yml` (it needs the signing secrets and a real dispatch).

**Open.** (1) The unexplained SIGKILL of `git init` in the full local Play run (see above). (2) `I09` "done when" items that need a real run: both flavor gates from the phone, certificate check on a real APK, in-place upgrade without data loss, pair identity, failed build, wrong signature, cancelled install, rollback wording. (3) The Settings → CI "Trigger" button still sends an uncorrelated dispatch; it only lists runs and never feeds an install, so it was left alone.

**Owner actions before the checklist can work.**
- Add repository secrets `FONEBREW_KEYSTORE_BASE64` (base64 of the keystore), `FONEBREW_KEYSTORE_PASSWORD`, `FONEBREW_KEYSTORE_ALIAS`, `FONEBREW_KEY_PASSWORD` (the same names the local signing contract already uses). `CORE_SUBMODULE_TOKEN` is reused if you have it.
- **One-time reinstall.** Existing sideloads were signed with whatever debug key their machine had. Android will not update in place across keys, so the first install of a stable-signed build replaces the app and **its data is lost unless exported first**. Export before switching; after that, upgrades keep data.

**Owner check — Wave 3** (debug APK built the usual way, a GitHub host with an Actions token connected, the secrets above set, a spare test repo or this one; ≤15 min plus build time ~1–2 h on CI):
1. Develop → Run → choose the **CI** target → **Self-build (phone + watch)** → Run. Expect a watched-object confirmation, then a correlated run id appears under Builds → Self-build ("run 1234…", the commit you dispatched).
2. Quickly start a second self-build after pushing a new commit. Expect two rows with distinct run ids and their own commit SHAs; neither shows the other's results.
3. Force-stop Fonebrew while a run is in progress and reopen. Expect the same run still listed with the same id.
4. Remove one signing secret and dispatch. Expect the run to **fail at the signing step** with "Refusing to build with a debug key" (and no artifact). Restore it.
5. After a successful run: **Fetch and verify results**. Expect four APKs (phone and watch, full and play) plus a test log, listed with sizes, "SHA-256 verified", and for each APK a verdict line. The watch/phone pair line should say "same application ID and signing key".
6. On the full-flavor phone APK whose version is higher than the installed one and signed with the stable key: expect "Upgrade in place (N → N+1)" and **Install** enabled; install it and confirm your data is still there. (If your installed app was signed with an older key, expect "Blocked: … different key" and guidance that does NOT say uninstall.)
7. Try Install on the **play** flavor APK from the full-flavor app. Expect it refused ("different application ID").
8. Tap Install, then cancel in the system installer. Expect nothing changed and no error loop.
9. **Export…** an APK through the system picker to a folder you choose; compare its SHA-256 with the manifest (`sha256sum`). Expect equal.
10. Try Fetch on an old run whose artifact has expired (retention is 7 days). Expect "Artifact has expired" and nothing stored as usable.

**Next ready tasks.** Wave 4 (Flipper) — the parallel lane's PRs #30–#32 and #34 are waiting; `H02`, `H06`, `H07` and the Loop recipe are main-lane after Wave 2. Then Wave 5's `S02`, `S10`, `L14`.

## Session 2026-12-04 (main lane) — Wave 4: the Flipper loop

Branch `desktop-replacement/wave-4` (from integration after PR #37). Status: **`H01`, `H03`, `H04`, `I07` (parallel lane, merged here by content) and `H02`, `H06`, `H07` (this lane) are `implemented_unverified`.** Nothing here has touched a Flipper, a USB port or a real Actions run. PRs #30–#32 and #34 become merged-by-content when this lands.

**Firmware this is written against (pinned, nothing else is claimed):** official firmware **1.5.1**, RPC protocol **0.25**, app SDK API **88.2**, hardware target f7. Any other version is refused for RPC, deploy and update; the serial console works on any verified normal-mode Flipper.

**What the main lane added**
- **Storage, App and Update RPC** on the lane's `FlipperRpcSession`: stat, mkdir, streamed write (one command ID, `has_next` frames of 512 bytes), md5, delete, rename; app start, lock status, exit, get-error; system update. Tags and field numbers come from the pinned `flipperzero-protobuf` commit `1c84fa4…` (see `fixtures/devices/flipper/rpc/README.md`); the 30 new golden vectors were generated from those `.proto` files with `grpcio-tools` 1.76.0, and the original twelve regenerate byte-identically.
- **H02 serial console.** `FlipperConsole` is a `ShellSession`, so the existing terminal renders it (Terminal → **Flipper** chip or `/flipper`). It needs a verified, still-attached normal-mode Flipper and the **one device lease** (`FlipperLease`): while the console, an RPC session or an update holds the link, a second claimant is refused by name. Scope gap: this is the **Flipper CLI only**; a generic "any CDC serial device" console is not built.
- **H06 deploy.** `FlipperDeployer`: compatibility check (firmware, SDK API, known RPC, same attachment), stage to `<app>.fap.fbstage`, compare the device's MD5 with what was sent, only then replace the app; launch refuses if another app holds the device and reports **Running only after the lock is observed**; stop reports **Stopped only after the lock is seen to clear** and says plainly when an app ignores remote exit; read-errors returns the device's own code and text. The `.fap` comes from I08's verified artifact (`FlipperAppPackage.fromVerified` re-hashes it).
- **H07 update.** `FlipperUpdatePackage` unpacks the firmware recipe's `.tgz` on the phone with a strict tar reader (regular files only; no links, absolute or `..` paths; one top directory; size and count caps; `update.fuf` required). `FlipperUpdater` writes `/ext/update/<dir>/…`, MD5-checks every file, asks the device to apply it, and `verifyAfterReboot` reports **Verified only when a NEW attachment reports the expected firmware**; a device back on the old firmware is "not applied", and nothing returning is "state unknown", never failed or succeeded.
- **Loop recipe.** `FlipperLoopRecipe`: build → fetch → validate → deploy → launch over injected ports; stops at the first failure and marks the rest SKIPPED; an app that starts but is not seen running is a FAILED launch.
- **Android glue.** `FlipperDeviceService` (lease → permissioned CDC link → identify on that link → console / deployer / updater) and the terminal holder's third target.

**Assumptions I could not check without a device (each is a place the first real run may differ)**
1. `app_start_request` accepts a full `/ext/apps/Tools/….fap` path on 1.5.1 (qFlipper and uFBT do this; not observed here).
2. `app_exit_request` only works for an app that handles RPC; a plain `.fap` will likely answer "not running/unsupported" and the flow then tells you to leave it on the device. `app_get_error` is only meaningful while an app runs.
3. The update `.tgz` is unpacked on the phone (as qFlipper does) rather than extracted by the device; the staged layout `/ext/update/<dir>/update.fuf` is from the protocol docs, not observed.
4. The console tells "idle" from "unplugged" by the transport's "timed out" wording on a read; a different exception message would end the console early.
5. The device's MD5 is the only integrity check it offers; the host checks SHA-256 before anything is sent. Neither proves who built the app or firmware.

**Honest gaps.** (1) The **full Loop has no button**: the recipe and the device service exist and are tested with fakes, and its build/fetch ports are I06/I08, but nothing yet dispatches `flipper-build.yml` from the UI and feeds the result into the recipe. (2) H02 is Flipper-only (above). (3) `H05` (Fylz-facing storage) is backlog by design.

**Commands and results (container: JDK 17, SDK 36, NDK 28.2).** Root gate (`:core-engine:testFullDebugUnitTest :testPlayDebugUnitTest :checkLicense :watch-bridge:test :watchbrew:test*`): BUILD SUCCESSFUL. Host lane (`desktop/`, Android env unset): BUILD SUCCESSFUL. 55 Flipper tests run (golden vectors for fragmented/coalesced frames, wrong IDs and dropped replies from the lane, plus the new storage/app/update vectors, an in-memory fake device for deploy/update, and fake-link console tests). One of my own console tests hung on virtual time the first time and was fixed (the test, not the code). A first host run also caught two vector IDs that did not match the command order in my tests; fixed. Assembly of both flavors: see the CI row on the PR.

**Owner check — Wave 4.** Needs a **Flipper Zero on official firmware 1.5.1** (update it first if it is on anything else), a USB-C cable (or OTG adapter) and the full debug APK. SD card inserted. ≤10 steps:
1. Plug the Flipper in (screen on, not in an app). Develop → Terminal → **Flipper**. Grant the USB prompt. Expect the CLI prompt `>:`; type `device_info` and expect the firmware lines.
2. In the same Terminal, run `/phone` then `/flipper` again. Expect a fresh prompt each time and no stuck state.
3. Unplug the cable while the console is open. Expect "session closed"/disconnected, not a freeze; replug and reconnect.
4. With a **non-1.5.1** Flipper (if you have one) expect the console to open but RPC/deploy/update to be refused with the version named.
5. Get the reference `.fap` from the `flipper-build` run (Builds → fetch) and deploy it to the Flipper. Expect it under Apps → Tools, a successful MD5 compare, and the app listed as **Running** only when it is actually on screen.
6. With another app already open on the Flipper, try to launch. Expect a refusal naming that, and nothing started.
7. Stop the reference app from the phone. Expect either "Stopped" (and the app closed on the device) or "this app does not accept a remote exit" — never a stop claim while it is still on screen.
8. Corrupt test: unplug mid-transfer during a deploy. Expect an error, and the previous version of the app (if any) still working.
9. Update: take the firmware-recipe `.tgz` for **1.5.1** (a same-version reinstall is the safe test), stage and start. Expect the Flipper to reboot into the updater, come back, and the phone to say **Verified 1.5.1** only after it re-identifies a new attachment. Keep the Flipper charged and the cable steady.
10. Try the console and an RPC action at the same moment (console open, start a deploy). Expect "in use by serial console", not interleaved bytes.

**Next ready tasks.** Wave 5: `S02`, `S10`, `L14`, then the capability screen and the STATE.md truth-up. Before that, the missing Loop button (above).

## Session 2026-12-05 (main lane) — Wave 5: panes, display access, language server, status

Branch `desktop-replacement/wave-5` (from integration after PR #38). Status: **`S02`, `S10`, `L14` are `implemented_unverified`; `S01`/`R03` are only partly covered (a plain status list).** No phone, display, keyboard, TalkBack or real language server was used.

**What was built**
- **S02.** `Workbench` controller (editor / terminal / output panes, resize, split, close, maximise, focus, undo, persisted per display) over the existing `PaneLayout`; `DockedWorkbench` UI and a Develop **Workbench** tab. PR #22 was a doc plus `PointerLayoutMachine`: no second layout model was kept.
- **S10.** Keyboard operation, focus routing, context menus and TalkBack labels for the Workbench; layout keyed by display fingerprint so detach/attach restores state. Kindle/Workdeck untouched.
- **L14.** `LspClient` + `LspFraming` + `ProcessLspTransport`, an app-level `LspService` and a Problems pane. Tested with a fake server and a real stdio Python stub (diagnostics, stale rejection, crash, restart, server-initiated requests).
- **Status tab** (`Capabilities`): what works, where it runs, how far it was checked.

**Assumptions I could not check**
1. A process can be launched from the app's private storage on the target phone (SELinux/exec rules); failures surface as text in the Problems pane.
2. Divider drags, 24dp hit areas, context-menu opening and focus rings behave on touch, mouse and TalkBack as the code intends.
3. Real servers (`pylsp`, `typescript-language-server`) accept full-text sync and push `publishDiagnostics` as the stub does.

**Honest gaps.** (1) No language server is bundled and no delivery path is chosen. (2) The editor has no change hook, so "Check file" re-sends saved text; typing does not update diagnostics. (3) No completion UI; no debugger. (4) Problems pane uses the first project in the registry. (5) Undo history also records focus changes. (6) The Status list is hand-written; S01/R03's versioned evidence matrix is not built.

**Owner check — Wave 5** (debug APK, ~15 min; a keyboard and an external display help; a server such as `pylsp` reachable by a command from the app's environment is optional):
1. Develop → **Workbench**. Expect editor and terminal panes (phone: stacked).
2. Drag the divider. Expect the panes to resize, with minimum sizes respected.
3. Leave Develop and come back; kill and reopen the app. Expect the same layout.
4. Tap the terminal pane, type a command. Expect the terminal to take focus; the same session as the Terminal tab.
5. With a hardware keyboard, move focus between panes and open a pane menu without touch. Expect a visible focus ring and the menu.
6. Turn on TalkBack. Expect each pane and divider announced by name.
7. Attach an external display, then detach. Expect no lost editor text or terminal session.
8. Workbench → Problems (output pane): with no server, expect "No language server is running." If a server is available, enter its command, a language id and a file path, Start, Check file. Expect diagnostics or a plain error.
9. Edit the file, Check file again. Expect the list to update; stop the server process and expect "stopped unexpectedly", then Restart.
10. Develop → **Status**. Expect the list, with nothing marked checked on a phone.

**Commands and results.** See the CI row on the PR for the root gate, host lane, kindle-client test and both assembles.

**Next ready tasks.** Decide the server delivery path (L14), an editor change hook, then the evidence matrix (S01/R03).

## Session 2026-11-30 (parallel lane) — H01

- Branch `desktop-replacement/h01-usb-transport`, implementation commit `403826f904402c2da063473f1a90ed77ef3db95a`, [PR #30](https://github.com/mbaliga/Android-IDE-core/pull/30) into integration. H01 is `implemented_unverified` for physical USB.
- The existing Develop → Hardware AVR USB path now preserves CDC packet tails, checks USB setup and control transfers, bounds stalled writes, and closes its link after detach, cancellation, or normal completion. USB permission is checked per attachment, with replies bound to the specific request and device.
- `git diff --check` and `check_root_unchanged.sh history|tree` passed. Root and isolated host section 7 Gradle gates were started under JDK 17. Final CI evidence will be recorded on the PR. No Android phone or USB accessory was available.
- Next task is H03. Flipper console and UI wiring remain main-lane work.

### Owner check — H01

Use the full debug APK, a USB OTG cable, and a supported optiboot AVR board such as a genuine Uno R3. Choose a harmless Blink image built for that board. H01 does not require Flipper firmware.

1. In Develop → Hardware → This phone USB, connect the board and rescan. Expect the attached USB device to be listed.
2. Choose the image and deny the USB permission prompt. Expect a denial message and no upload.
3. Try again and grant permission. Expect signature identification before programming, followed by completion and the Blink behavior.
4. Start another upload and unplug the cable during sync or upload. Expect an error without a success message, and the panel to become usable again.
5. Reconnect and rescan. Expect the new attachment to request permission again. Grant it and confirm the same image can upload.
6. Force-stop and relaunch with the board disconnected. Expect an empty rescan, followed by normal discovery and permission checks after reconnecting.

## Session 2026-11-30 (parallel lane) — H03

- Branch `desktop-replacement/h03-flipper-identity`, implementation commit `8d56e15c0c2469da7408fab46373812eb366300a`, [PR #31](https://github.com/mbaliga/Android-IDE-core/pull/31). H03 is `implemented_unverified`.
- Android descriptor mapping and the read-only device-info probe are available for the Hardware flow. The probe binds firmware, RPC and app API compatibility to the live USB attachment and omits hardware serials. Shared STM32 DFU stays ambiguous.
- `git diff --check` and the root-unchanged history check passed. Section 7 Gradle jobs were started. No phone or Flipper was available. The main lane must connect the Hardware view to the H01 lease and supply attachment freshness before the owner can run this check.
- Next task is H04.

### Owner check — H03

Use the full debug APK after the Hardware view is wired, a USB OTG cable, and a Flipper Zero on official firmware 1.5.1. Use a separate generic CDC or STM32 DFU board for the comparison if available.

1. Connect the Flipper in normal mode and approve USB access. Expect verified device-info fields with firmware 1.5.1, RPC 0.25 and app API 88.2.
2. Unplug and reconnect. Expect the old identity to become unavailable and the new attachment to require fresh permission and device info.
3. Connect the comparison board or put the Flipper into its bootloader without applying a firmware update. Expect no Flipper app operations. A shared DFU interface should be shown as ambiguous.

## Session 2026-11-30 (parallel lane) — H04

- Branch `desktop-replacement/h04-flipper-rpc`, implementation commit `fb938c570113c31a9f95367ee5972217fbdabcaf`, [PR #32](https://github.com/mbaliga/Android-IDE-core/pull/32). H04 is `implemented_unverified`.
- The RPC adapter can enter and leave the pinned protobuf session over a leased CDC link, negotiate the version and validate ping and device-info responses. Continued device info is assembled without publishing raw device identifiers.
- Four focused JUnit tests passed against golden frames generated from protobuf 0.25. `git diff --check` and `check_root_unchanged.sh history|tree` passed. Section 7 hosted gates were started. No phone or Flipper was available. The main lane must connect the Hardware entry point to the H01 lease and H03 capability.
- Next task is I06.

### Owner check — H04

Use the full debug APK after Hardware RPC is wired, a USB OTG cable, and a Flipper Zero on official firmware 1.5.1 (protobuf 0.25).

1. Open the Flipper connection in Develop → Hardware and approve USB access. Expect the RPC version to read 0.25.
2. Run a ping with a short value and open device info. Expect the matching echo and one assembled firmware/API record.
3. Unplug during a request. Expect a connection error without a successful result. Reconnect and repeat the ping. Expect a fresh negotiation and matching echo.
4. Close the connection, then open its serial console. Expect the CLI prompt to return.

## Session 2026-11-30 (parallel lane) — I07

- Branch `desktop-replacement/i07-flipper-build`, implementation commit `2c5c78d40b7a6ee72d2bd6709f5da9924665f556`, [PR #34](https://github.com/mbaliga/Android-IDE-core/pull/34). I07 is `implemented_unverified`.
- The Flipper workflow accepts a selected source SHA, builds a benign reference app with pinned uFBT, and separately offers the pinned full fbt update recipe. It emits typed files, the log, and a run-bound manifest with SHA-256 digests.
- Both local manifest tests passed. The downloaded f7 SDK matched the official 1.5.1 SHA-256. `git diff --check` and `check_root_unchanged.sh history|tree` passed. Hosted runs verify the Linux artifacts. No phone or Flipper was available.
- The main lane owns choosing the cloud recipe from the phone. Next task is I08.

### Owner check — I07

Use the full debug APK with the correlated Builds UI, a connected GitHub test repository, and a Flipper on official firmware 1.5.1 for the final optional install check.

1. Choose the Flipper reference build and a known commit. Expect an Actions run matched to that SHA.
2. Open the result after it succeeds. Expect a reference FAP, build log, target f7 and SDK API 88.2, with file digests in the manifest.
3. Select the firmware recipe explicitly. Expect a separate run with the full update package and ELF symbols.
4. After the deploy UI is available, install the reference FAP on the matching Flipper. Expect the Fonebrew reference screen and Back to exit.
