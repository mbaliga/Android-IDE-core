# Codex work packages

Status: **planned**. These are implementation instructions, not claims that work was performed.

The machine-readable source of these packages is [tasks.json](tasks.json). Keep both in sync when changing scope or dependencies. Record execution results separately in [PROGRESS.md](PROGRESS.md). Each package should land as one or several small, reviewable commits; do not combine an entire milestone into one patch.

Paths refer to the reconciled `dev.fonebrew` codebase unless explicitly marked as PR #21 donor paths or companion-repository work. `(new)` marks a proposed target. Check paths after branch reconciliation. Dependency IDs, rather than document order, determine readiness.

| Workstream | Packages |
|---|---|
| Foundation and branch reconciliation | 8 |
| M1 — Desktop independence | 12 |
| M2 — Local execution parity | 17 |
| M3 — Hardware parity | 15 |
| M4 — Desktop software parity | 11 |
| Release and evidence | 4 |

## Dependency and completion rules

- Do not start a package whose prerequisites lack their required code/interface contract. A physical gate may remain pending while independent work proceeds.
- `device-gate` and `milestone-gate` tasks require the evidence described in VALIDATION.md. Implementing a test harness is not a passing device result.
- R04 is a reporting task: its dependencies require completed assessments, including honest fail/pending records. This allows publication of a partial report; it never changes a failed or pending milestone into a pass.
- P0/P1/P2 indicate sequencing priority, not optionality. Only tasks explicitly marked `optional-extension` are outside the required reference scope. Optional Kindle model certification is described separately in VALIDATION.md.
- A `compatibility-spike` must end in an actual supported implementation plus proof, or a precise blocked capability record. A failed feasibility experiment never turns a mandatory milestone row green.
- All command examples generated for a runtime must be validated as the intended shell/argv language; never treat JSON escaping as shell quoting.
- Before closing an implementation package, update its source and test evidence, run the relevant gates, and inspect the actual user entry point. Interfaces/tests without production callers stay partial.

## Foundation and branch reconciliation

### F00 — Freeze the implementation baseline and reconcile changed refs

**Priority:** P0 · **Kind:** integration · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** None

**Target seams:** `docs/plans/desktop-replacement/branch-inventory.json`; `docs/plans/desktop-replacement/BRANCH_AUDIT.md`.

**Implement:** Fetch every remote head and recheck all 31 audited refs, open PRs and exact-head CI. Record any movement since this snapshot. Create an implementation branch from the plan branch; preserve source branches and main. Use the pinned donor SHAs until a reviewed delta supersedes them. Record existing test failures separately from introduced failures.

**Validate:** Compare branch names and SHA sets, run git merge-base and git cherry, and inspect uncommitted changes before touching the checkout. Reproduce relevant failures or link their actual job logs.

**Done when:** A reproducible baseline names the working HEAD, donor SHAs, companion versions, failing gates and the next task. No production branch has been overwritten.

### F01 — Restore source checkout and the mapped desktop test fixtures

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F00

**Target seams:** `.gitmodules`; `.github/workflows/ci.yml`; `desktop/core-host/build.gradle.kts`; `core-engine/src/test/java/dev/fonebrew/domain/extension/ThemePackTest.kt`.

**Implement:** Restore the real Hyle and Shared-Libraries submodule URLs using the development branch fix, retaining reviewed pins. Repair ThemePackTest resource lookup or host mapping so it uses the real bundled themes in the isolated desktop lane. Do not enable arbitrary local file transport or suppress the test. Check the actual path before editing because tests may move during reconciliation. Keep desktop-lane changes and root-source changes in separate commits so the existing check_root_unchanged history invariant is satisfied; do not disable that gate to hide a mixed commit.

**Validate:** Clean recursive checkout resolves both composite builds. Run the exact JVM/license gate and desktop core-host tests with Android environment unset; ThemePackTest must execute against real theme fixtures. Verify both GitHub failure signatures disappear.

**Done when:** Checkout succeeds and the known main baseline failures have substantive fixes with passing evidence; retries or disabled assertions do not count.

### F02 — Reconcile the development branch while preserving main improvements

**Priority:** P0 · **Kind:** integration · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F01

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/remote/NativePty.kt`; `core-engine/src/main/java/dev/fonebrew/data/remote/PtyShellSession.kt`; `core-engine/src/main/java/dev/fonebrew/domain/loop/GraphRunner.kt`; `core-engine/src/main/java/dev/fonebrew/ui/develop/DevelopRoom.kt`; `core-engine/src/main/java/dev/fonebrew/ui/AppRoot.kt`; `docs/STATE.md`.

**Implement:** Integrate e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9 on a temporary integration branch, first reviewing its 95 unique commits in logical batches: build/migrations, Git, editor/workspace models, terminal, agents/Loops, layout, tests. Resolve the 12 audited content conflicts explicitly. Preserve main live-run progress, engine lifecycle and newest shared-library behavior alongside development fixes. Keep unused file-management implementations unavailable until F04. Record each donor commit as imported, superseded or deliberately excluded. The 95 count includes merge commits; the ledger must also distinguish the 90 unique non-merge patches. Integrate the already included PR #26 widgets only once.

**Validate:** Review the resulting diff against both parents; run both flavor JVM gates, host tests and development emulator-smoke workflow. Verify message-tree and Room upgrade regressions, live Loop progress and terminal lifecycle. Check no old dev.aarso app namespace reappears.

**Done when:** The integration ledger accounts for all 95 unique commits, all conflict resolutions are reviewed, and shared UI/runtime regressions are covered. A green donor run alone is insufficient.

### F03 — Port execution-fabric changes and fix its actual compilation failures

**Priority:** P0 · **Kind:** integration · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F02

**Target seams:** `core-engine/src/main/java/dev/aarso/data/runtime/`; `core-engine/src/main/java/dev/aarso/domain/runtime/`; `core-engine/src/main/java/dev/aarso/data/kindle/`; `core-engine/src/main/java/dev/aarso/data/workdeck/`; `core-engine/src/main/java/dev/aarso/ui/kindle/`; `core-engine/src/main/java/dev/aarso/ui/workdeck/`; `core-engine/src/full/java/dev/aarso/ui/workdeck/`.

**Implement:** Transplant the 55 PR #21 commits by feature after comparing overlapping changes, porting app code to dev.fonebrew while retaining intentional legacy reads and wire identifiers. Fix raw-string shell interpolation, nullable MediaProjection use, Workdeck writeUtf8 callable references, invalid tether-settings intent, Compose imports, PickVisualMedia request, activity-result registration and Fylz Intent flags. Keep main/development PTY UI; attach Termux as a provider beneath it. Do not add an entire second dev.aarso tree or blindly merge the 171-commit-old base.

**Validate:** Compile and test full and play, assemble the affected Android modules, and run Kindle-client CI. Regression fixtures assert correct generated shell text. All errors observed in run 36165842318 are individually resolved; preserving a successful native Kindle job does not replace the Android gate.

**Done when:** PR #21 features compile on the reconciled architecture, source ancestry is documented, and no obsolete parallel app/DI implementation survives.

### F04 — Enforce Fylz, Fonebrew and Assay ownership at the integration boundary

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F02, F03

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/workspace/`; `core-engine/src/main/java/dev/fonebrew/data/workspace/WorkspaceFileStore.kt`; `core-engine/src/main/java/dev/fonebrew/data/runtime/SafTermuxWorkspaceMirror.kt`; `core-engine/src/main/java/dev/fonebrew/data/kindle/FylzOperationClient.kt`; `contracts/kotlin/WorkspaceContracts.kt`.

**Implement:** Document and implement one capability boundary: Fylz owns file/provider navigation, file mutations, transfer queues, durable artifacts and backups; Fonebrew owns editing semantics, Git semantics, runtime scratch leases, devices and execution; Assay owns independent evidence validation. Reuse pure editor/search/Git models. Replace or quarantine development FileOperations/Trash/WorkspaceFileStore routes that would create a second file manager. Runtime-private POSIX mirrors are derived disposable state with explicit Fylz reconciliation, never a competing canonical workspace.

**Validate:** Architecture tests and call-site review prove user-file create/rename/delete/copy/export routes use the Fylz contract. Test grant revocation, provider absence, stale handles and external changes. Existing editor buffer recovery remains functional.

**Done when:** Each file or execution side effect has one owner and an explicit caller contract; no broad path or all-files-storage permission is used to work around the boundary.

