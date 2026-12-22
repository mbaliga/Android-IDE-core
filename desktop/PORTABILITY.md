# desktop/PORTABILITY.md

> **GROUNDWORK for IOS-1 — NOT a migration.** This file is a *static inventory* of JVM-only API usage
> in the sources the desktop host lane (LX-1) maps. Nothing here migrates, replaces or rewrites any
> code; no `commonMain` source set, no `kotlinx-datetime`, no `kotlinx-serialization` exists in this
> repo because of it. It is the work list that `docs/PORTING_PLAN.md` step **IOS-1** (domain and
> contracts to `commonMain`: `org.json` → kotlinx-serialization, `java.time` → kotlinx-datetime, the
> `java.text` users → platform actuals, `WatchService` / `ProcessBuilder` out of the iOS source set)
> will consume. IOS-1 itself is gated (`OQ-2`, `OQ-38`, `P-LX seam green`) and is **not started**.

**Generated file — do not edit by hand.** Regenerate with `python3 -I desktop/scripts/portability_inventory.py --write`;
`--check` fails if this file is stale. The output is deterministic (sorted, no clock, no absolute paths), so
the same sources always yield the same bytes.

## Scope

The same file set Gradle compiles in `desktop/core-host` (single source: `desktop/core-host/mapping.txt`):

| | files |
|---|--:|
| mapped **main** (`domain/` + `contracts/kotlin`) | 576 |
| mapped **test** (`domain/` tests) | 391 |

Roots: `core-engine/src/main/java/dev/fonebrew/domain`, `contracts/kotlin`, `core-engine/src/test/java/dev/fonebrew/domain`.

Not inventoried because the lane does not compile them (each carries a back-edge into `data/` or the
`shared-libraries` submodule; see `mapping.txt` for the witness line and reason):

- `core-engine/src/main/java/dev/fonebrew/domain/authority/AuditedAuthorityEngine.kt`
- `core-engine/src/main/java/dev/fonebrew/domain/execution/CiActionsExecutionProvider.kt`
- `core-engine/src/main/java/dev/fonebrew/domain/mode/GestureModeDefaults.kt`
- `core-engine/src/test/java/dev/fonebrew/domain/authority/AuditedAuthorityEngineTest.kt`
- `core-engine/src/test/java/dev/fonebrew/domain/execution/CiActionsExecutionProviderTest.kt`
- `core-engine/src/test/java/dev/fonebrew/domain/mode/GestureModeDefaultsTest.kt`
- `core-engine/src/test/java/dev/fonebrew/domain/loop/LoopTemplateCatalogTest.kt`

## How to read the numbers

Each cell is **`files / refs`**. *files* = mapped files that name the API at all. *refs* = CODE lines that
name it by package (an `import` line or a fully-qualified use) — or, for `WatchService` and
`ProcessBuilder`, a line naming the type. Comments, KDoc, string literals and backticked test names are
masked out first, so documentation that merely *mentions* `org.json` is not counted. **refs is not a
call-site count** (`JSONObject(...)` on a line with no `org.json` is invisible to a package scan); files are
the stable unit. `-` means zero.

## 1. Main sources (`domain/` + `contracts/kotlin`) — per package

