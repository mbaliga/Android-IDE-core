# Codex handoff: implement Fonebrew desktop replacement

## Goal

Continue the existing Fonebrew work in `mbaliga/Android-IDE-core` to achieve the four independently assessed milestones in [README.md](README.md): desktop independence, local execution parity, hardware parity and a finite desktop-workflow catalogue. The phone must not depend on another owned computer. Explicitly selected disposable cloud compute may satisfy M1; it cannot satisfy M2.

This is an implementation program with **67 dependency-linked work packages**, not a request to add more architecture-only scaffolding. Use [TASKS.md](TASKS.md) and [tasks.json](tasks.json) as the execution backlog, [VALIDATION.md](VALIDATION.md) as the acceptance contract and [PROGRESS.md](PROGRESS.md) as the handoff ledger. Finish production caller integration and evidence before declaring a feature usable.

## Start here

1. Read current root and relevant nested repository instructions, this brief, the plan, branch audit and progress ledger. Inspect the working tree; preserve unrelated user work.
2. Fetch remote heads and compare all original 31 names/SHAs against [branch-inventory.json](branch-inventory.json). Record new branches or moved heads without overwriting the original snapshot. Review material deltas before changing pinned donor choices.
3. Start a new implementation branch from `codex/desktop-replacement-plan`, named `codex/desktop-replacement-implementation` if unused. If implementation has already started, continue its recorded branch instead of creating a duplicate. Do not merge into main or rewrite source branches as a side effect of following this brief.
4. Run `F00`, then `F01`. The known main failures are malformed Hyle/Shared-Libraries submodule URLs and the isolated host `ThemePackTest` fixture path. Use substantive fixes from development. Do not enable local-file Git transport or disable tests.
5. Integrate development at `e1c6d1bc986daf8bbb5c18e673a2ce510fe7e8e9` (`F02`): 95 unique commits, 90 non-merge unique patches, 12 known content conflicts. Keep a per-commit imported/superseded/excluded ledger. Preserve main's newer native naming, migrations and live-run progress. Keep desktop-only and root edits in separate commits to respect the existing desktop history gate.
6. Port execution-fabric at `753bf5b0700f765ea1fd6b83b991d5eb17d5a0e8` (`F03`) in reviewed feature batches. Fix every compiler failure documented in the audit. Port source to `dev.fonebrew`; retain legacy names only where a documented wire/data migration needs them. Preserve the existing native PTY.
7. Complete ownership/authority/lifecycle foundations (`F04–F07`) before activating newly imported side effects. Then work the dependency graph toward the first useful `I11` Flipper loop. Independent work may proceed while a clearly identified hardware gate is pending.

## Binding boundaries

- **Fylz owns canonical files, general file operations, transfers, backups and durable artifacts.** Consume scoped handles and leases. Do not wire development's direct CRUD/trash layer as a second file manager or use broad filesystem permission to evade the boundary.
- **Fonebrew owns runtime/device/execution orchestration and editing/Git semantics.** Keep Android USB connection ownership and scoped device operations here; expose device storage to Fylz through a narrow gateway. Scratch materialization is per-run, contained, bounded, lease-aware and disposable only after safe lifecycle resolution.
- **Assay independently assesses evidence.** Carry the full existing source/command/result contract; a receipt or structural-validation pass is not independent proof of success.
- Continue Fylz PR18's contract on PR19's current transfer engine and Assay's execution-contract branch in coordinated companion changes. This plan branch itself only modifies IDE-core documentation. Do not recreate their services inside Fonebrew when a companion endpoint is missing.
- Secrets/authorization/execution remain controlled by the phone. Workdeck/external surfaces are clients. Remote execution is a visible explicit per-workload choice, never an automatic fallback from local failure.
- Retain shared Hyle/Shared-Libraries boundaries, current dependency policy and the clean-room Git engine. Do not copy shared components or introduce a disallowed linked dependency as a shortcut.

## Corrections that must survive implementation

Main already has a real local Android PTY. The broken `/bin/sh` one-shot execution provider is a different path; fix it without deleting the terminal. Development's Git/editor/layout engines are substantial but incompletely wired. CodeLens already edits. PR26 widgets are already in development; PR22 is already in PR27. Artifact branches and native OS proof shells are not Android desktop-runtime implementations.

PR21's Termux success `err == Activity.RESULT_OK (-1)` follows the upstream contract; keep it separate from process exit status. Fix Kotlin raw-string interpolation and literal nested `$PREFIX` handling without `eval`. Correct the Selenium-dependent overall health probe and Wine false positive. Timeout/nonzero exit cannot prove `FAILED_SAFE`, and callback timeout cannot authorize scratch deletion. Reconnect must return observed current state, not a cached initial RUNNING handle.

Correlate every hosted build with immutable source and a unique request, not the first recent run. Prove submodules for the self-build references. Avoid stale or mismatched artifacts. Tie installation to actual source/API/firmware compatibility and stable signing identity.

Android USB grants must be rechecked after disconnect/re-enumeration. CLI, RPC, normal update, DfuSe recovery, accessory flashing and SWD debugging each need their own implementation and physical gate. A generic CDC/STK500/DFU status class does not constitute Flipper support.

## How to finish a work package

For each ready task, inspect its named source seams and the real user caller, implement the minimum complete vertical behavior, and add meaningful tests for its concrete risks. Run the affected checks and the required broader gates at integration boundaries. Record exact commit/test IDs and pending device procedures in `PROGRESS.md`; keep `tasks.json` and `TASKS.md` synchronized when scope or dependencies change.

Use small reviewable commits. Preserve user state and signing continuity. No destructive migration, wholesale stale-branch replacement, disabled real test, fabricated verification or unsupported readiness percentage is acceptable. Do not mark work done because a stub, enum, probe or test-only implementation exists.

When hardware or a supported host toolchain is unavailable, finish other authorized work, record the blocked component and exact next procedure, and keep that acceptance row pending. Do not ask a generic “should I continue?” between routine packages. Device access or an intentionally destructive physical test may need the actual device session; no fabricated substitute can close that gate.

At the end of each implementation session, leave a coherent branch, verification results and the next ready tasks. Publish the final `R04` assessment even if partial, clearly separating passed, failed and pending milestones. Only passing mandatory matrices count as achieved milestones.