### F05 — Unify execution authorization, dispatch and receipts

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F03, F04

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeBroker.kt`; `core-engine/src/main/java/dev/fonebrew/data/execution/RunSessionDriver.kt`; `core-engine/src/main/java/dev/fonebrew/domain/execution/RunAuthorityGate.kt`; `core-engine/src/main/java/dev/fonebrew/data/remote/LocalExec.kt`; `core-engine/src/main/java/dev/fonebrew/di/AppContainer.kt`; `contracts/kotlin/ExecutionContracts.kt`.

**Implement:** Adapt RuntimeBroker provider selection to the existing ExecutionProvider and authority contracts. Route Develop Run, Terminal tool commands, agent tools and Loop execution through one guarded launch path. Re-evaluate authority at the side-effect boundary; a caller-supplied grantId is not authorization. Preserve explicit interactive shell semantics and visible scope. Remove the direct Termux UI bypass. Persist canonical lifecycle and receipt IDs; bridge PR #21 run records to existing envelopes instead of inventing a third result model.

**Validate:** Attempt launches from every entry point with missing, expired, mismatched and revoked grants. Test a plan changed after approval, concurrent runs, opt-in remote routing, redacted secrets and one terminal receipt per run. A faked success callback must not become verified evidence.

**Done when:** One trace identifies user intent, approved source/workspace, actual provider, command, outputs and final evidence. No hidden cloud fallback or unguarded alternate launch path remains.

### F06 — Make migrations and recovery survive the branch consolidation

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F02, F03, F05

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/AppDatabase.kt`; `core-engine/src/main/java/dev/fonebrew/data/runtime/TermuxResultStore.kt`; `core-engine/src/main/java/dev/fonebrew/data/runtime/WorkspaceHandoffStore.kt`; `core-engine/src/main/java/dev/fonebrew/data/ReceiptStore.kt`; `core-engine/schemas/`.

**Implement:** Reconcile Room versions and exported schemas, runtime registry/results and terminal state without destructive migrations. Define persisted operation IDs, workspaces and provider leases. Recover interrupted executions as disconnected or unknown until observed again; never silently replay a flash, publish or command after restart. Preserve old action/namespace reads only where a documented migration requires them. Assess PR #9 commit d3e7b54 as a selective source for draft/partial-reply/outbox recovery; preserve useful behavior through current persistence models rather than reviving its old app tree.

**Validate:** Upgrade from released APK database versions and PR #21 fixtures; force process death during edit, build, transfer and deployment. Verify append-only message/receipt history and no duplicate external effects.

**Done when:** Users can upgrade and resume safely with accurate state, and failure recovery is independent of an open Compose screen.

### F07 — Define valid runtime and dependency distribution routes

**Priority:** P0 · **Kind:** integration · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F03

**Target seams:** `core-engine/build.gradle.kts`; `core-engine/src/full/AndroidManifest.xml`; `core-engine/src/main/AndroidManifest.xml`; `core-engine/src/main/java/dev/fonebrew/domain/language/ToolchainDeliveryLegality.kt`; `config/allowed-licenses.json`; `NOTICE`.

**Implement:** Inventory the actual licenses and packaging of every proposed runtime, parser, serial library, protobuf generator and GUI component against current repository policy. Use protocol specs/reference implementations without copying incompatible code. Keep full/play capabilities truthful. Sideloading does not remove Android W^X or app isolation. Prefer installed provider apps and approved packaged native tools; never solve execution by lowering targetSdk or claiming chmod makes downloaded binaries legal/runnable.

**Validate:** Both flavor manifests and dependency reports match the capability matrix. Missing or incompatible components fail closed with a useful supported setup route. Recheck current upstream distribution requirements before release.

**Done when:** Every shipped dependency and runtime route has a reviewed source/version/license/package entry; unsupported routes remain unavailable rather than being silently substituted.

## M1 — Desktop independence

### I01 — Complete the Fylz operation service and flavor-aware handoff

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core + Fyl-Manager · **Depends on:** F04, F06

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/kindle/FylzOperationClient.kt`; `core-engine/src/main/java/dev/fonebrew/data/runtime/WorkspaceHandoffStore.kt`; `Fyl-Manager: PR #18 contract and PR #19 transfer engine`.

**Implement:** Continue Fylz PR #18 on the current PR #19 engine. Add the missing operation receiver/service, query/cancel/status channel, version negotiation, idempotency IDs and explicit source/destination handles. Replace hardcoded dev.aarso targeting with a verified installed full/play partner; preserve supported legacy reads. Bind caller identity and the selected SAF grants. Choose and document same-signature IPC or explicit user-granted capability handoff so independently signed debug APKs do not silently fail.

**Validate:** Two-app instrumentation covers correctly signed partners, unrelated caller, incompatible version, both flavors, missing partner, revoked grants, restart, duplicate request and cancellation. An actual copy/backup job runs through the existing Fylz queue and is queried from Fonebrew.

**Done when:** A real two-app operation completes and returns a verified handle/receipt; contract declarations alone no longer masquerade as a working endpoint.

### I02 — Expose the existing Git engine through a Fylz-backed project session

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F02, I01

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/gitcore/client/GitClient.kt`; `core-engine/src/main/java/dev/fonebrew/data/gitcore/GitTransports.kt`; `core-engine/src/main/java/dev/fonebrew/data/gitcore/GitHostCredentialProvider.kt`; `core-engine/src/main/java/dev/fonebrew/di/AppContainer.kt`; `core-engine/src/main/java/dev/fonebrew/ui/develop/`.

**Implement:** Wire clone, status, stage, commit, fetch, branch and push into a project-session UI using development gitcore. Bind its FileSystemPort to approved Fylz-managed handles or a documented canonical workspace lease. Persist HTTPS credentials and SSH host-key trust with existing Keystore/host stores; replace SshKeyProvider.NONE only when keys are available. Keep REST browse/commit as an explicit separate mode. Detect unsupported Git extensions, submodules, LFS and repository format without losing data. Implement the pinned recursive submodule workflow needed by Fonebrew and firmware repositories, or expose a separately certified installed Git-provider path for it. Inspect .gitmodules URLs/protocols, pin every child commit and bind child credentials/grants; never enable arbitrary local file transport. Merely detecting and rejecting submodules does not satisfy the required self-build reference case.

**Validate:** Use an independent git CLI oracle and a disposable remote for object/pack/transport round trips. On the phone clone, edit, stage, commit, push, fetch and reopen; test rejected push, changed host key, symlink escapes, large packs and cancellation.

**Done when:** The GitClient has real UI callers and usable authenticated transports. A user can version a local project without another computer.

### I03 — Wire merge, rebase and conflict resolution into Git workflows

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** I02, I04

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/gitcore/client/GitClient.kt`; `core-engine/src/main/java/dev/fonebrew/domain/gitcore/merge/`; `core-engine/src/main/java/dev/fonebrew/domain/gitcore/textmerge/`; `core-engine/src/main/java/dev/fonebrew/ui/develop/`.

**Implement:** Connect the existing merge/rebase/ConflictSession engine to pull and explicit history operations. Replace the fast-forward-only NeedsMerge dead end with a reviewable conflict workflow. Present base/ours/theirs and edited result; support continue/skip where valid/abort with persisted progress. Keep binary, rename/delete and unsupported cases explicit. Do not rebuild the already implemented algorithms or introduce JGit as a shortcut.

**Validate:** Interop corpus covers clean merge, diverged pull, text conflict, rename/delete, binary conflict, dirty worktree, abort and process death. Verify resulting commits and content using an independent Git implementation.

**Done when:** A divergent remote change is resolved, tested and pushed entirely from the phone, with an intact abort path and no lost edits.

### I04 — Connect the editor core to real documents and review

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F02, I01

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/editor/`; `core-engine/src/main/java/dev/fonebrew/domain/workspace/DocumentBufferMachine.kt`; `core-engine/src/main/java/dev/fonebrew/domain/workspace/BufferReplay.kt`; `core-engine/src/main/java/dev/fonebrew/ui/codelens/`; `core-engine/src/main/java/dev/fonebrew/ui/develop/`.

**Implement:** Use development text-buffer/undo/find/lexer/diff models in the real editor. Connect open/save through Fylz handles and optimistic revision checks. Preserve per-hunk agent review, encoding, line endings and dirty state; integrate crash journals with authoritative document revision rather than keeping an independent raw-path file store. CodeLens already edits text; this task upgrades its engine and project workflow.

**Validate:** Edit UTF-8/UTF-16, CRLF, large files and combining characters; undo/redo, rename externally, revoke permission, fill storage and kill/relaunch. Assert no silent overwrite of external changes and recovered review state.

**Done when:** Human edits and agent proposals share one document buffer/review/save path with correct recovery and file ownership.

### I05 — Make execution a usable project workflow

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F05, F06, I01, L02, L03, L04, L05

**Target seams:** `core-engine/src/main/java/dev/fonebrew/ui/develop/TerminalFacet.kt`; `core-engine/src/main/java/dev/fonebrew/ui/develop/`; `core-engine/src/main/java/dev/fonebrew/domain/runtime/LocalWorkspaceExecutionCoordinator.kt`; `core-engine/src/main/java/dev/fonebrew/data/execution/RunSessionDriver.kt`.

**Implement:** Wire the currently dormant coordinator/provider to selected project and revision. Show local Android, Termux and authorized remote choices with installed capabilities and setup remedies. Run in the selected workspace rather than HOME. Expose streaming output, progress, cancel, reconnect and artifact handles consistently. Retain the interactive PTY rather than replacing it with a one-shot text form.

**Validate:** UI-to-provider instrumentation verifies working directory, arguments, environment, output, authorization, cancellation and persisted receipt. Switching screens or rotating does not lose the operation.

**Done when:** A project command can be started, inspected and resumed from the phone through the common execution path.

### I06 — Correlate CI runs to the exact user request and source

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F05, F06

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/builds/CiTrigger.kt`; `core-engine/src/main/java/dev/fonebrew/domain/execution/CiActionsExecutionProvider.kt`; `core-engine/src/main/java/dev/fonebrew/data/BuildsRepo.kt`; `core-engine/src/main/java/dev/fonebrew/domain/builds/`.

