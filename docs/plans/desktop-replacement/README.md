# Fonebrew desktop replacement: implementation plan

> **A dated record.** Where this plan and the files beside it say `dev.aarso`, they mean the package some old
> branches still had when it was written. Fonebrew's own is `dev.fonebrew`, and nothing here brings the old one back.

**Planning snapshot: 28 November 2026. Status: audit complete; implementation not started by this change.**

Plan branch: `codex/desktop-replacement-plan`, based on main `03eca8dc632ef0b7c970fb3f6f5d2ea6e23a7a4d`.

## Engineering conclusion

Fonebrew has considerably more useful code than a main-only audit reveals. The development branch contains real Git, editor, terminal, workspace and layout engines. The execution-fabric branch contains real Android-to-Termux integration, runtime selection, workspace staging and Workdeck work. Main already has an Android native PTY. These are assets to reconcile and finish, not reasons to start another IDE from scratch.

**No audited branch demonstrates the complete desktop-replacement goal.** Main has reproducible checkout and host-test failures at the reviewed head. Execution-fabric fails Android compilation. Several substantial engines have no production callers. No Flipper-specific implementation was found across the 31 audited branch heads. A shell, a transport codec, a provider interface, or a successful host test does not complete a phone-to-device workflow. The evidence and exact pins are in [BRANCH_AUDIT.md](BRANCH_AUDIT.md) and [SOURCES.md](SOURCES.md).

The plan therefore starts with consolidation and truthful runtime behavior, delivers a useful Flipper development loop, then closes the harder local-build, hardware-recovery and desktop-workflow gaps. There is no defensible percentage-complete estimate at this point.

## The four milestones

| Milestone | Exact meaning | Required outcome | Closure gate |
|---|---|---|---|
| **M1 — Desktop independence** | The phone is the only owned computer needed for the declared workflows. Explicitly selected disposable cloud jobs are allowed. | Set up, edit, resolve Git conflicts, build/test, retrieve artifacts, maintain Fonebrew, deploy Flipper apps, update firmware and perform supported recovery without reaching for a desktop. | `I12`, including `I11` normal operation and `H10` recovery |
| **M2 — Local execution parity** | The declared build/run/test workflows execute on the phone; after provisioning and caching their declared dependencies, the local acceptance run works offline. | Python, JS/TS/web, C/C++, Rust, Android reference and Fonebrew self-build, Flipper app and full-firmware build, language/debug tooling and browser execution. | `L17` |
| **M3 — Hardware parity** | Supported device operations have real Android transports, correct protocols and physical evidence. | Flipper serial/RPC, storage, application deployment, firmware update and DFU recovery; one Wi-Fi Developer Board and debug-probe route; named AVR, ESP and UF2 reference boards. | `H15` |
| **M4 — Desktop software/workflow parity** | A finite catalogue of useful workflows works through native Android interfaces, a certified local runtime/GUI route, or an explicitly remote software session. Execution location remains visible. | IDE/Git/debug, web/data/API, document/media/science, one Linux GUI workflow, an explicitly selected remote application reference, keyboard/display continuity and repeatable automation. | `S11` |

M1 can pass while M2 remains partial. M4 may contain explicitly remote rows; those rows provide no evidence for M2. Routine Flipper deployment can pass before DFU recovery is complete, but that only closes `I11`, not all of M1. Universal Windows/macOS binary compatibility, arbitrary USB drivers and every desktop application are outside the claim.

The reference matrix is fixed in [VALIDATION.md](VALIDATION.md). A failed feasibility spike leaves its required row blocked; it must not be replaced with an easier demonstration and silently marked complete.

## Read and execute the plan

| File | Purpose |
|---|---|
| [CODEX_BRIEF.md](CODEX_BRIEF.md) | Direct handoff instructions and first execution steps |
| [BRANCH_AUDIT.md](BRANCH_AUDIT.md) | All 31 branches, donor choices, defects and integration conflicts |
| [branch-inventory.json](branch-inventory.json) | Full head SHAs, ancestry, patch counts, PR associations and branch dispositions |
| [TASKS.md](TASKS.md) | 67 work packages, each with dependencies, target seams, implementation, tests and completion conditions |
| [tasks.json](tasks.json) | Machine-readable version of the same 67 packages |
| [VALIDATION.md](VALIDATION.md) | Mandatory workflows, automated/device gates and evidence rules |
| [PROGRESS.md](PROGRESS.md) | Initial implementation ledger and how to continue across sessions |
| [SOURCES.md](SOURCES.md) | Source pins, exact-head CI, companion contracts and primary platform references |