| package | files | org.json | java.time | java.text | WatchService | ProcessBuilder | Base64 |
|---|--:|--:|--:|--:|--:|--:|--:|
| contracts | 16 | - | 15 / 15 | - | - | - | - |
| domain (root files) | 5 | - | - | - | - | - | - |
| domain/a11y | 1 | - | - | - | - | - | - |
| domain/agent | 14 | - | - | - | - | - | - |
| domain/ask | 1 | - | - | - | - | - | - |
| domain/audit | 2 | - | - | - | - | - | - |
| domain/authority | 4 | - | 1 / 1 | - | - | - | - |
| domain/backup | 2 | - | 1 / 4 | - | - | - | - |
| domain/benchmark | 9 | 2 / 3 | - | - | - | - | - |
| domain/bpmn | 2 | - | - | - | - | - | - |
| domain/bridge | 3 | 1 / 2 | - | - | - | - | - |
| domain/builds | 8 | 6 / 10 | 1 / 1 | - | - | - | - |
| domain/catalog | 7 | 1 / 2 | 1 / 2 | - | - | - | - |
| domain/choose | 1 | - | - | - | - | - | - |
| domain/cloud | 3 | 1 / 1 | - | - | - | - | - |
| domain/codelens | 1 | - | - | - | - | - | - |
| domain/contracts | 9 | 6 / 12 | 5 / 5 | - | - | - | - |
| domain/cost | 13 | 4 / 5 | 1 / 1 | - | - | - | - |
| domain/council | 9 | - | - | - | - | - | - |
| domain/curation | 12 | 1 / 2 | 1 / 1 | - | - | - | - |
| domain/device | 24 | - | 2 / 2 | - | - | - | - |
| domain/diff | 3 | - | - | - | - | - | - |
| domain/disclosure | 1 | - | - | - | - | - | - |
| domain/docs | 12 | 1 / 2 | 1 / 1 | - | - | - | - |
| domain/drift | 3 | - | - | - | - | - | - |
| domain/editor | 26 | - | - | - | - | - | - |
| domain/execution | 13 | - | 8 / 12 | - | - | 1 / 1 | - |
| domain/extension | 4 | 3 / 6 | - | - | - | - | - |
| domain/format | 2 | - | 1 / 4 | 1 / 4 | - | - | - |
| domain/gesture | 2 | - | - | - | - | - | - |
| domain/git | 10 | 7 / 10 | - | - | - | - | 1 / 2 |
| domain/gitcore | 62 | - | 1 / 1 | - | - | - | - |
| domain/guide | 1 | - | - | - | - | - | - |
| domain/ide | 4 | 1 / 1 | - | - | - | - | - |
| domain/image | 2 | - | - | - | - | - | - |
| domain/inspect | 3 | 1 / 2 | - | - | - | - | - |
| domain/instrument | 3 | - | - | - | - | - | - |
| domain/integrations | 4 | 2 / 3 | 3 / 3 | - | - | - | - |
| domain/kindle | 5 | 3 / 5 | 1 / 1 | - | - | - | - |
| domain/language | 8 | 2 / 4 | - | - | - | 1 / 1 | - |
| domain/layout | 8 | 2 / 3 | - | - | - | - | - |
| domain/ledger | 5 | - | 1 / 3 | - | - | - | - |
| domain/library | 5 | - | - | 1 / 1 | - | - | - |
| domain/loop | 47 | 5 / 11 | 5 / 10 | 2 / 2 | - | - | 1 / 4 |
| domain/markdown | 2 | - | - | - | - | - | - |
| domain/material | 1 | - | - | - | - | - | - |
| domain/mirror | 4 | 1 / 1 | - | - | - | - | - |
| domain/model | 3 | - | - | - | - | - | - |
| domain/net | 2 | - | - | - | - | - | - |
| domain/object3d | 5 | 3 / 4 | 1 / 1 | - | - | - | - |
| domain/organise | 1 | - | - | - | - | - | - |
| domain/pm | 2 | 1 / 2 | - | - | - | - | - |
| domain/privacy | 1 | - | - | - | - | - | - |
| domain/project | 12 | 1 / 1 | - | - | - | - | - |
| domain/prompt | 1 | - | - | - | - | - | - |
| domain/provenance | 2 | - | - | - | - | - | - |
| domain/record | 12 | 1 / 3 | 5 / 5 | - | - | - | - |
| domain/remote | 13 | - | - | - | - | - | 1 / 1 |
| domain/runtime | 9 | - | 2 / 3 | - | - | - | 2 / 5 |
| domain/scope | 5 | - | - | - | - | - | - |
| domain/search | 26 | - | 5 / 9 | 2 / 5 | - | - | - |
| domain/state | 1 | - | - | - | - | - | - |
| domain/sync | 5 | 2 / 2 | - | - | - | - | 1 / 2 |
| domain/tasks | 5 | - | - | - | - | - | - |
| domain/template | 1 | - | - | - | - | - | - |
| domain/terminal | 9 | - | - | - | - | - | - |
| domain/text | 1 | - | - | - | - | - | - |
| domain/thread | 18 | 3 / 5 | 6 / 8 | - | - | - | - |
| domain/tree | 11 | 2 / 4 | - | - | - | - | - |
| domain/video | 3 | 2 / 4 | - | - | - | - | 1 / 3 |
| domain/voice | 2 | - | - | - | - | - | - |
| domain/workdeck | 5 | - | - | - | - | - | - |
| domain/workspace | 35 | 2 / 4 | 4 / 4 | - | 2 / 21 | - | - |
| **total** | **576** | **67 / 114** | **72 / 97** | **6 / 12** | **2 / 21** | **2 / 2** | **7 / 17** |

## 2. Test sources (`domain/` tests) — per package