**Implement:** Replace firstOrNull run selection and fallback-to-latest with request correlation. Pass a nonce through workflow inputs/run-name or a returned manifest, match repository/workflow/ref/source SHA/actor/request, and handle eventual visibility without selecting an old build. Pin actual checkout SHA inside the workflow. Persist run ID, cancellation result and polling/reconnect state. Keep GitHub/Gitea capability differences explicit instead of assuming identical endpoints.

**Validate:** Fixtures and a disposable live workflow exercise simultaneous dispatches, stale successful runs, a moving branch, delayed run discovery, rate limits, cancellation, provider outage and process restart.

**Done when:** Every reported build result is demonstrably the requested revision; unresolved correlation stays unknown and cannot enable deployment.

### I07 — Add a pinned Flipper application and firmware build lane

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** I06, F07

**Target seams:** `.github/workflows/flipper-build.yml (new)`; `core-engine/src/main/java/dev/fonebrew/domain/builds/`; `fixtures/flipper/reference-app/ (new)`.

**Implement:** Build a small benign reference .fap with official uFBT on a supported disposable Linux runner. Add a separately selected full-firmware fbt recipe. Pin source commit, firmware/SDK/API target, toolchain, dependencies and action revisions. Emit machine-readable artifact manifest and test output. Cloud use remains an explicit choice per run; the runner receives only the selected source and approved credentials.

**Validate:** A clean runner builds the reference app and firmware; a broken source fails honestly. Verify manifest digests against emitted bytes and that different SDK/source selections produce correctly identified outputs.

**Done when:** Fonebrew can request a reproducible Flipper build and identify its exact .fap or update package independently of display filenames.

### I08 — Retrieve and validate arbitrary build artifacts through Fylz

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core + Fyl-Manager · **Depends on:** I01, I06, I07

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/BuildsRepo.kt`; `core-engine/src/main/java/dev/fonebrew/domain/builds/`; `Fyl-Manager: transfer queue and artifact provider`.

**Implement:** Extend the APK-oriented retrieval path to typed .fap, firmware/update package, ELF/debug symbols and logs. Delegate persistence/transfers to Fylz. Verify manifest, source/toolchain identity, size and SHA-256, then resolve deployment compatibility. Handle expired URLs, access denial, partial downloads and resumed work without publishing partial bytes. Keep publisher authenticity separate from a hash of an untrusted manifest.

**Validate:** Download interruption, truncation, malicious archive paths, mismatched hash, stale SDK, expired credential and duplicate artifact tests; actual CI artifact retrieval to an opaque Fylz handle.

**Done when:** A deployable artifact is complete, traceable and compatible, with partial or untrusted output clearly blocked.

### I09 — Complete phone-driven self-build, test and upgrade

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** I02, I06, I08, F06

**Target seams:** `.github/workflows/ci.yml`; `app/build.gradle.kts`; `watchbrew/build.gradle.kts`; `core-engine/src/full/java/dev/fonebrew/data/ApkInstaller.kt`; `core-engine/src/main/java/dev/fonebrew/data/BuildsRepo.kt`.

**Implement:** Provide a phone-triggered Android build/test/install route with explicit build flavor and stable signing identity. Build matching phone/watch pairs with the same application ID/signing key when WatchBrew is included. Preserve installed-data upgrades; never mint unrelated debug keys on every runner and label the result an upgrade. Separate assembling/testing, installing on the phone and public store publication as distinct operations.

**Validate:** From the phone trigger both flavor gates, retrieve the selected APK/pair, verify source and certificate, upgrade an existing installation without data loss and check pairing identity. Exercise failed build, wrong signature, user-cancelled install and rollback guidance.

**Done when:** Fonebrew can maintain its own Android development cycle using disposable compute and the phone as the only owned computer; store publication is not an implicit side effect.

### I10 — Preserve Kindle and Workdeck while sharing the new execution path

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core + Fyl-Manager · **Depends on:** F03, I01, F05, F06

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/kindle/`; `core-engine/src/main/java/dev/fonebrew/domain/kindle/`; `core-engine/src/main/java/dev/fonebrew/data/workdeck/`; `core-engine/src/main/java/dev/fonebrew/ui/workdeck/`; `kindle-client/`.

**Implement:** Route existing Kindle package staging, transfer and backup through the completed Fylz endpoint and provider receipts. Preserve profile/version eligibility, resumable provisioning and explicit projection consent. Maintain native Workdeck client builds and device pairing. Replace automatic recovery claims with observable device outcomes. Keep this work bounded to preserving the already requested integration; do not add a new exploitation or unsupported-device workflow.

**Validate:** Run native-client and protocol tests plus two-app transfer tests. On available Kindle hardware exercise resume, disconnect, wrong profile, projection stop and consent revocation. Unavailable hardware yields a named pending gate, not a simulated pass.

**Done when:** Branch consolidation does not strand existing Kindle users; the phone workflow shares infrastructure and produces honest device evidence.

### I11 — Demonstrate the normal Flipper development cycle

**Priority:** P0 · **Kind:** device-gate · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** I03, I05, I07, I08, H06

**Target seams:** `fixtures/flipper/reference-app/ (new)`; `docs/plans/desktop-replacement/VALIDATION.md`; `Assay: execution contract integration`.

**Implement:** Execute author/edit/review/commit, approved CI build, Fylz artifact retrieval, compatibility check, USB deployment, launch and diagnostics from the phone. Persist an evidence chain linking source, build and device observation. Name this the normal-operation gate, not complete recovery independence.

**Validate:** A user performs the entire cycle on the target phone and Flipper, then repeats after screen-off and app restart. An intentionally broken source or incompatible SDK stops before deployment.

**Done when:** The routine development cycle passes on real hardware with no owned desktop. M1 remains incomplete until I12 passes recovery and self-maintenance.

### I12 — Close the desktop-independence milestone

**Priority:** P1 · **Kind:** milestone-gate · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** I09, I11, H10, R02

**Target seams:** `docs/plans/desktop-replacement/VALIDATION.md`; `Assay: acceptance evidence`.

**Implement:** Run the complete M1 suite: fresh setup, Git conflict resolution, phone-driven build/test/install, Flipper application development, firmware update and supported DFU recovery. Reinstall/reconnect approved providers without a desktop. Include manual official companion-app handoff only where it really completes a declared workflow; no claimed pass may end with instructions to use qFlipper on a PC.

**Validate:** Record every step, versions, source/build hashes, prerequisites, network use, outputs and failure recovery on the physical phone/Flipper. Check independently that cloud jobs did not rely on an owned workstation.

**Done when:** All mandatory M1 rows pass. Cloud-backed steps are labeled remote; unsupported hardware recovery keeps M1 pending instead of being averaged away.

## M2 — Local execution parity

### L01 — Probe usable local capabilities instead of installed names

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F03, F07

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeProfileRegistry.kt`; `core-engine/src/main/java/dev/fonebrew/data/runtime/TermuxRunCommandBridge.kt`; `core-engine/src/main/java/dev/fonebrew/data/runtime/AndroidRuntimeHealth.kt`; `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeProbeReceipt.kt`.

**Implement:** Split the compound Termux probe into independent bounded checks. Missing Selenium must not mark a healthy shell unavailable. Record architecture, Android/API, libc/loader, package/provider versions, real executable probes, workspace access, free space and output callback health. Refresh stale receipts after provider upgrades. Availability is discovered; a manifest or command -v alone is not language-build proof.

**Validate:** Healthy shell with missing optional browser, partial tools, wrong ABI, denied permission, out-of-space and stale-version fixtures; real provider probe on the phone.

**Done when:** Each capability has its own present/usable/verified state and actionable reason, without a broad false-negative or false-positive provider label.

### L02 — Harden Termux invocation and result authentication

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F03, F05, F07

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/runtime/TermuxRunCommandBridge.kt`; `core-engine/src/main/java/dev/fonebrew/data/runtime/TermuxResultService.kt`; `core-engine/src/main/java/dev/fonebrew/data/runtime/TermuxResultStore.kt`; `core-engine/src/main/AndroidManifest.xml`.

**Implement:** Use the supported installed Termux RUN_COMMAND contract with package visibility, explicit target, permission and external-app opt-in. Separate executable and argv, working directory and environment; shell interpolation exists only for explicit shell commands. Correlate nonce/request/provider/workspace and callback identity, reject unsolicited or duplicate results and bind output handles narrowly. Avoid implicit executable copies into Fonebrew writable storage. Preserve the documented internal err == Activity.RESULT_OK (-1) success convention separately from process exit status. Resolve a verified runtime prefix before passing a nested executable as argv; a literal $PREFIX/bin/tool inside quoted arguments will not expand. Do not use eval. Replace requestId.hashCode-only PendingIntent identity with collision-resistant operation correlation and total journal quotas.

**Validate:** Argument quoting/property tests include spaces, newlines, dollar signs and metacharacters. Two-app tests cover missing provider, denied permission, spoofed/late/duplicate callbacks, large results, timeout and service restart.

**Done when:** A real supported Termux build executes the intended argv once and returns a correlated bounded result through the authorized provider path.

