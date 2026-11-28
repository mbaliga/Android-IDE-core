# All-branch audit and reuse decisions

Audit snapshot: **28 November 2026**, before creating this plan branch. Repository: `mbaliga/Android-IDE-core`.

## Scope and method

All **31 remote branch heads** were inventoried; pagination was checked and the second branch page was empty. All 27 pull-request records were reviewed for state/head associations, including 11 open PRs. Every branch was checked for ancestry, unique commits, merge-base changes, patch equivalence and instruction files. Targeted source and production-call-site review focused on the active desktop/runtime donors and their overlaps with main. No `AGENTS.md` file was present in any of the 31 audited branch trees.

This is a repository engineering audit, not a claim of exhaustive line-by-line verification of every historical file. Existing CI was inspected at the exact reviewed heads, and the important failing job logs were read. Physical Android/Flipper behavior was not tested. Source counts measure integration scope, not readiness.

| Role | Branch and pinned head |
|---|---|
| Baseline | `main` — `03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d` |
| Primary IDE donor | `claude/fonebrew-development-clzu43` — `e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9` |
| Primary runtime donor | `feat/execution-fabric` — `753bf5b0700f765ea1fd6b83b991d5eb17d5a0e8` |
| Optional native OS ports | `claude/brave-goldberg-uccywx` — `14517e5eb4b91b490c9e8b4bcdaafa3072f1ec50` |

Full SHAs, merge bases, PR records and patch counts are in [branch-inventory.json](branch-inventory.json). “Behind/ahead” below means commits unique to main / commits unique to the branch. A positive patch ID in an old squashed or renamed branch does not itself mean the feature is absent from main.

## Every branch and its disposition