## Architecture decisions

### Preserve the three-product boundary

| Owner | Responsibilities |
|---|---|
| **Fylz** | Canonical user files, providers and navigation; general file mutations; transfers; archives; durable artifacts; backups; evidence-file storage/export. It issues scoped workspace handles and leases. |
| **Fonebrew** | Editor/Git semantics; project sessions; runtime/toolchain provisioning; shell/process supervision; devices/protocols; deployment/recovery; execution authorization, orchestration and receipts; Workdeck. Private runtime scratch is leased derived state. |
| **Assay** | Independent assessment of execution/test evidence. Receipt transport and a structurally valid result are inputs to verification, not proof by themselves. |

Keep the development branch's indexing/search, document models and Git engine. Adapt their filesystem ports to Fylz-approved workspaces. Do not activate its direct general-purpose create/copy/delete/trash implementation as a second file manager. Editor buffer journals and Git's internal state may live within their scoped execution/workspace contracts; this does not grant arbitrary file authority.

```mermaid
flowchart TD
  UI["Editor, terminal and Loops"] --> Gate["Authority and execution coordinator"]
  Fylz["Fylz handles and workspace leases"] --> Gate
  Gate --> Local["Android and installed local providers"]
  Gate --> Remote["Explicit disposable remote provider"]
  Gate --> Device["Android device broker"]
  Local --> Results["Results and artifact handles"]
  Remote --> Results
  Device --> Results
  Results --> Fylz
  Results --> Assay["Assay assessment"]
```

The diagram describes the target integration, not current working behavior. One authority check must guard the actual side-effect boundary. A UI-held grant ID, an available command name, or an SSH-host configuration is not sufficient authorization or capability evidence.

### One execution contract and honest lifecycle

Reconcile existing `ExecutionProvider`, authority, receipt and PR21 runtime models rather than adding a third competing execution framework. The versioned request must bind operation ID, immutable source revision, workspace lease/revision, provider, executable/argv, bounded environment and secret references, required capabilities, isolation, expected artifacts and existing authorization. Results must identify the actual provider, exit/termination state, logs, artifacts, hashes and verification status.

Keep `cancel requested`, `termination observed`, `disconnected`, and `target state unknown` distinct. A missing callback or nonzero exit does not prove a process stopped without side effects. Workspace cleanup must respect live leases. Runtime capability evidence expires when the provider, tools, permission or device changes.

Default to the selected local route. Remote execution requires the existing explicit choice for that workload and a visible record of source/credentials sent. A saved SSH host is optional compatibility infrastructure, never a prerequisite for desktop independence. Do not replace a failed local run with a hidden upload.

### Native device access stays with the Android device owner

Fonebrew owns Android USB permission, interface claims and device-session locks. Flipper CLI, RPC, normal update, DFU recovery and SWD debugging are separate capabilities. A Termux/PRoot shell is not a USB grant. If an approved native library is used, it needs an actual Android-authorized transport/descriptor bridge; passing a descriptor number to another process does not transfer the descriptor.

Fylz can expose Flipper storage through the scoped device gateway and own the file operation/queue. Fonebrew owns the device session, protocol and deployment/recovery semantics. Avoid two independent apps fighting for the same interface. USB permission must be checked again after disconnect and mode re-enumeration. See the primary references in [SOURCES.md](SOURCES.md).

## Branch strategy

1. Begin with the pinned main plus this plan. Refresh remote refs and record any changes before implementation (`F00`). Keep the plan as the reviewable baseline and create `codex/desktop-replacement-implementation` for code, or a sequence of topic branches based on it.
2. Repair main's real checkout and host-fixture failures (`F01`). Reuse the development fixes. Preserve the existing desktop-lane history rule by keeping desktop-only and root changes in separate commits.
3. Integrate development `e1c6d1bc…` coherently (`F02`). Account for all 95 unique commits, including the 90 unique non-merge patches, and resolve the 12 audited conflicts. Preserve main's later native-library naming, migrations and live-run progress.
4. Port execution-fabric `753bf5b0…` by feature (`F03`). Its 55 unique commits are a donor set, not permission to replace current main with a 171-commit-old base. Fix the full compiler-error set and adapt `dev.aarso` source to `dev.fonebrew`, preserving intentional compatibility identifiers only where required.
5. Complete Fylz/Assay companion contracts through coordinated changes in their owning repositories. Preserve Fylz PR19's real transfer engine while finishing PR18's endpoint. This plan does not modify those repositories.
6. Do not merge artifact branches, replay already integrated features, or merge widgets twice. PR26 is already inside development; PR22 is already inside PR27. Native Fonebrew OS-port proofs are a separate workstream from running desktop workflows on Android.