### L03 — Finish workspace materialization and conflict-aware write-back

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core + Fyl-Manager · **Depends on:** I01, L02

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/runtime/SafTermuxWorkspaceMirror.kt`; `core-engine/src/main/java/dev/fonebrew/domain/runtime/LocalWorkspaceExecutionCoordinator.kt`; `Fyl-Manager: workspace leases and operation service`.

**Implement:** Use Fylz to materialize a project revision into provider-private POSIX scratch with bounded streaming and a versioned manifest. Define file modes, symlinks, .git/large-file handling, quotas and cleanup. Collect changed output through explicit Fylz jobs with base-version comparisons. Handle external edits and incomplete writes atomically where the provider supports it; do not silently overwrite. Make read-only and editable leases distinct. Replace sanitized/truncated workspace IDs with per-run collision-resistant lease identities, validate canonical containment, reject dot/dot-dot roots and retain active-job leases. Never unconditionally remove another job's directory. Cleanup requires confirmed termination or explicit quarantine, not callback timeout or age alone. Count actual streamed bytes/depth, bound output too, keep failed-run diagnostics, and finalize replacements without deleting the prior file first.

**Validate:** Large and sparse files, symlink escape, revocation, collision, disk-full, concurrent Fylz edit, crash during write-back and provider deletion; check cold reopen and no stale mirror replacing newer source.

**Done when:** A build runs against the selected revision and its outputs return to the right canonical workspace with explicit conflicts and no duplicated file-manager logic.

### L04 — Replace the JVM-only local execution backend

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F05, F07

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/execution/LocalProcessExecutionProvider.kt`; `core-engine/src/main/java/dev/fonebrew/data/remote/LocalExec.kt`; `core-engine/src/main/java/dev/fonebrew/data/remote/PtyShellSession.kt`; `core-engine/src/main/cpp/pty_exec.cpp`.

**Implement:** Separate platform-independent supervision from launch adapters. Android uses approved installed/package-native executables or /system/bin/sh within its real UID; host JVM tests use an injected host launcher. Remove the hardcoded /bin/sh launch from the Android-selected provider. Reuse the existing native PTY for interactive sessions; keep one-shot and PTY output semantics explicit.

**Validate:** Host tests exercise injected launchers; Android instrumentation executes a harmless command and an approved packaged tool. Missing binaries fail before marking RUNNING. Full/play respect their capability restrictions.

**Done when:** Selecting local Android execution on a phone invokes a valid Android backend, while host tests no longer conceal a platform-path mismatch.

### L05 — Fix streaming, backpressure, cancellation and durable supervision

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** L02, L04, F06

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/execution/LocalProcessExecutionProvider.kt`; `core-engine/src/main/java/dev/fonebrew/data/runtime/TermuxResultStore.kt`; `core-engine/src/main/java/dev/fonebrew/data/remote/PtyShellSession.kt`; `core-engine/src/main/java/dev/fonebrew/data/remote/TerminalSessionHolder.kt`.

**Implement:** Drain stdout/stderr while the child runs to avoid a full-pipe deadlock. Bound memory and spool through approved output handles; do not read unbounded output and truncate only afterward. Support background/lifecycle persistence within Android service rules. Model cancellation request, confirmed termination and unknown separately; track process groups where supported. Do not mark descendants stopped because a parent signal was sent. Where the installed provider contract lacks streaming or cancellation, implement and document a supported supervisor/session or bounded file channel with a durable job token; returning an unsupported flag alone does not complete the required long-build supervision workflow. Fix Termux timeout/nonzero-exit receipts: neither proves FAILED_SAFE or NORMAL termination. A callback timeout leaves the target potentially running. Persist canonical request/source/environment digests and reconnect to the current state rather than returning the initial RUNNING handle. Honor declared environment/secret handles and record output hashes only after collection/finalization.

**Validate:** Commands producing more than pipe capacity, silent hangs, descendants holding stdout open, ignored termination, provider crash, app kill, bounded-log overflow and reconnect. Verify at most one terminal receipt and no lost final output.

**Done when:** Long builds remain observable and cancellable, and ambiguous termination is reported honestly without blocking the UI.

### L06 — Version and provision project toolchains reproducibly

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** L01, L02, L03, F07

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeProfileRegistry.kt`; `core-engine/src/main/java/dev/fonebrew/domain/language/`; `schemas/runtime/toolchain-lock.v1.json (new)`.

**Implement:** Add project-scoped toolchain lock records: provider, ABI/libc, tool/runtime versions, package sources, hashes, installation method, required space, offline cache and smoke test. Provision in provider-owned storage through supported package mechanisms with explicit download/install consent. Detect drift and repair or rollback a failed update. Distinguish downloaded dependencies from executable delivery and preserve full/play policy boundaries.

**Validate:** Version drift, incompatible loader, insufficient storage, failed install, interrupted download, poisoned manifest, offline cache miss and deterministic re-provisioning.

**Done when:** A project can restore the exact approved environment or explain precisely why it cannot; no generic desktop-parity badge is inferred.

### L07 — Validate a complete local Python workflow

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** L06, L05

**Target seams:** `fixtures/reference-projects/python/ (new)`; `core-engine/src/main/java/dev/fonebrew/domain/language/`.

**Implement:** Provide a pinned Python project with virtual environment, a pure-Python dependency, tests and a representative native-extension dependency. Integrate run/test output and artifact handoff. Measure startup, memory and cached/offline rebuilds; expose native-extension failures rather than silently routing remote.

**Validate:** From a clean supported provider install, build/test/run locally, then repeat with network disabled after provisioning; verify exact output and environment identity.

**Done when:** The declared Python workflow, including its tested dependency class, passes locally on the phone with reproducible evidence.

### L08 — Validate local JavaScript, TypeScript and web development

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** L06, L05

**Target seams:** `fixtures/reference-projects/typescript-web/ (new)`; `core-engine/src/main/java/dev/fonebrew/domain/language/`; `core-engine/src/main/java/dev/fonebrew/data/runtime/TermuxBrowserHarness.kt`.

**Implement:** Add locked Node/package-manager/TypeScript projects, deterministic dependency installation, unit tests and a local preview server. Bind preview to an approved local interface; authenticate any cross-app control channel. Define port conflicts, server stop and browser preview lifecycle. Native npm modules get explicit compatibility evidence.

**Validate:** Build/test/serve/edit/reload on phone; offline cached build; occupied port; failed native dependency; screen-off and cancellation; no unexpected external listening endpoint.

**Done when:** A complete web project runs locally with observable preview and tests; successful syntax highlighting is not counted as execution support.

### L09 — Validate local C/C++ and Rust toolchains

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** L06, L05

**Target seams:** `fixtures/reference-projects/native/ (new)`; `fixtures/reference-projects/rust/ (new)`; `core-engine/src/main/java/dev/fonebrew/domain/language/`.

**Implement:** Pin compiler/linker/build-system and Rust/cargo target pairs. Build representative multi-file projects and dependency tests, distinguishing Android host binaries from MCU cross-target outputs. Record sysroot, linker, native-library and executable-delivery limitations. Treat cross-architecture emulation as a separate capability.

**Validate:** Build, test and run real artifacts locally, inspect target identity, repeat offline with cache, and exercise linker failure and unsupported target. Compare program outputs to host oracle fixtures.

**Done when:** C/C++ and Rust reference projects each pass their own local build/test/run gate with the actual host ABI and supported target recorded.

### L10 — Establish an honest on-phone Android/Kotlin build lane

**Priority:** P1 · **Kind:** compatibility-spike · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** L06, L09, I09

**Target seams:** `fixtures/reference-projects/android/ (new)`; `core-engine/src/main/java/dev/fonebrew/domain/language/ToolchainDeliveryLegality.kt`; `scripts/`.

**Implement:** Run an explicit ARM64-Android toolchain spike for JDK/Gradle/AGP/Kotlin/aapt2/d8/R8 and applicable native NDK/CMake tools. A Linux ARM64 package or phone target ABI is not proof of host compatibility. First build/test/install a small reference APK; then attempt the Fonebrew flavor without weakening target SDK, 16 KB alignment or signing. If blocked, preserve M1 cloud support and keep this M2 row pending with a concrete missing component and supported porting path.

**Validate:** Record tool --version and real build/link/resource/package/sign/install results; verify a second offline build after provisioning, correct ABI/alignment and upgrade signature.

**Done when:** The local reference APK and the declared full Fonebrew flavor are both built/tested/installed on the phone, including their required native tools and stable upgrade signature. Reference-only success is a partial result; it does not close this mandatory M2 self-build row.

### L11 — Port and prove local uFBT for Flipper applications

**Priority:** P1 · **Kind:** compatibility-spike · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** L06, L09, H06

**Target seams:** `fixtures/flipper/reference-app/ (new)`; `core-engine/src/main/java/dev/fonebrew/domain/language/`; `core-engine/src/main/java/dev/fonebrew/domain/builds/`.

**Implement:** Validate official uFBT Python, SCons, SDK and ARM embedded GCC/binutils under a supported local provider. Determine actual host ABI/libc requirements; use a supported native package or separately verified Linux userland route. Pin the MCU target/API and build a real .fap. Preserve the USB-local deployment adapter rather than assuming Python can open /dev/ttyACM0 on Android.

