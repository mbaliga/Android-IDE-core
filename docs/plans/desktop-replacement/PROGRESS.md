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