Selective historical reuse remains useful: PR9's draft/partial-reply/outbox recovery has unique behavior worth adapting into current persistence (`F06`), while optional Hyle toggles must respect the shared component repository. The full branch-by-branch disposition is in the audit.

## Delivery order

Dependencies in `tasks.json` govern readiness; printed milestone order does not. Several M2 foundations and M3 device primitives are needed for M1.

| Delivery slice | Packages and purpose | Observable result |
|---|---|---|
| **A. A buildable integrated base** | `F00–F07`, then CI foundation `R01` | Clean recursive checkout, both flavors compile/test, host fixtures pass, one current namespace, preserved migrations, reviewed ownership boundaries. |
| **B. A real phone workspace and run path** | `I01–I06`, `L01–L05`, early `S03`, `H01–H04`, evidence harness `R02` as prerequisites permit | Open/edit/version a Fylz workspace, run in that workspace, inspect streaming output and honest cancellation, use a reliable USB console/RPC session. |
| **C. The first useful Flipper loop** | `I07–I08`, `H05–H06`, then `I11`; self-maintenance `I09` | Author → commit → approved cloud build → retrieve → validate → install `.fap` → launch/inspect, entirely driven from the phone. |
| **D. Independence and local execution** | `H07–H10` closes recovery and `I12`; `L06–L17` closes named local workflows | Supported recovery no longer needs a desktop. Local builds are certified separately, including Android and Flipper toolchain ports. |
| **E. Broader hardware and software** | `H11–H15`, `S01–S11`, `R03–R04`; preserve `I10` and selected display surfaces | Named board/debug support, useful desktop-style workflows, evidence-backed capabilities, and an honest final acceptance report. |

After the base is stable, parallel ownership can accelerate three tracks: project/Git/editor; runtime/toolchains; USB/Flipper. Keep authority contracts, Fylz integration and migrations under coordinated ownership so separate tracks do not create incompatible models. GUI and Windows experiments must not delay the first working Flipper loop.

## Decisions that require real feasibility results

| Decision | Experiment and stop condition |
|---|---|
| **Local Android/Fonebrew builds** | Prove JDK/Gradle/AGP/Kotlin, resource/DEX tools and required native toolchains on Android ARM64. Start with a small APK, then the real Fonebrew flavor. If a required executable has no supported host port, record the component and keep M2 partial; M1's explicit cloud lane remains useful. |
| **Local Flipper builds** | Pin official SDK/API and port the required uFBT/fbt host components. “ARM64 Linux” is not automatically “Android/Bionic.” A real `.fap` and complete firmware build, followed by device use, are required. |
| **Linux userland and GUI** | Use a supported installed provider and prove a selected application from open through saved/exported result and restart. PRoot does not create a different kernel or grant root/USB/VM isolation. |
| **Windows translation and AVF** | Fix misleading probes first. Keep these optional experiments until an actual supported workload or permitted VM runs. A feature flag, installed Wine, or translator filename is not a compatibility certificate. |
| **Recovery and hardware debug** | Validate exact model/firmware/probe combinations and independent failure paths. Normal serial/RPC access cannot be used as proof that DFU or SWD works. |

These are engineering risks, not reasons to stop all work. Continue independent packages when one row is blocked. Never lower Android platform requirements, invent privileged APIs, or mislabel a remote success to close a local gate.

## Completion rule

Every required workflow must have a user-facing production path, meaningful automated coverage, a physical-device result where applicable, a failure/recovery case, and evidence tied to the actual source/build/provider/device. Unsupported or unavailable hardware remains an explicit pending row. `R04` can publish a useful partial report, but only passing milestone matrices support a milestone-complete claim.

This branch supplies the implementation plan. It does not claim the runtime code was integrated, an APK was built here, or a physical Flipper passed any test.