**Validate:** Provision once, disconnect network, edit/build/test a .fap locally, verify artifact identity, deploy through H06 and run it. Compare behavior with the cloud-built reference; binary identity is required only for a deliberately reproducible recipe.

**Done when:** The same Flipper application development loop works without cloud computation or a desktop after provisioning. Unsupported toolchains remain a failed/pending gate.

### L12 — Prove a local full-firmware build

**Priority:** P1 · **Kind:** compatibility-spike · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** L11, H07

**Target seams:** `fixtures/flipper/firmware-build/ (new)`; `core-engine/src/main/java/dev/fonebrew/domain/builds/`; `core-engine/src/main/java/dev/fonebrew/domain/language/`.

**Implement:** Add a pinned full fbt firmware checkout with submodules/assets and validated package production. Separate host tools from MCU cross-compilation. Enforce storage/memory/thermal budgets, progress, cancellation and resumable cached rebuilds. Do not substitute a downloaded firmware package and call it locally compiled.

**Validate:** Build firmware from pinned source on the phone, record actual resource use, verify update package and run a controlled update on the reference Flipper. Repeat a cached build offline and compare the declared reproducibility properties.

**Done when:** Full-firmware compilation has its own passed phone evidence; an app-only uFBT pass cannot satisfy it.

### L13 — Add a bounded Linux-userland provider where it is needed

**Priority:** P2 · **Kind:** compatibility-spike · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** L06, F07

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeProfileRegistry.kt`; `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeBroker.kt`; `core-engine/src/main/java/dev/fonebrew/data/runtime/ (new provider adapter)`.

**Implement:** Use a supported Termux/PRoot route only for validated glibc/userland requirements. Pin image and packages, explicit mounts, quota, cleanup, signal handling and network policy. Report that this is not a security sandbox, full VM, root access, Docker daemon or USB passthrough. Keep AVF detection separate from the ability to create and run an accessible VM.

**Validate:** Run a declared glibc CLI fixture, test mount escape/permission rejection, process cleanup, cache repair, performance and lack of unsupported kernel features.

**Done when:** A concrete Linux-userland task works locally with measured constraints; tasks needing kernel capabilities are accurately unavailable or explicitly remote.

### L14 — Connect language servers and debugging transports

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** I04, I05, L06

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/language/`; `core-engine/src/main/java/dev/fonebrew/domain/editor/`; `core-engine/src/main/java/dev/fonebrew/domain/runtime/`; `core-engine/src/main/java/dev/fonebrew/ui/develop/`.

**Implement:** Implement a provider-backed LSP session for at least TypeScript/Python and C/Flipper, with versioned document sync, diagnostics, completion and restart. Add DAP or an explicit debugger transport where supported. Distinguish source editing, runtime logs and real breakpoint/step inspection. Bind workspace and process authority and retain source-to-build identity.

**Validate:** Open/edit/reopen a project, verify diagnostics/completion after changes, kill the server, recover, reject stale diagnostics and attach to a known test program for a real breakpoint/step/variable inspection.

**Done when:** Advertised language/debugging features have live protocol sessions and tested user actions, not just interface declarations.

### L15 — Wire local browser execution and capture to real projects

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** L08, L05

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/runtime/TermuxBrowserHarness.kt`; `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeBroker.kt`; `core-engine/src/main/java/dev/fonebrew/ui/develop/`.

**Implement:** Connect the dormant browser harness only after a successful independent browser probe. Select a pinned supported browser/driver, run an actual local-page test, stream results and place screenshots through Fylz. Keep browser setup optional to shell readiness. Bound navigation, downloaded files and external origins under the approved task.

**Validate:** Local test page loads, interacts and yields a verified screenshot/result; absent browser, incompatible driver, timeout, port conflict and shutdown produce accurate states.

**Done when:** Web testing is a real invoked workflow with bounded outputs; a constructed harness in DI is not recorded as shipped functionality.

### L16 — Enforce mobile resource budgets without changing execution location

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** L05, L06

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/runtime/AndroidRuntimeHealth.kt`; `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeBroker.kt`; `core-engine/src/main/java/dev/fonebrew/service/`; `core-engine/src/main/java/dev/fonebrew/ui/develop/`.

**Implement:** Set explicit storage, concurrency, output and memory envelopes per recipe; observe thermal/battery state and foreground-service lifecycle. Offer pause/cancel or a new explicitly approved remote run when locally impractical. Record measured durations and resource use. Do not hide a remote fallback behind an intelligent-routing label or promise desktop throughput.

**Validate:** Low storage, thermal throttling, battery saver, app backgrounding, simultaneous model inference/build and output-pressure tests on phone; confirm no remote request occurs without the selected consent.

**Done when:** Long local jobs fail or degrade predictably and their actual execution location stays visible.

### L17 — Close local execution parity for the named reference matrix

**Priority:** P1 · **Kind:** milestone-gate · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** L07, L08, L09, L10, L11, L12, L14, L15, L16, R02

**Target seams:** `docs/plans/desktop-replacement/VALIDATION.md`; `fixtures/reference-projects/ (new)`; `Assay: evidence import`.

**Implement:** Execute the mandatory Python, JS/TS/web, C/C++, Rust, Android/Kotlin, Flipper-app and Flipper-firmware workflows on the physical phone. After provisioning, disable networking for the declared offline steps. Publish per-toolchain status and the precise unsupported dependency classes. Local parity is bounded to this versioned matrix, not every desktop program.

**Validate:** Independent receipts cover real artifacts, test results, device runs and measured resources. Mocks, host-JVM results and cloud builds are rejected as local evidence.

**Done when:** Every mandatory local row passes on the declared phone/provider versions; any blocked row keeps M2 partial while M1 may remain complete.

## M3 — Hardware parity

### H01 — Make USB sessions lossless and lifecycle-safe

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F04, F05, F07

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/device/CdcUsbSerialLink.kt`; `core-engine/src/main/java/dev/fonebrew/data/device/UsbFlasher.kt`; `core-engine/src/main/java/dev/fonebrew/domain/device/broker/`; `core-engine/src/full/AndroidManifest.xml`.

**Implement:** Extract reusable Android USB discovery/permission/connection ownership from the AVR flasher. Check claimInterface and control-transfer return values. Buffer excess bytes between reads; current read(n) can discard the rest of a USB packet. Bound zero-progress writes, use monotonic deadlines, propagate cancellation and handle detach. Bind permission replies to the requested device/operation. Recheck permissions on every re-enumeration; grants end at disconnect. Separate supported transports from supported programming protocols.

**Validate:** Fake-transport tests for short/coalesced reads, excess bytes, partial/zero writes, timeout, failed claims and cancellation; Android hardware tests for permission denial, attach/detach, re-enumeration and app restart.

**Done when:** The transport preserves every byte, closes resources and reports accurate connection state without entering a programmer protocol simply because a device has CDC.

### H02 — Expose a generic USB serial console using the existing terminal

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** H01, S03

**Target seams:** `core-engine/src/main/java/dev/fonebrew/ui/develop/HardwareFacet.kt (new)`; `core-engine/src/main/java/dev/fonebrew/ui/remote/TerminalView.kt`; `core-engine/src/main/java/dev/fonebrew/domain/remote/term/`; `core-engine/src/main/java/dev/fonebrew/data/device/ (new serial-session adapter)`.

**Implement:** Add a USB serial ShellSession adapter with baud/line settings, local echo policy and explicit connection controls. Reuse the PTY/terminal presentation, not a second terminal renderer. Enforce one device lease so CLI, RPC and flashing cannot read the same stream concurrently. Do not apply Arduino reset/bootloader entry when opening a Flipper console.

**Validate:** Real Flipper help/device-info/log session, Unicode/line endings, disconnect during output, console-to-RPC mode change and another app holding the device. Capture bounded diagnostics through approved artifact handles.

**Done when:** A user can interact with Flipper CLI over the phone cable, close it cleanly and switch modes without data corruption.

### H03 — Identify Flipper and negotiate its capabilities

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** H01

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/device/DeviceSpec.kt`; `core-engine/src/main/java/dev/fonebrew/domain/device/broker/`; `fixtures/devices/flipper/ (new)`.

**Implement:** Add a Flipper device profile with descriptors, normal/bootloader modes, protocol/firmware/API identity and per-operation capability. Read stronger device evidence when available; VID/PID or product text alone is not high-confidence identity, especially shared STM32 DFU IDs. Model uncertain identity and a different device appearing after disconnect. Exclude raw serial identifiers from public evidence.

**Validate:** Known normal Flipper, supported DFU descriptors, generic STM32 board, wrong device, changed connection and unknown firmware fixtures; verify identity on reference hardware.

**Done when:** Only a sufficiently identified device receives a supported operation, and generic USB detection is never labeled Flipper flashing support.