IOS-1 moves tests to `commonTest` "where they can"; this is what stands in the way, per package.

| package | files | org.json | java.time | java.text | WatchService | ProcessBuilder | Base64 |
|---|--:|--:|--:|--:|--:|--:|--:|
| domain/a11y | 1 | - | - | - | - | - | - |
| domain/agent | 10 | - | - | - | - | - | - |
| domain/ask | 1 | - | - | - | - | - | - |
| domain/audit | 2 | - | - | - | - | - | - |
| domain/authority | 2 | - | 1 / 1 | - | - | - | - |
| domain/backup | 2 | - | 1 / 2 | - | - | - | - |
| domain/benchmark | 5 | 1 / 2 | - | - | - | - | - |
| domain/bpmn | 1 | - | - | - | - | - | - |
| domain/bridge | 3 | 1 / 1 | - | - | - | - | - |
| domain/builds | 5 | 2 / 4 | 1 / 1 | - | - | - | - |
| domain/catalog | 5 | - | - | - | - | - | - |
| domain/choose | 1 | - | - | - | - | - | - |
| domain/cloud | 1 | - | - | - | - | - | - |
| domain/codelens | 1 | - | - | - | - | - | - |
| domain/contracts | 8 | 2 / 2 | 4 / 4 | - | - | - | - |
| domain/cost | 13 | - | 1 / 1 | - | - | - | - |
| domain/council | 9 | - | - | - | - | - | - |
| domain/curation | 10 | 1 / 2 | - | - | - | - | - |
| domain/device | 24 | - | 2 / 2 | - | - | - | - |
| domain/diff | 4 | - | - | - | - | - | - |
| domain/disclosure | 1 | - | - | - | - | - | - |
| domain/docs | 5 | - | - | - | - | - | - |
| domain/drift | 2 | - | - | - | - | - | - |
| domain/editor | 11 | - | - | - | - | - | - |
| domain/execution | 11 | - | 5 / 5 | - | - | - | - |
| domain/extension | 3 | - | - | - | - | - | - |
| domain/format | 2 | - | 1 / 2 | - | - | - | - |
| domain/gesture | 2 | - | - | - | - | - | - |
| domain/git | 6 | 4 / 4 | - | - | - | - | 1 / 2 |
| domain/gitcore | 27 | - | - | - | - | 7 / 11 | 2 / 4 |
| domain/guide | 1 | - | - | - | - | - | - |
| domain/ide | 4 | 1 / 1 | - | - | - | - | 1 / 2 |
| domain/inspect | 2 | 1 / 1 | - | - | - | - | - |
| domain/instrument | 2 | - | - | - | - | - | - |
| domain/integrations | 4 | 2 / 2 | 3 / 3 | - | - | - | - |
| domain/kindle | 3 | - | 1 / 1 | - | - | - | - |
| domain/language | 9 | 2 / 3 | - | - | - | 1 / 1 | - |
| domain/layout | 7 | 1 / 1 | - | - | - | - | - |
| domain/ledger | 3 | - | - | - | - | - | - |
| domain/library | 4 | - | - | - | - | - | - |
| domain/loop | 43 | 2 / 19 | 2 / 4 | - | - | - | - |
| domain/markdown | 2 | - | - | - | - | - | - |
| domain/material | 1 | - | - | - | - | - | - |
| domain/mirror | 2 | 1 / 1 | - | - | - | - | - |
| domain/model | 2 | - | - | - | - | - | - |
| domain/net | 2 | - | - | - | - | - | - |
| domain/object3d | 5 | 3 / 3 | 1 / 1 | - | - | - | - |
| domain/organise | 1 | - | - | - | - | - | - |
| domain/pm | 1 | 1 / 2 | - | - | - | - | - |
| domain/privacy | 1 | - | - | - | - | - | - |
| domain/project | 5 | - | - | - | - | - | - |
| domain/prompt | 1 | - | - | - | - | - | - |
| domain/provenance | 2 | - | - | - | - | - | - |
| domain/record | 4 | 1 / 2 | - | - | - | - | - |
| domain/remote | 14 | - | - | - | - | 1 / 1 | - |
| domain/runtime | 5 | - | 1 / 2 | - | - | 3 / 4 | - |
| domain/scope | 4 | - | 1 / 1 | - | - | - | - |
| domain/search | 22 | - | 5 / 6 | - | - | - | - |
| domain/state | 1 | - | - | - | - | - | - |
| domain/sync | 3 | - | - | - | - | - | - |
| domain/tasks | 3 | - | - | - | - | - | - |
| domain/template | 1 | - | - | - | - | - | - |
| domain/terminal | 8 | - | - | - | - | - | - |
| domain/text | 1 | - | - | - | - | - | - |
| domain/thread | 14 | 4 / 4 | 9 / 10 | - | - | - | - |
| domain/tree | 10 | - | - | - | - | - | - |
| domain/video | 1 | 1 / 1 | - | - | - | - | 1 / 2 |
| domain/voice | 2 | - | - | - | - | - | - |
| domain/workdeck | 1 | - | - | - | - | - | - |
| domain/workspace | 12 | - | 2 / 2 | - | 1 / 1 | 1 / 2 | - |
| **total** | **391** | **31 / 55** | **41 / 48** | **-** | **1 / 1** | **13 / 19** | **5 / 10** |