| Branch | Head | Behind/ahead | Reuse decision |
|---|---|---:|---|
| `apk-dist` | [851a529a3b21](https://github.com/mbaliga/Android-IDE-core/tree/851a529a3b21fe916daf6693b376d6cd2bbbf0db) | 243/1 | Orphan release-artifact branch: `.gitattributes`, phone APK and Watch APK only. Record distribution provenance; do not merge into source. |
| `apk-launch-fonebrew-2026-07-17` | [f86fad6180d7](https://github.com/mbaliga/Android-IDE-core/tree/f86fad6180d7b831b868552625fe8d2e3feb0a42) | 208/11 | Historical launch APK updates only. No source capability to reuse. |
| `claude/android-ide-studio-setup-ewconi` | [40e9bc0d17d8](https://github.com/mbaliga/Android-IDE-core/tree/40e9bc0d17d86f201d32715b0eb1807152148027) | 213/1 | PR4/5 merged; one equivalent non-merge patch. Task substrate/free floor/observable slots already present. No replay. |
| `claude/asystemofcells-redesign-s6yv4c` | [677997af2967](https://github.com/mbaliga/Android-IDE-core/tree/677997af29677bfdeab34cdc189eccd250d2ffdc) | 171/2 | PR23 open draft; license/trademark/public-document changes plus Android setup fix. No runtime capability. Keep policy changes outside this feature integration; review setup fix only if still relevant. |
| `claude/brave-goldberg-uccywx` | [14517e5eb4b9](https://github.com/mbaliga/Android-IDE-core/tree/14517e5eb4b91b490c9e8b4bcdaafa3072f1ec50) | 11/11 | PR27 open draft; contains PR22 and adds Apple/Ubuntu Touch proofs, CI and checklists. Optional portability workstream, not a dependency for phone desktop replacement. |
| `claude/core-engine-defork` | [009bf9c5d84c](https://github.com/mbaliga/Android-IDE-core/tree/009bf9c5d84c27f9aedab0a8f5dca97a6b5a1294) | 214/3 | PR3 closed unmerged; early 381-path extraction superseded by PR11/current main. Do not replay old module moves. |
| `claude/default-store-listings-u991hc` | [e09d1430cf08](https://github.com/mbaliga/Android-IDE-core/tree/e09d1430cf08c6344958f3e1b7784804d7046ada) | 177/5 | PR19 open draft; Play listings/icons plus old release workflow. Copy selected metadata only if wanted; do not reintroduce old package names, signing inputs or CI assumptions. |
| `claude/fonebrew-branding-launch-wjweq3` | [9cee70c6201c](https://github.com/mbaliga/Android-IDE-core/tree/9cee70c6201c17a7b064699768baf701b75e94e7) | 165/4 | PR9 open draft; three positive patches and one equivalent patch. `d3e7b54` has unique draft/partial-reply/outbox recovery; other positive changes are public-doc cleanup. Selectively port recovery behavior into current conversation model. No wholesale old `dev.aarso` merge. |
| `claude/fonebrew-development-clzu43` | [e1c6d1bc986d](https://github.com/mbaliga/Android-IDE-core/tree/e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9) | 11/95 | PR25 open draft, previous snapshots PR16/17 merged. Primary source for M1/M2/M4. Integrate coherently, resolve 12 conflicts, connect engines through current authority boundaries. |
| `claude/fonebrew-host-rename` | [bec54357c0da](https://github.com/mbaliga/Android-IDE-core/tree/bec54357c0dad3dc1050cd5b04d513271edb172f) | 5/0 | Already ancestor of main. Preserve rather than cherry-pick. |
| `claude/github-storage-cleanup-7848fg` | [b894ab62a63b](https://github.com/mbaliga/Android-IDE-core/tree/b894ab62a63bd07c43c971173a6a9993039c1f63) | 177/1 | PR20 merged, patch-equivalent artifact cleanup. No action. |
| `claude/hyle-cap-toggle-everywhere` | [8e1e1efe528e](https://github.com/mbaliga/Android-IDE-core/tree/8e1e1efe528ef8fad6273b1f9643e4ae8f5f35c2) | 11/2 | Unique Hyle toggle/UI adoption and submodule pin. Not in development; optional selected reuse after reconciling Hyle upstream. Five main merge conflicts. Not an M1–M4 blocker. |
| `claude/ide-one-click-downloads-nooz-7lv280` | [c6ba3b24cdab](https://github.com/mbaliga/Android-IDE-core/tree/c6ba3b24cdab15bdba07f9fcffa1fc393c11422b) | 210/3 | PR8 merged. Main already consumes Nooz catalogue; old positive patch IDs reflect changed integration history. Do not replay obsolete paths. |
| `claude/live-run-progress` | [13fa05bf0306](https://github.com/mbaliga/Android-IDE-core/tree/13fa05bf030683212a79e0ebb940032239ec9dd6) | 1/0 | Main ancestor; current live step/run progress must survive integration of development tool nodes. |
| `claude/magical-allen-aunfvk` | [235a9b1e0d68](https://github.com/mbaliga/Android-IDE-core/tree/235a9b1e0d6802ae69b1c5660257444b3266a3f9) | 12/0 | PR24 merged; real Room migration is already present. No destructive fallback regressions. |
| `claude/meta-trunk-normalization-2y198w` | [6fd909ff724e](https://github.com/mbaliga/Android-IDE-core/tree/6fd909ff724e8f54ea48b4cf792cbc132a6b2f25) | 212/5 | PR1/2 merged; shared Hyle/crash recovery/CI adoption is historical foundation. Do not reinstate old package layouts or dependencies. |
| `claude/multi-platform-porting-plan-nnvjug` | [92214e0a47f5](https://github.com/mbaliga/Android-IDE-core/tree/92214e0a47f548eaa98acf95379e372e44cf4b3a) | 11/2 | PR22 open draft; included in PR27. Select Android manifest/continuity ideas if useful; reconcile with richer development layout model. Do not maintain two layout brains. |
| `claude/p2-watchlist-settings-extension-xie1kv` | [e145502832f8](https://github.com/mbaliga/Android-IDE-core/tree/e145502832f827d8e3d4726e6d4f6c0d1065ac8a) | 211/1 | PR6 merged; patch equivalent. Watchlist/settings seam already present. |
| `claude/p3-loop-engine-extension` | [5c46f624d0b3](https://github.com/mbaliga/Android-IDE-core/tree/5c46f624d0b32022fb95e77481fe18d86db9d069) | 210/1 | PR7 merged; patch equivalent. Params, budget and step callbacks are baseline. |
| `claude/repo-status-overview-2c0rgm` | [ade98da16071](https://github.com/mbaliga/Android-IDE-core/tree/ade98da16071ae1a0e243ff968827ff271c71d0c) | 203/3 | PR15 open draft; shared crash recovery migration and old Hyle/shared pins. Main has newer integrations. Compare intent if needed; never regress current pins wholesale. |
| `claude/search-feature-e46hm0` | [1b25b11970c5](https://github.com/mbaliga/Android-IDE-core/tree/1b25b11970c525bbd27f6341bee3d574a05bf854) | 204/20 | PR13 merged; deterministic conversation search already present. Its older handoff narrative is not current runtime evidence. |
| `claude/sharp-dirac-rhtv5w` | [bce89b799cf0](https://github.com/mbaliga/Android-IDE-core/tree/bce89b799cf0d380b1ff75d8adbc93916bd59fcc) | 11/1 | PR26 open draft, six home-screen widgets. **Already ancestor of development**; development subsequently strengthens privacy. Do not merge twice. |
| `claude/studio-features-enhancement-iy0ak3` | [cdcc33903784](https://github.com/mbaliga/Android-IDE-core/tree/cdcc339037840524ed051cc7dcf8888570265312) | 203/6 | PR14 merged; conversation instrument/curation and hygiene are already integrated semantically. No replay. |
| `codex/fonebrew-release-completion` | [163cf5a1f856](https://github.com/mbaliga/Android-IDE-core/tree/163cf5a1f856a3e9e958ce4e229706ca24521ee6) | 88/0 | PR18 merged, ancestor main. Hyle file-tab centre room already available; reuse it. |
| `feat/execution-fabric` | [753bf5b0700f](https://github.com/mbaliga/Android-IDE-core/tree/753bf5b0700f765ea1fd6b83b991d5eb17d5a0e8) | 171/55 | PR21 open draft; 55 unique commits and 73 changed paths. Selectively port runtime/Termux/mirror/Workdeck work to the current namespace. Android CI fails compilation; fix integration, authority, lifecycle and staging defects before enabling it. |
| `feat/watchbrew-concept-prototype` | [73fbbc836206](https://github.com/mbaliga/Android-IDE-core/tree/73fbbc83620628c06c69042a33824a771f3eb38c) | 171/56 | Execution-fabric plus one 24-path prototype commit. Preserve useful protocol ideas only after comparing current main WatchBrew; do not replace newer watch implementation or merge execution-fabric twice. |
| `fix/models-carousel-and-terminal` | [93e833713a1d](https://github.com/mbaliga/Android-IDE-core/tree/93e833713a1df46723d80a1a7c21731d56ca329d) | 164/0 | Main ancestor; local terminal/model fixes are already real source. No duplicate terminal project. |
| `fix/scrub-main-pricing-leak` | [18839c69c178](https://github.com/mbaliga/Android-IDE-core/tree/18839c69c178f7dd6b2bce483c071a9af6ff8790) | 204/1 | PR12 open draft; public-doc scrub only. No runtime dependency. Avoid reproducing removed private business material. |
| `main` | [03eca8dc632e](https://github.com/mbaliga/Android-IDE-core/tree/03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d) | 0/0 | Integration baseline. Preserve existing local PTY, current namespaces, Room migration, live progress and shared component boundaries. |
| `refactor/core-engine-extraction` | [fc7d027f5ab8](https://github.com/mbaliga/Android-IDE-core/tree/fc7d027f5ab8b748813e74a7fca60901be7f2b75) | 205/0 | PR11 merged, ancestor main. Current module boundary is authoritative over early defork experiments. |
| `security/scrub-monetization-docs` | [d98e22ab3a1b](https://github.com/mbaliga/Android-IDE-core/tree/d98e22ab3a1beb6c8468f969fcd9ac48cc2045a5) | 208/1 | PR10 open draft; public-doc scrub only. No runtime dependency. |

## Findings that control implementation order

| Severity | Finding | Consequence and tasks |
|---|---|---|
| Blocker | Main's exact-head Android CI fails during submodule checkout; the separate host lane fails a real fixture assertion. | Repair checkout and mapped fixtures before claiming a healthy integration base (`F01`). |
| Blocker | PR21's exact-head Android build fails in runtime, Workdeck, Kindle and IPC code. | Port to the current namespace and fix the complete compiler-error set (`F03`). |
| Blocker | The Fylz contract branch does not implement the operation receiver/status endpoint used by PR21. | A two-repository integration is required; an interface declaration is not a working service (`I01`). |
| High | Git/editor/layout engines exist but several have no production workflow. | Finish UI, credentials, persistence and ownership integration (`I02–I04`, `S02–S03`). |
| High | PR21 user-run UI directly invokes Termux in HOME, bypassing its coordinator/provider. | Connect selected workspace, provider policy, authority and receipts at the side-effect boundary (`F05`, `I05`). |
| High | Timeouts can be labeled failed-safe while work continues; workspace cleanup can race the child. | Durable supervision, unknown states and live leases are prerequisites for real use (`L03`, `L05`). |
| High | Workspace staging aliases IDs, trusts size metadata and replaces outputs unsafely. | Use per-run bounded Fylz-backed materialization/finalization (`L03`). |
| High | CI correlation can select the first unrelated run; the Android-selected local provider hardcodes `/bin/sh`. | Bind run/source identity and add a valid Android execution adapter (`I06`, `L04`). |
| High | USB read/write handling is not yet a reliable transport; the AVR UI bypasses the common verified operation flow. | Repair bytes/lifecycle/verification before building Flipper protocols (`H01`, `H13`). |
| Missing capability | No Flipper-specific implementation was found across all branch heads. | CLI/RPC, deployment, update, DFU recovery, accessory and debugging require explicit work (`H02–H12`). |
| Feasibility risk | Android ARM64 host toolchains, Linux GUI, Windows and AVF are not established by probes or designs. | Run bounded compatibility experiments and retain pending results where appropriate (`L10–L13`, `S05`, `S07`). |

## What main already does, and what it does not

Main has a **real native Android PTY**, with `PtyShellSession` calling `NativePty.spawn` and launching `/system/bin/sh`. Its one-shot `LocalExec` is a separate path. Do not repeat the earlier mistaken conclusion that Fonebrew has only SSH or a host-JVM shell stub. See [PtyShellSession](https://github.com/mbaliga/Android-IDE-core/blob/03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d/core-engine/src/main/java/dev/fonebrew/data/remote/PtyShellSession.kt) and [LocalExec](https://github.com/mbaliga/Android-IDE-core/blob/03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d/core-engine/src/main/java/dev/fonebrew/data/remote/LocalExec.kt).

The distinct `LocalProcessExecutionProvider` is selected in the execution path but still launches `/bin/sh`. Its wait-before-drain output handling can deadlock when a pipe fills; reading the whole output before truncation is not a memory bound. Cancellation and receipts need real termination evidence. `RunSessionDriver` must verify authority at dispatch rather than rely on a caller-supplied grant ID. These are integration defects, not proof that the native terminal is absent. Sources: [provider](https://github.com/mbaliga/Android-IDE-core/blob/03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d/core-engine/src/main/java/dev/fonebrew/domain/execution/LocalProcessExecutionProvider.kt), [driver](https://github.com/mbaliga/Android-IDE-core/blob/03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d/core-engine/src/main/java/dev/fonebrew/data/execution/RunSessionDriver.kt).

`CiActionsExecutionProvider` uses `firstOrNull` run selection and a fallback to an unrelated recent run. The requested source and dispatched run must be correlated before success/artifacts can authorize deployment. Source: [CI provider](https://github.com/mbaliga/Android-IDE-core/blob/03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d/core-engine/src/main/java/dev/fonebrew/domain/execution/CiActionsExecutionProvider.kt).

The USB implementation is a useful starting point, but `CdcUsbSerialLink.read(n)` can discard excess bytes from a received packet; writes need bounded zero-progress handling; interface claims/control transfer return values need checking. `UsbFlasher` implements CDC plus AVR STK500v1, not a Flipper driver. Its UI flow does not establish actual readback through the common `FlashOperationDriver`. `DfuStatus` is a limited status/state codec, not STM32 DfuSe recovery. Sources: [CDC](https://github.com/mbaliga/Android-IDE-core/blob/03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d/core-engine/src/main/java/dev/fonebrew/data/device/CdcUsbSerialLink.kt), [AVR flasher](https://github.com/mbaliga/Android-IDE-core/blob/03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d/core-engine/src/main/java/dev/fonebrew/data/device/UsbFlasher.kt), [DFU codec](https://github.com/mbaliga/Android-IDE-core/blob/03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d/core-engine/src/main/java/dev/fonebrew/domain/device/usb/DfuStatus.kt).

A source/doc search for `flipper`, `ufbt`, `qflipper` and `dfuse` across all 31 heads found only a conventions-document placeholder in 15 heads. Combined with review of the generic device/protocol code, no Flipper implementation was identified. This is a scoped audit result, not a claim that every possible synonym in repository history was exhaustively ruled out.

## Development branch: preserve the engines, complete the workflows

At `e1c6d1bc…`, the branch has **95 commits ahead / 11 behind main**, **90 unique non-merge patches** and **605 changed paths** since its merge base. Exact-head CI, emulator smoke, host core and desktop Linux runs passed. Those runs are useful evidence for their actual scope; they do not demonstrate physical ARM64 USB behavior or every native APK assembly path.

| Area | Real implementation | Remaining work |
|---|---|---|
| Git | Clean-room objects/packs/refs/index/worktree; clone/fetch/push; HTTP/SSH; merge, rename, text conflicts and resumable rebase; oracle tests. | `GitClient` is DI-created with no production UI caller. Pull still returns `NeedsMerge` for divergence. SSH defaults to `SshKeyProvider.NONE` and unpersisted trust. Wire project sessions, conflict UI, credentials, scoped files and required submodules. |
| Editor | Text/rope buffer, encoding/newline/grapheme handling, transactions/undo, search, lexing and diff models. | No UI use of the new engine was found. Existing CodeLens already edits via `BasicTextField`; upgrade that path rather than create a second editor. Connect Fylz saves, revisions, IME, dirty state and recovery. |
| Workspace | Multi-root/tree/ignore/fuzzy/search/document models and path guards. | Root restoration constructs local `File` providers directly; general `FileOperations` performs create/move/copy/delete/trash. Adapt to Fylz and keep only useful project semantics. |
| Terminal | Better parser/modes, wide glyphs, reflow/scrollback, key/paste/mouse encoders, process/session management and foreground-service infrastructure. | Renderer still reads `Cell.char` rather than full glyph/width. New input encoders lack UI consumers. History restoration is not proof of a surviving/reconnected process. |
| Docked layout | Screen/display models, layout codec, shortcuts and Android adapters. | `AppRoot` supplies composition locals but still renders existing shells. Actual panes/splitters/focus/display-launch actions remain unwired. |
| Agents and Loops | Real tool/session cores and user surfaces, Git-host operations, progress-related changes. | Connect actual shell/build/device tools to the same authority/provider/receipt path while retaining main's newer live progress. |
| Userland | A detailed design and standalone Android probe app. | No implemented Linux/PRoot provider in this line; probe data must feed a real capability registry and physical evidence. |

Source anchors at the pinned donor: [Git client](https://github.com/mbaliga/Android-IDE-core/blob/e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9/core-engine/src/main/java/dev/fonebrew/domain/gitcore/client/GitClient.kt), [Git transports](https://github.com/mbaliga/Android-IDE-core/blob/e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9/core-engine/src/main/java/dev/fonebrew/data/gitcore/GitTransports.kt), [DI](https://github.com/mbaliga/Android-IDE-core/blob/e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9/core-engine/src/main/java/dev/fonebrew/di/AppContainer.kt), [editor](https://github.com/mbaliga/Android-IDE-core/tree/e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9/core-engine/src/main/java/dev/fonebrew/domain/editor), [workspace](https://github.com/mbaliga/Android-IDE-core/tree/e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9/core-engine/src/main/java/dev/fonebrew/domain/workspace), [terminal renderer](https://github.com/mbaliga/Android-IDE-core/blob/e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9/core-engine/src/main/java/dev/fonebrew/ui/remote/TerminalView.kt), [AppRoot](https://github.com/mbaliga/Android-IDE-core/blob/e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9/core-engine/src/main/java/dev/fonebrew/ui/AppRoot.kt).

## Execution-fabric: real integration code with blockers

At `753bf5b0…`, PR21 has **55 unique commits**, **73 changed paths** and is **171 commits behind main**. Source still uses `dev.aarso`; the target application namespace is `dev.fonebrew`. Its native Kindle client job passes, but the Android build does not.

### Compilation failures confirmed in the actual job log

The failed [Android run 36165842318](https://github.com/mbaliga/Android-IDE-core/actions/runs/36165842318), job `108173255466`, identifies failures in:

- `TermuxRunCommandBridge`: shell `$out/$err/$status/$HOME/$tool/$version` in Kotlin raw strings are not escaped by a backslash and become unresolved Kotlin references.
- `WorkdeckProjectionSession`: nullable projection use.
- `WorkdeckProtocol`: member-extension callable reference for `writeUtf8`.
- `KindleSetupActivity`: unavailable `ACTION_TETHER_SETTINGS` reference.
- `WorkdeckControllerActivity`: Compose `weight` import, `orEmpty` and photo-picker request typing.
- Full-flavor `WorkdeckProjectionActivity`: activity-result registration and cascading references.
- `FylzOperationClient`: `Intent`/`addFlags` construction.

Fixing only shell escaping is insufficient. Both full and play Android paths must compile after namespace and API adaptation.

### Runtime and data integrity defects

| Seam | Confirmed source finding | Required correction |
|---|---|---|
| Actual Run UI | `TerminalFacet` calls the Termux bridge directly in HOME; coordinator/provider/browser harness are DI-constructed without a production execution path. | Wire project revision/cwd, authority, provider selection and durable receipts. |
| Capability probes | Compound probe's last optional Selenium import controls overall exit; many capabilities use only `command -v`; architecture and some USB/trust assumptions are hardcoded. | Independent usable-capability probes, actual host/ABI/version evidence, expiry and explicit remote policy. |
| Termux invocation | Literal nested `$PREFIX/bin/...` argv is not expanded; callback identity uses request-ID hashes; result store has insufficient aggregate/durability bounds. | Verified prefix normalization without `eval`, collision-resistant correlation and bounded durable journaling. |
| Termux result semantics | Internal `err == Activity.RESULT_OK (-1)` is **correct** per the upstream contract and distinct from the process exit code. | Preserve it and test both channels; do not “fix” success to zero. |
| Timeout/reconnect | Exceptions/timeouts can produce `FAILED_SAFE`/normal termination while the child may run; reconnect returns the original running handle; state is memory-only. | Unknown/observed termination states, durable command/source identity, current-state reconnect and accurate cancellation. |
| Logs/results | Output arrives after completion; environment/secrets are ignored; receipts omit artifacts and real source/architecture facts. | Live bounded output, explicit supported environment behavior, artifact finalization and evidence-aware receipts. |
| Workspace identity | Sanitized/truncated IDs alias; materialization removes the same deterministic directory; active-job leases are absent. | Per-run collision-resistant contained scratch and lease-aware cleanup. |
| Workspace bounds/export | Quotas trust source metadata, exports buffer whole files, symlink escape is possible, previous output is removed before successful replacement, external edits are not detected. | Bound streamed bytes/depth/output, validate containment, and delegate conflict-aware atomic finalization to Fylz. |
| Windows probe | It prints Wine availability before successful execution; pipeline status can hide failure. Translator existence becomes an x64 capability. | Fix the false positive; certify named workloads only. |
| AVF | Source correctly recognizes that a feature flag is not permission or a VM provider. | Keep VM execution unavailable until a legitimate public route is actually implemented and demonstrated. |

Dot/dot-dot workspace IDs also violate the intended root-containment invariant. Do not overstate this as a demonstrated arbitrary deletion exploit: the underlying `rm` may reject terminal dot components. The design still needs its own containment guarantee.

Sources at the pinned donor: [Termux bridge](https://github.com/mbaliga/Android-IDE-core/blob/753bf5b0700f765ea1fd6b83b991d5eb17d5a0e8/core-engine/src/main/java/dev/aarso/data/runtime/TermuxRunCommandBridge.kt), [result service](https://github.com/mbaliga/Android-IDE-core/blob/753bf5b0700f765ea1fd6b83b991d5eb17d5a0e8/core-engine/src/main/java/dev/aarso/data/runtime/TermuxResultService.kt), [provider](https://github.com/mbaliga/Android-IDE-core/blob/753bf5b0700f765ea1fd6b83b991d5eb17d5a0e8/core-engine/src/main/java/dev/aarso/domain/execution/TermuxExecutionProvider.kt), [mirror](https://github.com/mbaliga/Android-IDE-core/blob/753bf5b0700f765ea1fd6b83b991d5eb17d5a0e8/core-engine/src/main/java/dev/aarso/data/runtime/SafTermuxWorkspaceMirror.kt), [coordinator](https://github.com/mbaliga/Android-IDE-core/blob/753bf5b0700f765ea1fd6b83b991d5eb17d5a0e8/core-engine/src/main/java/dev/aarso/domain/runtime/LocalWorkspaceExecutionCoordinator.kt), [Windows probe](https://github.com/mbaliga/Android-IDE-core/blob/753bf5b0700f765ea1fd6b83b991d5eb17d5a0e8/core-engine/src/main/java/dev/aarso/data/runtime/TermuxWindowsCompatBridge.kt).

## Companion dependencies that are not optional plumbing

**Fylz PR18**, head `64f3fb8755a784add84d97d6d85514d881e56c9c`, defines an operation contract and signature permission, but the inspected tree/manifest lacks its executable operation receiver/service and status provider. Its handoff targets `dev.aarso`, while current Fonebrew uses `dev.fonebrew` and `dev.fonebrew.full`. Finish a versioned, flavor-aware endpoint on **PR19's transfer engine**, head `33296aa943543c8fbebd7ab09a373ec8e4d9fc70`; do not revert that engine or build a competing queue in Fonebrew. Missing endpoints, version mismatch, signatures, URI grants, cancellation, unknown state and idempotency need real two-app tests. Sources: [contract](https://github.com/mbaliga/Fyl-Manager/blob/64f3fb8755a784add84d97d6d85514d881e56c9c/app/src/main/java/io/github/mbaliga/fylz/integration/FylzOperationContract.kt), [manifest](https://github.com/mbaliga/Fyl-Manager/blob/64f3fb8755a784add84d97d6d85514d881e56c9c/app/src/main/AndroidManifest.xml), [handoff UI](https://github.com/mbaliga/Fyl-Manager/blob/64f3fb8755a784add84d97d6d85514d881e56c9c/app/src/main/java/io/github/mbaliga/fylz/ui/FylzV1App.kt), [PR19](https://github.com/mbaliga/Fyl-Manager/pull/19).

**Assay's execution contract**, head `fd9d6386f45820eb87e322fc482848d9021c8f65`, carries source/workspace/command and result evidence richer than PR21's simplified workload adapter. Its gate accepts structurally corresponding results for further verification; it does not prove the workload passed. Implement a versioned transport without dropping source, argv, hashes, provider or isolation requirements. Sources: [contract](https://github.com/mbaliga/Assay/blob/fd9d6386f45820eb87e322fc482848d9021c8f65/src/main/kotlin/dev/assay/FonebrewExecution.kt), [integration document](https://github.com/mbaliga/Assay/blob/fd9d6386f45820eb87e322fc482848d9021c8f65/docs/FONEBREW-EXECUTION.md).

## Exact-head CI evidence

These are previously executed GitHub runs reviewed during this audit, not Android builds run by the planning change.

| Head | Workflow/run | Observed result and meaning |
|---|---|---|
| Main `03eca8dc…` | [CI 46129539082](https://github.com/mbaliga/Android-IDE-core/actions/runs/46129539082) | Fails at recursive checkout: Hyle/Shared-Libraries URLs are `.git`, producing `transport 'file' not allowed`. JVM tests did not run. Do not loosen Git transport policy to bypass it. |
| Main `03eca8dc…` | [Desktop host 46129539005](https://github.com/mbaliga/Android-IDE-core/actions/runs/46129539005) | 2,195 tests, one failure: `ThemePackTest` cannot find bundled themes under the isolated host path. Repeated retries reproduce the assertion. |
| Development `e1c6d1bc…` | [CI 45899016037](https://github.com/mbaliga/Android-IDE-core/actions/runs/45899016037) | Passes its configured compile/JVM/license scope; do not infer every native assembly lane ran. |
| Development `e1c6d1bc…` | [Emulator 45899016019](https://github.com/mbaliga/Android-IDE-core/actions/runs/45899016019) | Passes the configured emulator-smoke scope; not physical ARM64 USB proof. |
| Development `e1c6d1bc…` | [Host 45899016070](https://github.com/mbaliga/Android-IDE-core/actions/runs/45899016070), [Linux 45899016003](https://github.com/mbaliga/Android-IDE-core/actions/runs/45899016003) | Passes these portability lanes. Development supplies useful fixture/build fixes. |
| PR21 `753bf5b0…` | [Android 36165842318](https://github.com/mbaliga/Android-IDE-core/actions/runs/36165842318) | Fails Kotlin compilation in the paths listed above. |
| PR21 `753bf5b0…` | [Kindle client 36165842306](https://github.com/mbaliga/Android-IDE-core/actions/runs/36165842306) | Native client scope passes; this is not Android or Kindle-hardware certification. |
| PR22 `92214e0a…` | [CI 43975539981](https://github.com/mbaliga/Android-IDE-core/actions/runs/43975539981), [Host 43975539934](https://github.com/mbaliga/Android-IDE-core/actions/runs/43975539934) | Passes these plan/portability branch lanes. |
| PR27 `14517e5e…` | [iOS 44147758698](https://github.com/mbaliga/Android-IDE-core/actions/runs/44147758698) | Overall failure; shared-JVM/Swift jobs passed, simulator job cancelled/no runner, signed/archive jobs skipped. Do not misreport this as a proven source compilation failure. |
| PR27 `14517e5e…` | [Ubuntu Touch 44147758776](https://github.com/mbaliga/Android-IDE-core/actions/runs/44147758776), [CI 44147758787](https://github.com/mbaliga/Android-IDE-core/actions/runs/44147758787), [Host 44147759048](https://github.com/mbaliga/Android-IDE-core/actions/runs/44147759048) | Passes their configured scopes; does not establish Android desktop-application compatibility. |

## Integration conflicts and preservation rules

A read-only `git merge-tree --write-tree` between the pinned main and development heads reports **12 content conflicts**:

| Conflict group | Files | Preserve |
|---|---|---|
| Native/process | `NativePty.kt`, `PtyShellSession.kt`, `LlamaCppEngine.kt`, `SdImageEngine.kt` | Current JNI/library names and lifecycle together with new terminal/session capabilities. |
| Loops/progress | `GraphRunner.kt`, `LoopRunDriver.kt`, `LoopRoom.kt` | Main's live run/step progress and development tool nodes. |
| Navigation/UI | `DevelopRoom.kt`, `RegularShell.kt`, `RegularShellPresenter.kt`, `RegularShellPresenterTest.kt` | Current user flow, model/navigation changes and meaningful regression coverage. |
| Documentation | `docs/STATE.md` | Actual integrated behavior and truthful evidence labels. |

Textual conflict resolution is insufficient: unwired APIs, file ownership, migrations and fixture mapping need semantic review. PR22/27 merge textually clean with main but remain optional port work. The Hyle-toggle branch conflicts in four screens plus the submodule; integrate only a reviewed component/pin change. PR26 widgets are already a development ancestor and need no second merge.

PR9 commit `d3e7b54` contains unique `DraftCodec`, `PartialReplyStore`, partial-reply recovery and derived outbox behavior absent from the inspected current phone implementation. Reuse behavior/tests selectively in `F06`. Old launch namespaces and workflows should not come with it. Artifact, store-listing, license-policy and historical documentation branches must not be treated as runtime implementation donors merely because they have an open PR.

## Checks actually performed and remaining limits

Performed during planning: remote-head/PR inventory; full-history graph and patch comparison; source/call-site searches; read-only merge simulation; exact-head CI and failing-log review; source inspection of Fylz/Assay seams; primary-platform research; and plan consistency review. The PR21 native `make -C kindle-client test` passed in a detached worktree. Isolated host-shell reproductions confirmed the optional-Selenium health coupling and Wine false-positive behavior.

Not performed: a fresh integrated Android build, native APK assembly, phone installation, real Termux/Fylz/Assay cross-app run, physical USB/Flipper/Kindle tests, or milestone acceptance. Those remain implementation gates. The plan contains no replacement-readiness percentage and no claim that a device test passed because a model/unit test exists.