### H04 — Implement the pinned Flipper protobuf RPC session

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** H01, H03, F07

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/device/flipper/rpc/ (new)`; `core-engine/src/main/java/dev/fonebrew/data/device/flipper/ (new)`; `fixtures/devices/flipper/rpc/ (new)`.

**Implement:** Pin upstream protobuf schema and compatible firmware versions. Implement CLI-to-RPC handshake, length-delimited protobuf framing, command IDs, command_status, has_next sequences, bounded payloads, timeouts and clean termination. Negotiate version/capabilities; preserve forward-compatible fields where possible. Keep transport serialization and mode arbitration independent of UI.

**Validate:** Golden protocol vectors and differential fixtures from upstream schema; fragmented varints, coalesced frames, malformed lengths, out-of-order IDs, continuation streams, status errors, dropped replies and reconnect. Physical ping/device-info round trip.

**Done when:** A real Flipper exchanges verified structured RPC responses with the phone and failed/unsupported requests remain distinguishable from success.

### H05 — Expose Flipper storage to Fylz through a device gateway

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core + Fyl-Manager · **Depends on:** H04, I01

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/device/flipper/ (new)`; `contracts/kotlin/DeviceContracts.kt`; `Fyl-Manager: device-provider adapter and transfer queue`.

**Implement:** Implement the authorized storage RPC endpoint in Fonebrew and expose opaque device-resource capabilities to Fylz. Fylz owns listing UI, transfer jobs, file mutations, backup/restore and saved artifacts; Fonebrew owns USB/RPC session, device locks and operation authorization. Define stat/list/read/write/rename/delete semantics, streaming limits, capability revocation, reconnect and partial-file cleanup. Negotiate optional backup/hash operations rather than assuming all firmware supports them.

**Validate:** Two-app copy/list/read/write/hash and backup round trips against a real Flipper plus interruption, full SD, path traversal, lock contention, stale handle and unsupported command tests.

**Done when:** Flipper data is managed through Fylz and can be consumed by Fonebrew workflows without a second storage browser or backup engine.

### H06 — Deploy, launch and inspect .fap applications

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** H05, I08

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/device/flipper/ (new)`; `core-engine/src/main/java/dev/fonebrew/ui/develop/HardwareFacet.kt (new)`; `fixtures/flipper/reference-app/ (new)`.

**Implement:** Validate device/firmware/API target and artifact integrity, stage the .fap through Fylz, verify the completed bytes and use application RPC to launch/stop/query errors. Preserve the prior artifact until the replacement is complete when the device supports the needed staging operations. Record process/app result and diagnostics; successful file transfer alone is not successful application execution.

**Validate:** Known app round trip; incompatible API/target, corrupt file, locked device, unsupported app RPC, interrupted staging, launch failure, stop/restart and reconnect. Verify no partial file is advertised as installed.

**Done when:** A built application runs on the connected Flipper and its observed result is attached to the source/build/deploy receipt chain.

### H07 — Implement normal firmware updates as a separate workflow

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** H05, I08, F06

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/device/flipper/update/ (new)`; `core-engine/src/main/java/dev/fonebrew/data/device/flipper/ (new)`; `core-engine/src/main/java/dev/fonebrew/domain/device/broker/FlashOperationDriver.kt`.

**Implement:** Validate and stage the supported firmware update package and manifest, including target, contents, hashes and storage preconditions. Use the upstream update RPC and structured errors; handle reboot, device re-enumeration, permission refresh and post-boot firmware query. Reuse the existing operation machine and real verifier. This workflow must not treat raw .dfu/.hex as an update package or overwrite option bytes opportunistically.

**Validate:** Known-good update, wrong target, missing stage, corrupted package, insufficient/missing SD, transfer interruption, reboot timeout and expected-version verification on the reference Flipper.

**Done when:** Firmware update completion requires the expected device to reconnect and report the expected installed state. An acknowledged transfer remains unverified.

### H08 — Validate DfuSe containers and supported recovery regions

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** H03, F07

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/device/usb/DfuStatus.kt`; `core-engine/src/main/java/dev/fonebrew/domain/device/flipper/dfu/ (new)`; `fixtures/devices/flipper/dfu/ (new)`.

**Implement:** Add a bounded DfuSe parser and recovery manifest: prefix/suffix, CRC, targets/alternate settings, elements, lengths, address bounds, overlaps and allowed memory regions. Pin supported Flipper bootloader/layout expectations using primary sources. Define which recovery route includes firmware only versus radio stack/FUS/option-byte handling; unsupported combinations are blocked before erase. Existing DfuStatus only models part of download state and is not a full recovery driver.

**Validate:** Independent known-good fixtures, malformed sizes, integer overflow, CRC failure, wrong target, overlapping/out-of-range elements and hostile archive/container tests; no live erase in parser tests.

**Done when:** Only a compatible, intact and explicitly bounded recovery plan can reach a destructive transport operation.

### H09 — Implement Android DFU/DfuSe transport and verification

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** H01, H08, F05, F06

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/device/flipper/dfu/ (new)`; `core-engine/src/main/java/dev/fonebrew/domain/device/flipper/dfu/ (new)`; `core-engine/src/main/java/dev/fonebrew/domain/device/broker/FlashOperationDriver.kt`.

**Implement:** Implement supported DFU control requests, alternate settings, erase/set-address/download, status polling and reported transfer-size handling with overall deadlines. Add upload/read-back where supported and clear/abort/leave behavior. Build a supported STM32WB55/Flipper recovery sequence; port required radio/FUS/option-byte operations only after their independent compatibility tests. Integrate real operation locking, preconditions and verification, not the AVR STK500 path. An approved native libusb route must receive an Android-granted descriptor; PRoot is not USB access.

**Validate:** Protocol replay with busy states, stalls, wrong status, failed erase/write/readback, cancellation before/after first destructive request and dropped USB. Physical known-good restore with a controlled reference unit.

**Done when:** The driver can restore and verify the supported image on a real Flipper, and any unsupported recovery subtype remains unavailable with a specific reason.

### H10 — Prove recovery after interruption and re-enumeration

**Priority:** P1 · **Kind:** device-gate · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** H07, H09, R02

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/device/broker/`; `docs/DEVICE_GATE_CHECKLIST.md`; `docs/plans/desktop-replacement/VALIDATION.md`.

**Implement:** Close the complete firmware→DFU→firmware lifecycle. Rediscover identity and permission after every disconnect, persist operation evidence and prevent automatic retries after uncertain writes. Correct the old checklist claim that permission persists across disconnects. Run the repository repeated-cycle requirement on a reference Flipper and controlled interruption tests at explicitly safe stages; flash-destructive testing needs the owner device session.

**Validate:** Twenty clean reference recovery cycles plus staged disconnect/reconnect/error cases, wrong-device rejection and post-boot function/version checks. Record exact firmware/bootloader/cable/phone versions and anomalies; no percentage substitutes for the gate.

**Done when:** Every supported recovery case ends verified or accurately failed/unknown, and the owner can recover the device without a PC. This is mandatory for complete M1 Flipper independence.

### H11 — Support the Flipper Wi-Fi Developer Board as its own device

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** H01, H03, L06

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/device/usb/`; `core-engine/src/main/java/dev/fonebrew/domain/device/recipe/DeviceRecipes.kt`; `core-engine/src/main/java/dev/fonebrew/data/device/`; `fixtures/devices/esp/ (new)`.

**Implement:** Select and document the actual supported Developer Board revision, USB transport and bootloader entry. Add the ESP programming protocol/tool adapter and needed tested serial-chip driver; SLIP framing alone does not implement esptool. Route a pinned official devboard firmware build/download through provenance and Fylz staging. Treat flashing the ESP accessory separately from STM32 Flipper firmware.

**Validate:** Identify/connect/flash/verify a reference Developer Board, including failed sync, wrong image, reconnect and interruption recovery. Vendor serial-driver claims require a separate physical reference each.

**Done when:** The declared Wi-Fi board can be maintained from the phone with a verified artifact and recovery path.

### H12 — Add real firmware debugging with one supported probe

**Priority:** P1 · **Kind:** compatibility-spike · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** H01, H06, L14, L11

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/device/ (new debug adapter)`; `core-engine/src/main/java/dev/fonebrew/domain/runtime/`; `core-engine/src/main/java/dev/fonebrew/ui/develop/ (debug surface)`; `fixtures/devices/debug/ (new)`.

**Implement:** Choose one supported SWD/debug-probe route from current official tooling and verify Android transport accessibility. Bind probe identity, ELF/symbols, firmware revision and debugger server lifecycle. Provide attach, breakpoint, step, inspect and detach. USB serial logs and Flipper USB-UART bridge behavior are separate capabilities, not substitutes for debugging.

**Validate:** Set a breakpoint in a matching reference firmware/app, step and inspect a known variable, detect symbol mismatch, disconnect the probe and reconnect without corrupting target state.

**Done when:** One named hardware/firmware/probe combination supports actual interactive debugging; other probes are explicitly unverified.

### H13 — Extend the same broker to reference MCU families

**Priority:** P2 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** H01, H09, H11

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/device/UsbFlasher.kt`; `core-engine/src/main/java/dev/fonebrew/domain/device/usb/Stk500.kt`; `core-engine/src/main/java/dev/fonebrew/domain/device/usb/Uf2Codec.kt`; `core-engine/src/main/java/dev/fonebrew/domain/device/usb/SlipFraming.kt`; `core-engine/src/main/java/dev/fonebrew/domain/device/broker/`.

**Implement:** Connect the existing AVR flasher to the common operation driver and actual read-back verifier; acknowledgments alone are insufficient. Add one complete UF2 path via Fylz removable-storage ownership and one ESP path; implement FTDI/CP210x/CH34x only with an actual supported driver and test target. Track transport, bootloader and board separately. A codec file or a CDC interface is not support for all boards in a family.