## 3. Work list: main files per API

These are the files IOS-1 has to touch for each API. (Expand a row.)

<details><summary><b>org.json</b> -- 67 files</summary>

| file | refs |
|---|--:|
| `core-engine/src/main/java/dev/fonebrew/domain/benchmark/BenchmarkJson.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/benchmark/BenchmarkTextExport.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/bridge/BridgeCodec.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/builds/BuildArtifactActions.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/builds/BuildArtifacts.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/builds/BuildsApi.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/builds/CiRunJournal.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/builds/CiTrigger.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/builds/SelfBuild.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/catalog/RemoteCatalog.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/cloud/KnownProvider.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/contracts/AuthorityCodec.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/contracts/EnvelopeCodec.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/contracts/ExecutionCodec.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/contracts/IntegrationsCodec.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/contracts/JsonInterop.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/contracts/WorkspaceCodec.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/cost/FreeTier.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/cost/MonthlyUse.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/cost/PricingBook.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/cost/ProviderUsage.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/curation/CompactionReceiptCodec.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/docs/Grounding.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/extension/ExtensionManifest.kt` | 3 |
| `core-engine/src/main/java/dev/fonebrew/domain/extension/ThemeFile.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/extension/ThemePack.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/git/GitActionsApi.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/git/GitBranchApi.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/git/GitContentsApi.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/git/GitLookupApi.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/git/GitPublishModels.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/git/GitPullRequestApi.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/git/GitTreeApi.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/ide/ScaffoldPublishApi.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/inspect/ProviderLogprobs.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/integrations/CsAppImportLane.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/integrations/SarifResults.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/kindle/KindleDeviceProfileCodec.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/kindle/ProvisioningManifest.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/kindle/WorkdeckClientManifest.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/language/LspClient.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/language/LspFraming.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/layout/LayoutPersistence.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/layout/Shortcuts.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/LoopCanon.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/LoopDraftShelf.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/LoopPackageCodec.kt` | 3 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/LoopSigning.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/RunProgressCodec.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/mirror/AarsoEventLog.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/object3d/CloudObject3dContracts.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/object3d/Object3dJob.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/object3d/ProceduralScene.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/pm/IssueBoardApi.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/project/ProjectPlace.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/record/RunJson.kt` | 3 |
| `core-engine/src/main/java/dev/fonebrew/domain/sync/LoopSync.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/sync/TreeArchive.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/thread/ThreadChains.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/thread/ThreadCodec.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/thread/ThreadGraphJson.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/tree/Attachments.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/tree/Sources.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/video/VideoApi.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/video/VideoJob.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/workspace/files/Trash.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/workspace/roots/WorkspaceCodec.kt` | 3 |

</details>

<details><summary><b>java.time</b> -- 72 files</summary>

| file | refs |
|---|--:|
| `contracts/kotlin/AuthorityContracts.kt` | 1 |
| `contracts/kotlin/CommonContracts.kt` | 1 |
| `contracts/kotlin/DeviceContracts.kt` | 1 |
| `contracts/kotlin/ExecutionContracts.kt` | 1 |
| `contracts/kotlin/IntegrationContracts.kt` | 1 |
| `contracts/kotlin/LoopActivationContracts.kt` | 1 |
| `contracts/kotlin/LoopAuthoringContracts.kt` | 1 |
| `contracts/kotlin/LoopCompatibilityContracts.kt` | 1 |
| `contracts/kotlin/LoopDefinitionContracts.kt` | 1 |
| `contracts/kotlin/LoopMarketplaceContracts.kt` | 1 |
| `contracts/kotlin/LoopPackageContracts.kt` | 1 |
| `contracts/kotlin/LoopResultAndLineageContracts.kt` | 1 |
| `contracts/kotlin/LoopRuntimeContracts.kt` | 1 |
| `contracts/kotlin/SearchContracts.kt` | 1 |
| `contracts/kotlin/WorkspaceContracts.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/authority/AuthorityEngine.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/backup/CopySchedule.kt` | 4 |
| `core-engine/src/main/java/dev/fonebrew/domain/builds/CiRunJournal.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/catalog/CatalogNews.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/contracts/AuthorityCodec.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/contracts/EnvelopeCodec.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/contracts/ExecutionCodec.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/contracts/IntegrationsCodec.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/contracts/WorkspaceCodec.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/cost/MonthlyUse.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/curation/CompactionReceiptCodec.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/device/broker/DeviceBroker.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/device/broker/FlashOperationDriver.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/docs/OfficeReaders.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/execution/GuardedLauncher.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/execution/LocalProcessExecutionProvider.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/execution/RunGrants.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/execution/RunOutcome.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/execution/RunRequestFactory.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/execution/RunSupervision.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/execution/SshExecutionProvider.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/execution/TermuxExecutionProvider.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/format/LocaleFormat.kt` | 4 |
| `core-engine/src/main/java/dev/fonebrew/domain/gitcore/FileSystemPort.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/integrations/AssayImportLane.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/integrations/CsAppImportLane.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/integrations/ImportReceiptBuilder.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/kindle/ProvisioningStateMachine.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/ledger/LedgerAggregations.kt` | 3 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/LoopImportPresenter.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/LoopInstallationDriver.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/LoopPackageCodec.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/LoopRunDriver.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/LoopSchedule.kt` | 6 |
| `core-engine/src/main/java/dev/fonebrew/domain/object3d/Object3dJob.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/record/RunRecordFile.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/record/RunRecordView.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/record/RunRecordWriter.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/record/sessions/ClaudeCodeSession.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/record/sessions/CodexSession.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeProbeReceipt.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/runtime/RuntimeProfileRegistry.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/search/WorkspaceSearchIndex.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/search/WorkspaceSearchProjector.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/search/query/FacetEvaluator.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/search/query/QueryParser.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/search/query/RelativeDate.kt` | 5 |
| `core-engine/src/main/java/dev/fonebrew/domain/thread/GraphWords.kt` | 3 |
| `core-engine/src/main/java/dev/fonebrew/domain/thread/ThreadCodec.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/thread/ThreadEvent.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/thread/ThreadGraph.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/thread/ThreadGraphJson.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/thread/ThreadGraphProjector.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/workspace/AgentEditJournalAdapter.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/workspace/LocalWorkspaceProvider.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/workspace/files/OpenDocuments.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/workspace/roots/LocalFileProvider.kt` | 1 |