**Validate:** Per reference board: identify, wrong-board block, flash, read-back/functional verification, repeated cycles and interruption recovery. Retain all currently supported AVR behavior.

**Done when:** The hardware catalogue names tested operation/board/transport combinations and no broad generic support label hides an unimplemented driver.

### H14 — Define official companion-app interoperability and optional BLE

**Priority:** P2 · **Kind:** integration · **Scope:** optional-extension · **Owner:** Android-IDE-core · **Depends on:** H04, H05, F07

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/device/flipper/ (new)`; `core-engine/src/main/java/dev/fonebrew/ui/develop/HardwareFacet.kt (new)`; `docs/plans/desktop-replacement/VALIDATION.md`.

**Implement:** Provide an explicit supported handoff for routine operations the official Flipper mobile app already handles, using public intents/share paths only. Detect exclusive-session contention and explain which app owns the connection. If integrated BLE adds a concrete needed workflow, implement a separately tested transport with permission/pairing/version negotiation; otherwise keep it an explicitly deferred capability. Never count another app as Fonebrew code or as DFU recovery.

**Validate:** Companion installed/absent, canceled handoff, concurrent serial/BLE ownership, reconnect and artifact-sharing paths; BLE capability remains unavailable without its physical matrix.

**Done when:** Routine interoperability is honest and usable. USB-first milestone scope does not require inventing duplicate mobile features; optional BLE status is separately recorded.

### H15 — Close hardware parity for the declared reference fleet

**Priority:** P1 · **Kind:** milestone-gate · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** H10, H11, H12, H13, R02, H02

**Target seams:** `docs/DEVICE_GATE_CHECKLIST.md`; `docs/plans/desktop-replacement/VALIDATION.md`; `schemas/devices/`.

**Implement:** Run the complete versioned hardware matrix: Flipper CLI/RPC/app deployment/update/recovery/debug and one reference each for required supported accessory/MCU families. Record exact hardware, transport and firmware identity, Android flavor, cables/power and verification method. A device without hardware evidence remains unverified; list optional families separately from mandatory release targets.

**Validate:** Assay-importable evidence includes repeated success, failure injection, rejection-before-write and recovery. Review typed failed-safe/side-effects-possible/unknown outcomes against physical observations.

**Done when:** All mandatory M3 rows pass on real devices; no JVM fake, protocol ACK or driver filename can close a hardware gate.

## M4 — Desktop software parity

### S01 — Create an evidence-backed desktop workflow catalogue

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F05, F07, L01

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeProfileRegistry.kt`; `schemas/runtime/workflow-compatibility.v1.json (new)`; `core-engine/src/main/java/dev/fonebrew/ui/develop/ (capability catalogue)`.

**Implement:** Represent each workflow with native-Android, Termux, Linux-userland, browser or explicit remote execution, versions, file/peripheral needs, limitations and evidence. Treat qFlipper-equivalent operations as native device workflows, not an assertion that the Qt application runs. Keep unsupported Windows/macOS/kernel/GPU dependencies explicit. Distinguish porting Fonebrew to another OS from running/replacing desktop software on Android.

**Validate:** Catalogue cannot mark a workflow verified without all required install/open/work/save/export/reopen and recovery evidence. Exercise absent provider/version drift/offline mode and remote consent.

**Done when:** Users can see exactly which desktop job works, where it runs, and which dependencies remain; there is no universal desktop-app claim.

### S02 — Wire multi-pane layouts and an accessible command surface

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** I04, I05, F02

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/layout/`; `core-engine/src/main/java/dev/fonebrew/ui/layout/`; `core-engine/src/main/java/dev/fonebrew/ui/AppRoot.kt`; `core-engine/src/main/java/dev/fonebrew/ui/regular/RegularShell.kt`; `core-engine/src/main/java/dev/fonebrew/ui/spatial/SpatialRoot.kt`; `core-engine/src/main/java/dev/fonebrew/ui/develop/DevelopRoom.kt`.

**Implement:** Use development screen/pane models in actual editor/terminal/diagnostic panes. Add pointer, keyboard and focus routing, visible command affordances, resizable panes and persisted layouts; preserve Regular and spatial touch paths. Integrate useful PR #22 manifest/display changes after deduplicating the overlapping layout machine. Composition locals alone are not a docked UI.

**Validate:** Phone portrait/landscape, split screen, keyboard/mouse, external display attach/detach, density changes, IME, TalkBack and layout restoration. Check no action becomes gesture-only.

**Done when:** The same project is usable on the phone and an attached display without losing state or requiring a desktop computer.

### S03 — Finish terminal rendering and input integration

**Priority:** P0 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F02

**Target seams:** `core-engine/src/main/java/dev/fonebrew/ui/remote/TerminalView.kt`; `core-engine/src/main/java/dev/fonebrew/domain/remote/term/`; `core-engine/src/main/java/dev/fonebrew/ui/develop/TerminalFacet.kt`; `core-engine/src/main/java/dev/fonebrew/data/remote/PtyShellSession.kt`.

**Implement:** Wire development glyph/width cells, sendKey, paste and mouse APIs into the renderer and real input events. Replace single Cell.char assumptions with grapheme/wide-cell rendering, correct cursor/selection and resize behavior. Preserve bracketed paste, application cursor/keypad modes, Ctrl-C and copy/search. Clipboard, IME and hardware keyboard must agree.

**Validate:** Golden terminal recordings plus Android UI tests for combining accents, CJK, emoji, alternate screen, wrapping, pasted escapes, mouse reporting and TUI resize; run a real interactive program on phone.

**Done when:** The existing local and SSH terminal sessions correctly render and accept the reference input/output cases through one surface. Transport-neutral adapter tests pass; real USB-session acceptance is performed later by H02/H15, which depend on this terminal surface.

### S04 — Make local web, data and API workflows first-class

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** S01, L07, L08, I04, I05

**Target seams:** `core-engine/src/main/java/dev/fonebrew/ui/develop/`; `core-engine/src/main/java/dev/fonebrew/domain/runtime/`; `fixtures/reference-projects/ (new)`; `Fyl-Manager: import/export providers`.

**Implement:** Build useful saved recipes for a local web app/API, SQLite/data transformation and Python notebook/report flow. Reuse installed tools and local browser surfaces; do not introduce a server backend for Fonebrew itself. Input/output handles remain Fylz-owned. Include dependency failures, local server lifecycle and versioned environments.

**Validate:** Install/open/edit/run/debug/save/export/reopen reference workflows with known fixture outputs; repeat offline where declared and after process death.

**Done when:** These common desktop jobs are demonstrably complete from the phone and appear in the compatibility catalogue with accurate local/remote labels.

### S05 — Prove a selected Linux graphical application path

**Priority:** P2 · **Kind:** compatibility-spike · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** S01, L13, I01, S02

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/runtime/`; `core-engine/src/main/java/dev/fonebrew/ui/develop/ (GUI-session launch and status)`; `fixtures/reference-projects/gui/ (new)`.

**Implement:** Integrate an installed supported Termux:X11/userland route as a session provider; select one small real Linux GUI workflow. Define display socket ownership, lifecycle, authentication, clipboard policy, IME, audio if needed, resize and GPU fallback. File import/export uses Fylz leases; a VNC/X11 screen without persistence is not a workflow. No root, vendor-kernel replacement or background untrusted display server is assumed.

**Validate:** Install/open/edit/save/export/reopen the selected application on phone and external display; disconnect display, kill provider, recover unsaved work, and verify declared performance.

**Done when:** One named Linux GUI workflow passes with actual device evidence; this does not imply all Linux applications or hardware drivers work.

### S06 — Support explicit disposable remote software sessions

**Priority:** P2 · **Kind:** integration · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** S01, I01, F05, F06

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/execution/SshExecutionProvider.kt`; `core-engine/src/main/java/dev/fonebrew/domain/runtime/`; `core-engine/src/main/java/dev/fonebrew/ui/develop/ (remote-session provider)`; `Fyl-Manager: scoped remote transfers`.

**Implement:** Provide a provider-neutral connection/lifecycle contract for user-approved ephemeral remote graphical or CLI compute. Surface location, data transfer and cost-related provider information without hardcoded pricing. Prefer teardown/expiry and recoverable files over a new owned home server. Scope credentials and file movement, preserve source/artifact lineage, and never promote remote operation to a local capability.

**Validate:** Provision or connect an approved disposable session, perform one platform-dependent task, retrieve result through Fylz, reconnect after network loss and tear down. Expired leases and failed teardown are visible.

**Done when:** A platform-dependent workflow can be completed from the phone without an owned second computer and with explicit remote evidence.

### S07 — Keep Windows compatibility and AVF behind real feasibility gates

**Priority:** P2 · **Kind:** compatibility-spike · **Scope:** optional-extension · **Owner:** Android-IDE-core · **Depends on:** S01, F07, L13

**Target seams:** `core-engine/src/main/java/dev/fonebrew/data/runtime/TermuxWindowsCompatBridge.kt`; `core-engine/src/main/java/dev/fonebrew/data/runtime/AndroidVirtualizationProbe.kt`; `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeProfileRegistry.kt`.

**Implement:** Audit the existing Wine/Box/AVF probes as experiments. Verify actual executable architecture, dynamic loader, translation dependency and accessible VM creation API; AVF presence and wine --version are insufficient. Pick a small harmless program only if a supported route exists. Do not make this experiment a blocker for native phone development or generalize a single success to Windows/macOS compatibility. First remove the reproduced Wine false positive caused by printing availability before a failing version probe and masking its status through a pipeline. Translator presence cannot imply tested x64 execution. Keep remote fallback separately labeled.

**Validate:** Actual install/launch/input/file-save/export/reopen plus teardown and measured overhead, or a reproducible unsupported result identifying the missing public API/component. No hidden API or privilege workaround is accepted.

**Done when:** The catalogue has a measured experimental or unavailable entry; no pretend general-purpose VM or Windows support is shipped.

### S08 — Validate representative document, media and scientific workflows

**Priority:** P2 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** S01, L07, L09, I01, S04

**Target seams:** `fixtures/reference-projects/documents/ (new)`; `fixtures/reference-projects/media/ (new)`; `fixtures/reference-projects/scientific/ (new)`; `core-engine/src/main/java/dev/fonebrew/domain/runtime/`.

**Implement:** Choose small pinned CLI-based reference tasks: a document/report export, an image/audio/video transform and a numerical analysis with saved output. Add a parametric CAD export only after a compatible engine passes its own probe. Reuse existing applications/providers instead of building a new office suite or file manager. Avoid claiming GPU acceleration, codec coverage or proprietary application compatibility without evidence.

**Validate:** Known fixture input→expected output properties, successful save/export/reopen via Fylz, offline repeat after provisioning, failure handling and bounded resource use on phone.

**Done when:** Each declared category contains at least one complete evidence-backed workflow and clearly lists untested formats/features.

### S09 — Compose verified build/deploy workflows in Loops and agents

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F05, I11, L05, H07

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/loop/GraphRunner.kt`; `core-engine/src/main/java/dev/fonebrew/domain/loop/`; `core-engine/src/main/java/dev/fonebrew/data/AgentRepoRunner.kt`; `core-engine/src/main/java/dev/fonebrew/ui/loops/`.

**Implement:** Reuse development tool-capable Loops and agent runners while preserving main live progress. Define one bounded Flipper build→retrieve→validate→deploy→inspect recipe using typed artifact and device handles. Require authority at every side-effect boundary and explicit destructive confirmation. Persist idempotency and receipts; retry only safe stages and stop on unknown target state. Models may suggest actions but cannot invent capability or verification.

**Validate:** End-to-end fixture and physical flow with build failure, rejected approval, stale artifact, unplug, retry and process death. Ensure no duplicate flash/publish and all steps retain one evidence chain.

**Done when:** Automation executes the same proven primitives as manual UI and remains observable, interruptible and honest about uncertainty.

### S10 — Finish cross-surface accessibility and Workdeck continuity

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core; Hyle only if needed · **Depends on:** S02, S03, I10

**Target seams:** `core-engine/src/main/java/dev/fonebrew/ui/regular/`; `core-engine/src/main/java/dev/fonebrew/ui/spatial/`; `core-engine/src/main/java/dev/fonebrew/ui/develop/`; `core-engine/src/main/java/dev/fonebrew/ui/workdeck/`; `core-engine/src/main/java/dev/fonebrew/domain/layout/`; `Hyle-Design-System: shared components when needed`.

**Implement:** Provide keyboard-only operation, focus restoration, context-menu actions and TalkBack alternatives across all new workflows. Test phone-first use and external display/Kindle as secondary surfaces. Keep authority/secrets/execution on the phone; alternate displays are clients. Modify shared Hyle components in their owning repository only when required, with reviewed pins. The mandatory acceptance surfaces are the phone and the selected supported external-display configuration. Preserve Kindle/Workdeck code and protocol behavior; an unavailable optional Kindle model is a separately pending certification and does not prevent closing otherwise passed phone/display rows.

**Validate:** Complete representative editor, terminal, conflict and device flows with touch, keyboard/mouse and TalkBack. Attach/detach display or Workdeck mid-run and preserve task state.

**Done when:** The desktop replacement workflow remains usable without obscure gestures or a mandatory monitor, and secondary interfaces do not gain independent execution authority.

### S11 — Close desktop software parity for the versioned workflow catalogue

**Priority:** P1 · **Kind:** milestone-gate · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** S04, S05, S06, S08, S09, S10, R02, L14

**Target seams:** `docs/plans/desktop-replacement/VALIDATION.md`; `schemas/runtime/workflow-compatibility.v1.json (new)`; `Assay: workflow evidence`.

**Implement:** Run the declared IDE/Git/debug, web/data, document/media/scientific, Linux GUI and explicit remote fallback workflows from install through reopen/recovery. Record local-versus-remote classification. Experimental Windows/AVF and unrelated native Fonebrew ports remain separate and cannot inflate the milestone.

**Validate:** Each required workflow has reproducible input/output evidence and on-phone UI verification, plus a failure-recovery case. Report unsupported applications/features individually.

**Done when:** The published scope of M4 is true and repeatable. Universal Windows/macOS application compatibility is not promised or required.

## Release and evidence

### R01 — Establish continuous regression gates for the integrated product

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** F02, F03, F06, F07

**Target seams:** `.github/workflows/ci.yml`; `.github/workflows/emulator-smoke.yml`; `.github/workflows/desktop-host-core.yml`; `.github/workflows/desktop-linux.yml`; `.github/workflows/kindle-client.yml`.

**Implement:** Preserve development tests and add coverage for integrated provider/IPC flows, schema migrations and critical UI wiring. Run actual full/play compilation and relevant native assembly; keep host-core sources/fixtures correctly mapped. Test dependency/manifest rules and request correlation. Pin workflow dependencies and make test-result provenance downloadable from phone. Avoid tests that merely assert a filename or interface exists.

**Validate:** A known broken implementation fails the appropriate gate; clean changes pass exact-head CI. CI records flavor, source SHA, artifacts and actual tests, with skipped device checks clearly separate.

**Done when:** Every code task has meaningful automated regression coverage and no blanket retry/continue-on-error hides compilation or test failures.

### R02 — Create the device-proof harness and explicit pending-test queue

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core + Fyl-Manager + Assay · **Depends on:** F05, I01, R01, H01

**Target seams:** `docs/DEVICE_GATE_CHECKLIST.md`; `docs/plans/desktop-replacement/VALIDATION.md`; `Assay: feat/execution-contract`; `core-engine/src/main/java/dev/fonebrew/data/ReceiptStore.kt`.

**Implement:** Implement versioned evidence export/import with Assay using the existing contract branch. Include source/build/provider/toolchain/device identity class, command/test, actual result, artifact digest, timestamps and verification method; keep secrets and raw personal serials out of public reports. Distinguish static/code, host tests, Android emulator, phone test and physical-peripheral test. Queue unavailable hardware cases without blocking unrelated code work.

**Validate:** Reject forged/mismatched/incomplete receipts, altered artifact digests and simulated physical-device claims. Import one real phone execution and one real peripheral result. Fylz owns evidence files and their export.

**Done when:** Milestone gates can be independently assessed, and blocked hardware validation is explicit rather than buried in a general disclaimer.

### R03 — Tie advertised capabilities to evidence and update recovery docs

**Priority:** P1 · **Kind:** implementation · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** R02, S01, I11

**Target seams:** `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeProfileRegistry.kt`; `core-engine/src/main/java/dev/fonebrew/ui/develop/`; `README.md`; `docs/STATE.md`; `HANDOFF_STATE.md`; `docs/DEVICE_GATE_CHECKLIST.md`.

**Implement:** Replace stale percentages, outdated module paths and shipping labels with the versioned capability/evidence matrix. Distinguish code present, wired, automated-tested, device-verified and unsupported. Add phone-first setup/recovery guidance and specific actionable diagnostics. Refresh evidence after tool/provider/firmware upgrades. Do not label all device work owner-verified when CI only ran JVM fixtures.

**Validate:** Every advertised workflow resolves to current passing evidence; missing/stale evidence downgrades its label. Walk all setup/error paths from the phone with a fresh installation.

**Done when:** Product copy and docs state exactly what works on which supported configuration and how to recover.

### R04 — Publish the four-milestone acceptance report

**Priority:** P1 · **Kind:** milestone-gate · **Scope:** required-reference-scope · **Owner:** Android-IDE-core · **Depends on:** I12, L17, H15, S11, R03

**Target seams:** `docs/plans/desktop-replacement/PROGRESS.md`; `docs/plans/desktop-replacement/VALIDATION.md`; `Assay: final evidence bundle`.

**Implement:** Report each milestone independently with its exact reference scope, passing/failing/pending rows, commit/build IDs and known limitations. Preserve a reproducible setup and rollback path. List optional experiments separately. If hardware is unavailable, finish other authorized implementation work and leave precise outstanding procedures rather than falsely closing the milestone.

**Validate:** Independent review follows every requirement to task, test and evidence; reproduce the phone-only developer journey and at least one failure/recovery path per mandatory family.

**Done when:** All four milestones are either demonstrated against their declared matrices or explicitly partial with concrete unresolved gates. No unsupported percentage or universal parity claim appears.