</details>

<details><summary><b>java.text</b> -- 6 files</summary>

| file | refs |
|---|--:|
| `core-engine/src/main/java/dev/fonebrew/domain/format/LocaleFormat.kt` | 4 |
| `core-engine/src/main/java/dev/fonebrew/domain/library/ConversationFilters.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/LoopCanon.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/LoopPackageCodec.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/search/LexicalSearch.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/search/Segmenter.kt` | 4 |

</details>

<details><summary><b>WatchService</b> -- 2 files</summary>

| file | refs |
|---|--:|
| `core-engine/src/main/java/dev/fonebrew/domain/workspace/LocalWorkspaceProvider.kt` | 11 |
| `core-engine/src/main/java/dev/fonebrew/domain/workspace/tree/DirectoryWatcher.kt` | 10 |

</details>

<details><summary><b>ProcessBuilder</b> -- 2 files</summary>

| file | refs |
|---|--:|
| `core-engine/src/main/java/dev/fonebrew/domain/execution/LocalProcessExecutionProvider.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/language/ProcessLspTransport.kt` | 1 |

</details>

<details><summary><b>Base64 (java.util / android.util)</b> -- 7 files</summary>

| file | refs |
|---|--:|
| `core-engine/src/main/java/dev/fonebrew/domain/git/GitContentsApi.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/loop/LoopSigning.kt` | 4 |
| `core-engine/src/main/java/dev/fonebrew/domain/remote/term/VtParser.kt` | 1 |
| `core-engine/src/main/java/dev/fonebrew/domain/runtime/termux/TermuxJobs.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/runtime/termux/WorkspaceMirror.kt` | 3 |
| `core-engine/src/main/java/dev/fonebrew/domain/sync/TreeArchive.kt` | 2 |
| `core-engine/src/main/java/dev/fonebrew/domain/video/VideoApi.kt` | 3 |

</details>

## 4. Android-runtime references in mapped main code (any form, not just `import`)

The porting plan's section 2 says the domain tree has "no `android.*`/`androidx.*` import (grep)". That is
true of `import` lines and false of the code: a fully-qualified reference has no import line. This table
is what an `import`-grep cannot see. Every row is a place the file cannot compile on a plain JVM without a
stand-in, and a place iOS needs an `expect`/`actual`.

| file | references |
|---|---|
| `core-engine/src/main/java/dev/fonebrew/domain/search/Segmenter.kt` | 5 × `android.icu.text.BreakIterator`, `android.icu.text.BreakIterator.DONE`, `android.icu.text.BreakIterator.getWordInstance` |

The host lane compiles these files unchanged against `desktop/core-host/src/hostShim/kotlin/android/icu/text/BreakIterator.kt`,
a compile-time stand-in whose factory throws (the same outcome `android.jar`'s stub produces in the Android
unit-test lane), so `Segmenter.defaultSource` takes its `java.text` fallback branch, exactly as in the Android gate.

(The same scan over the mapped *test* sources finds: none.)

## 5. Every other platform-specific import (mechanical, main sources)

Imports whose package starts with `java.`, `javax.`, `android.`, `androidx.`, `org.w3c.`, `org.xml.`, `sun.` or
`com.sun.`, grouped by imported package, most-used first. Several of these are fine on iOS (Kotlin maps
some `java.util` types) and several are not (`java.util.concurrent`, `java.io`, `java.security`,
`javax.crypto`); deciding which is IOS-1's analysis, not this file's.

| imported package | files | import lines |
|---|--:|--:|
| `java.time` | 68 | 85 |
| `java.io` | 55 | 91 |
| `java.util` | 27 | 28 |
| `java.nio.file` | 15 | 56 |
| `java.util.zip` | 11 | 19 |
| `java.nio.charset` | 9 | 14 |
| `java.security` | 9 | 9 |
| `java.net` | 8 | 9 |
| `java.util.concurrent` | 7 | 8 |
| `java.nio` | 6 | 7 |
| `java.time.format` | 6 | 7 |
| `java.nio.file.attribute` | 5 | 5 |
| `java.text` | 5 | 6 |
| `java.util.concurrent.atomic` | 5 | 5 |
| `java.nio.file.StandardCopyOption` | 2 | 3 |
| `java.util.regex` | 2 | 5 |
| `javax.xml.parsers` | 2 | 2 |
| `org.xml.sax` | 2 | 3 |
| `org.xml.sax.helpers` | 2 | 2 |
| `java.math` | 1 | 2 |
| `java.time.temporal` | 1 | 1 |
| `javax.crypto` | 1 | 1 |
| `javax.crypto.spec` | 1 | 1 |
| `org.w3c.dom` | 1 | 1 |

## 6. Same table for mapped test sources

| imported package | files | import lines |
|---|--:|--:|
| `java.io` | 53 | 71 |
| `java.time` | 41 | 48 |
| `java.util` | 17 | 17 |
| `java.nio.file` | 14 | 17 |
| `java.util.concurrent` | 5 | 5 |
| `java.util.zip` | 4 | 7 |
| `java.net` | 3 | 7 |
| `java.security` | 3 | 3 |
| `java.nio.charset` | 2 | 2 |
| `java.nio.file.attribute` | 1 | 1 |
| `javax.net.ssl` | 1 | 1 |

## What this inventory cannot tell you

- **JVM-isms with no import**: `String.format`, `System.currentTimeMillis`, `Thread`, `@Synchronized`,
  `@Volatile`, `kotlin.jvm.*` annotations and `java.lang.*` types are implicit, so a package scan misses them.
  The only reliable finder is compiling the same sources as `commonMain` (IOS-1's first step).
- **Behavioural equivalence** of any replacement (`kotlinx-datetime` vs `java.time` zone rules,
  `kotlinx-serialization` vs `org.json` number/ordering/escaping): the golden canonicalization vectors
  (`schemas/loops/fixtures/canonicalization/`, `scripts/canon_reference.py`) must stay byte-identical, and
  nothing here has been tested against them on a non-JVM target.
- **iOS runtime behaviour**: nothing in this repo builds, links or runs on iOS. This file is not evidence of
  iOS feasibility.

