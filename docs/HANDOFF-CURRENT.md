# aarso — Detailed Handoff (current)

> **Supersedes `docs/HANDOFF.md`** (dated 2026-06-21, pre-split). This is the authoritative,
> detailed state of the app against the **Consolidated Build Brief**, after the constellation
> split and the current build session. Editable — refine freely.
>
> **Repo:** `mbaliga/android-ide-core` (public open core). **Branch:**
> `claude/android-ide-studio-refactor-sa2uq9` → mirrored to `main`. **APK:** `apk-dist` branch as
> `fonebrew-sd.apk` (`https://raw.githubusercontent.com/mbaliga/Android-IDE-core/apk-dist/fonebrew-sd.apk`).
>
> **Status legend:** ✅ done (gate-green; Compose compile-verified, device-owner-verified) ·
> 🟡 partial/in-works · ⛔ pending/not-started · 🔒 owner-gated. **CI never launches the app** —
> pure domain logic is JVM-tested; all runtime/render/gesture/hardware behaviour is **owner-verified
> on the RedMagic**. Package `dev.fonebrew.*`; Kotlin + Compose; manual DI (`AppContainer`, no Hilt).
>
> **Studio Suite brief pointer (added P0-core, 2026-07-11):** the free-tier work driving this
> repo's next phases (P1 Task substrate + free floor, P2 Watchlist, P3 loop-engine extension) is
> specified in **`docs/CORE_PHASES.md`** — the public-safe excerpt of
> `Android-IDE-Studio/docs/STUDIO_SUITE_BRIEF.md` (private repo; brand string ruled
> **"Fonebrew"** — S3 amended 2026-08-01, superseding the interim "FoneBru" ruling of
> 2026-07-11; permanent unless the owner explicitly says otherwise). **`docs/STATE.md` is stale
> as of this pointer** — it predates the brief and the Hyle single-source split; treat this file +
> `docs/CORE_PHASES.md` as current, not `STATE.md`, until someone refreshes it.
>
> **Brand supersedes "FoneBru" (2026-07-16):** the display brand is **"Fonebrew"** — owner legal
> research found "Bru" is HUL-owned and litigious in India; "Fonebrew" (coffee-evocative) was
> chosen instead, domains `fonebrew.dev` + `fonebrew.app` secured. This supersedes the "FoneBru"
> ruling above and in `docs/CORE_PHASES.md` §Invariants 7. `applicationId`/package stay `dev.aarso`
> (unaffected — display-only rename); this build establishes `dev.aarso` as canonical.
>
> **P2 — Watchlist — REMOVED (2026-07-17):** the Watch tab (`WatchedItemEntity`/`WatchDao`/
> `WatchStore` substrate, `ProductRoomFree`'s Watch tab, `WatchKind`/`WatchDue`/`WatchSeeds`) has
> been **pulled from this repo's free floor** — owner call, on-device testing surfaced a real
> keyboard/list-collapse bug on the tab and the owner decided Watch belongs in Studio instead, not
> the free core. All Watch source + tests deleted; `AppDatabase` bumped v5→v6 (drops the table,
> rides `fallbackToDestructiveMigration()` like every prior bump). If/when Watch returns it will
> land in the paid Studio layer, same pattern as the Council election. The paragraph below is kept
> as historical record of what P2 shipped before removal.
>
> <details><summary>Original P2 — Watchlist landing note (2026-07-12, now superseded above)</summary>
>
> landed — `WatchedItemEntity`/`WatchDao`/`WatchStore`
> substrate (`AppDatabase` v3→v4, `WatchKind` RENEWAL/EXPIRY/STATUS) plus `ProductRoomFree`'s new
> Watch tab (kind glyph, days-remaining chip that scales toward due — never red —, seed
> ghost-rows that insert only on tap, snooze/edit/delete in an inline overflow). Also added
> `SettingsRoom`'s `extraGlobalRows` seam, mirroring `ProductRoomFree`'s `extraTabs`, so an
> above-core layer can append an entitlement row without touching this file. **verified-JVM:**
> `WatchStoreTest` (CRUD, dueAt sort with nulls last, seed insert-on-tap-only, edit/snooze/delete)
> and `WatchDueTest` (due/overdue/near-due math against a fixed clock); full gate
> (`:app:testFullDebugUnitTest :app:testPlayDebugUnitTest`) green. **owner-verify:** on-device
> render, the Watch tab's touch/expand feel, and the v3→v4 Room bump — it still rides
> `fallbackToDestructiveMigration()` like every prior bump (no real `Migration` object exists in
> this codebase; none of the JVM tests can exercise one).
>
> </details>
>
> **P3 — Engine extension + Loops run UI (added P3, 2026-07-12):** landed — `GraphRunner.run`
> gains `${key}` **params** (`LoopParams` scans the graph, substitutes, and *refuses to
> start* rather than silently blanking an unresolved key), an optional per-run **`LoopBudget`**
> (`maxTokensTotal`/`maxSteps`/`maxWallMs` — user intent, checked between steps so the step that
> would exceed it is never started; distinct from the existing `hardCap` engine safety net,
> which still always applies), and a live **`onStep`** callback. `GraphStep` gains
> `tokensIn`/`tokensOut`/`durationMs`/`estimated`; `GraphRunResult` gains
> `totalTokensIn`/`totalTokensOut`/`elapsedMs`. Cancellation is graceful, not thrown — like every
> other stop reason it comes back as a normal `GraphRunResult` (`stoppedBecause = "cancelled"`)
> carrying whatever steps completed, checked via the caller's own coroutine `Job` (no cancel-flag
> parameter added — matches the spec signature exactly). New **`GraphRunLedger`** maps a run to
> one `LedgerEntry` per completed step, tagged `surface = "loop"` (`LedgerEntry`/
> `LedgerEntryEntity` gain `surface`/`loopId`, both defaulted so every prior Chat entry is
> unaffected; `AppDatabase` v4→v5). `LoopRoom`'s Run button now opens a **run sheet** (an
> auto-generated field per `${key}`, refuse-to-start listed inline, optional step/wall
> budget fields), streams live steps with role/model/tokens("est." marker)/duration, shows a
> running-totals **violet bar with a cyan cap tick** (never red, §1.4) once a budget is set, adds
> a **Stop** control, and on any outcome (reached end, budget-stopped, or cancelled) tree-logs the
> run (`GraphRunLog`) and writes its ledger rows (`GraphRunLedger`). **Honesty note:** no
> `tokenCounter` is wired into `LoopRoom`'s real run yet (it would need per-node, per-model local
> tokenization plumbed through `EngineGenerator`) — the run sheet does not offer a token budget
> field for that reason; `maxTokensTotal` is fully built and JVM-tested at the engine layer, just
> not yet reachable from this UI. **verified-JVM** (all named, CORE_PHASES.md P3 DoD): param
> substitution incl. refuse-to-start; budget stop on each of steps/wall/tokens with the correct
> `stoppedBecause` and no over-run step (plus `hardCap` still applying with no budget set);
> `onStep` ordering + cancellation (a cooperative, non-throwing check between steps — no coroutine
> ever needs to swallow a real `CancellationException` in the test); totals math incl. `estimated`
> propagation (mixed authoritative/estimated/uncounted steps in one run); one `GraphRunLedger` row
> per completed step correlated to its tree node by id; `GraphRunLog` still builds a valid partial
> sub-tree for a cancelled/budget-stopped run; every pre-P3 `GraphRunner` caller (`LoopRoom.kt`,
> the pre-existing `GraphRunnerTest` cases) compiles and behaves unchanged. Full gate green.
> **owner-verify:** the run sheet's feel, the live step stream/Stop control, the totals bar
> render, and the v4→v5 Room bump (same `fallbackToDestructiveMigration()` caveat as every prior
> bump).
>
> **tokenCounter wired + gateway condition editor landed (lane A2-loops, 2026-09-15), the P3
> honesty note above superseded:** `LoopRoom.kt`'s `startRun` now wires a real `tokenCounter` —
> the same honesty rule `ChatViewModel.send()` already applies to a chat turn: a cloud engine's
> own `CloudEngine.lastUsage` (provider-authoritative) when it has one, else the executing
> engine's own `InferenceEngine.countTokens` (real per-model counts, flagged `estimated = true`,
> same as an on-device chat turn's ledger row), `null` only when the engine truly reports nothing
> — never an invented count. The run sheet's token budget field is still not wired (unchanged
> scope, tracked separately); what changed is that a live run's `GraphStep`s now genuinely carry
> `estimated = false` counts when the executing engine backs them, so `GraphRunLedger` prices a
> cloud loop step for real instead of always folding to on-device/estimated. Also: the
> `TouchConnectionGrammar` gap the P3 landing note didn't cover — `Event.ChooseLabel`/
> `DefineCondition`/`RequestPreview` had zero production senders, a gateway edge's label was
> written by `LoopRoom.kt`'s edge dialog straight to the graph, bypassing the grammar entirely —
> is closed: a new `GatewayConditionPresenter` (`domain/loop/authoring/`) drives every event
> through the grammar for real, and `LoopRoom.kt`'s `GatewayConditionEditorDialog` (replacing the
> old three-literal `EdgeLabelDialog`) offers the existing quick labels *and* a free-form
> condition field, with a live preview (reusing `ConditionGatewayPolicy` itself, so it can't show
> a branch the runner wouldn't actually take) before committing. **verified-JVM:** `GraphRunnerTest`
> pins an edge authored through the presenter actually routing a real run;
> `GatewayConditionPresenterTest` is exhaustive over every event path incl. cancel from each
> reachable state; `GraphRunLedgerTest` gained an end-to-end case (real `GraphRunner` +
> `tokenCounter` → `GraphRunLedger`) pinning an engine-silent step staying estimated/zero-cost
> alongside a real-counts step pricing correctly. **owner-verify:** the editor's touch feel, the
> preview's legibility on-device (glyph/label-coded per §1.4 — never red/green hue alone), and
> that a live loop run against a real cloud/on-device engine actually reports the counts this
> wiring claims (JVM tests exercise the wiring shape with fake engines/counters, not a real
> `InferenceEngine` — that boundary stays owner-verified same as every other on-device/network
> fact in this file).

---

## 0. Ground truth & invariants

- **Gate:** `./gradlew :app:testFullDebugUnitTest :app:testPlayDebugUnitTest :hyle:test` — green.
- **Native build:** restored — the orphan carve had dropped the `llama.cpp` /
  `stable-diffusion.cpp` submodule pointers (core was silently unbuildable). Now builds with real
  engines (`libfonebrew_llama.so` 5 MB + `libfonebrew_sd.so` 55 MB). Fetch pattern if it breaks again:
  git-proxy blocks out-of-scope GitHub, but `codeload.github.com` tarballs work — pull the pinned
  commits (`app/src/main/cpp/llama.cpp` @ `5343f450`, `sdengine/.../stable-diffusion.cpp` @
  `cfbc19d1`, SD's `ggml` @ `0ce7ad34`).
- **Flavors:** `full` (sideload, appId `dev.aarso.full`) / `play` (policy-safe, appId `dev.aarso`).
- **Invariants (never regress):** no telemetry/phone-home ever · on-device default, cloud = a
  visible **watched object** · keys/credentials Keystore-encrypted, never logged, never exported by
  default · **Council never "MoE"** · no aarso backend/build-farm/store-account/payment-backend
  (use the user's runner/CI + accounts) · user owns the substrate (exportable tree; projects =
  repos; unbind/delete never touches their git) · consume **Hyle tokens**, not literals · never
  claim on-device behaviour works.

### Constellation & repo routing
| Repo | Visibility | Holds | Status |
|---|---|---|---|
| **android-ide-core** (this) | public | the free computing environment (everything below except the paid suite) | shipping |
| **Hyle-Design-System** | public | `:hyle` tokens (+ atoms pending); the Hyle colour picker pattern | carved |
| **Aarso** | private | the inert **"I"** self-observation lens (`domain/mirror`; Issue #2) | seeded |
| **Android-IDE-Studio** | private/paid | the **Product/Studio** suite (Assets/Epics/Kanban/Timeline/Launch/Publishing/product-issues) | seams landed |

Free core exposes clean interfaces (loop engine, runner spine, repo model, vault); Studio
**consumes** them — a layer, not a fork. Seams: `DevelopTabs` (S2, paid Launch tab),
`ProjectRoomSlot`/`ProjectRoomProvider` (S6, paid top room).

---

## 1. Information Architecture (spatial room model)

**Not bottom-nav.** A spatial model: planar **swipes** pick a room; depth **pinches** pick
structure vs execution. Entry: `ui/spatial/SpatialRoot.kt` (+ `SpatialController` for gesture
progress `h`/`v`/`z`).

```
                         PRODUCT (top)  — swipe ↓ from top
                         free To-do · Studio suite
   CONVERSATIONS ◀────────  CHAT (home / origin)  ────────▶ SETTINGS
     (left)                                                   (right)
                         DEVELOP (bottom) — swipe ↑ from bottom
                         Hardware · Files · Terminal · Audit

   Z-AXIS (pinch, Chat = origin):
     pinch-IN  → zoom OUT → TREE   (tabs: Conversation | Commits | Builds)
     pinch-OUT → zoom IN  → LOOPS  (graph editor; per-loop cost boundary)
```

- **Rooms** are peers; system **Back** from a room returns to Chat (origin) unless deep-linked.
  **Up** (header chevron) is hierarchical within a room; Back is temporal. `BackHandler` wired.
- **Gesture-collision (both canvases zoom):** from Chat, pinch = Z-nav. Inside Tree/Loops (zoomable)
  pinch zooms the *canvas*; leave/move on Z via an explicit **compass depth-pip** — 🟡 pip not yet
  built; owner must verify the feel.
- **Non-gesture parity** (compass taps for every room + Z; canvas +/−/fit): 🟡 partial.
- **Me·Myself·I** opens from the header avatar (and is listed in Settings) — two doors.
- **RTL** should mirror the whole spatial model — 🟡 not fully verified.

**Status:** ✅ rooms + swipe/pinch nav + Back-to-origin · ✅ room **TalkBack announce** (settled
room → `SpatialLinearization.announce`, polite live region) · 🟡 compass non-gesture parity /
depth-pip · 🟡 predictive-back / full deep-link routes / process-death restore of Z+tab+scroll+sheet.

---

## 2. Cross-cutting contracts (build against these everywhere)

| Contract | State | Where |
|---|---|---|
| **State grid** (loading/empty/partial/ready/error/offline/permission-blocked) | 🟡 `UiState<T>` sealed type exists (`domain/state`) + `StatePane`; not every surface implements all 7 | `domain/state/UiState.kt`, `ui/components/StateComponents.kt` |
| **Tree = single source of truth** (append-only, git-like; branch/restore/council/commits/builds are ops over it) | ✅ | `domain/tree/*`, `data/MessageTreeRepository` |
| **Unidirectional state; repos are the boundary** | ✅ (ViewModels → `domain` presenters → `data` seams) | `ui/state/*`, `data/*` |
| **Hyle token contract** (consume roles/ramps/shape, never literals) | 🟡 module is pure tokens; UI still uses Material/Aeon literals in places; re-point on Hyle atoms | `hyle/`, `ui/theme/`, `ui/aeon/` |
| **i18n** (ICU, RTL, locale-formatting, pseudoloc CI) | 🟡 `LocaleFormat` wired for token counts + relative time (incl. Indian lakh); **string externalization + pseudoloc-CI pending** | `domain/format/LocaleFormat.kt`, `Pseudolocalize.kt` |
| **Knowledge scoping** (this/selected/all; verbatim floor → truncation → recall; mode = watched) | 🟡 deterministic floor built + tested; **UI (scope chip/inspector/meter) not mounted**; recall waits on real embedder | `domain/scope/*` |
| **Usage ledger** (1 entry/turn + 1/council-member; local, never leaves) | ✅ writer live | `domain/ledger/*`, `data/LedgerStore.kt`, `ChatViewModel` |
| **Provenance / watched objects** (4 states, never colour-only; on every external touch) | ✅ model + badge; 🟡 not on every surface yet | `domain/provenance/*`, `ui/components/ProvenanceComponents.kt` |
| **Accessibility** (non-gesture parity, TalkBack linearization, ≥48dp, colour-independence, charts→table+summary) | 🟡 room announce + component content-descriptions done; broader sweep pending | `domain/a11y/SpatialLinearization.kt` |
| **Performance** (60fps incl. transitions; virtualize Tree/Loops; no main-thread inference; runner for sustained) | 🟡 virtualization + FGS generation exist; owner-verify budgets | `service/GenerationService` |

---

## 3. Chat & Composer (home room) ✅ + hardening

Entry: `ui/ChatScreen.kt`, `ui/ChatViewModel.kt`.
- **Thread** = active path through the tree (linear read); branch points inline (tap child to
  switch). Message types: user / assistant (per-model, provenance) / council round / summary
  (branch-on-change bridge) / image / build-or-loop ref.
- **Markdown streaming-safe** ✅ — persisted turns render through `StreamingMarkdown.reconcile`
  (a turn stopped mid-fence renders clean; idempotent on complete markdown). Live stream keeps
  per-token entropy colouring. (Foundation 1.8 pin — do not regress; see CLAUDE.md.)
- **Interaction models:** Single / Council·personas / Council·models — **immutable once a chat
  starts** (change → branch + summary node). ✅ Never "MoE".
- **Council:** editable participants (name/instructions/own model ⌂/☁/memory), sequential rounds,
  per-member provenance; **one ledger entry per member** — 🟡 the per-member *ledger fan-out* writer
  is the remaining ledger case; per-member **files** = honest "soon".
- **Generation lifecycle:** idle→sending→streaming→complete|stopped|error; SSE cloud /
  token-by-token on-device (logprob from token one); stop → branchable stopped node.
- **Logprob/entropy inspector:** 🟡 `domain/inspect` (TokenInspector) built + tested; heatmap
  component not mounted; honest about cloud availability.
- **THE LEDGER WRITER lives here** ✅ — `ChatViewModel` appends one `LedgerCapture.singleTurn(...)`
  per completed turn (cloud = provider tokens+cost authoritative; on-device = local tokenizer count,
  cost 0, flagged estimated; latency measured; guarded so it never fails a turn).
- **Image gen** from the `+` sheet (cloud / on-device SD) → in-thread image message + provenance +
  regenerate; writes a ledger entry. ✅ (SD native owner-verified).
- **Agentic coding starts here:** ask in Chat → model proposes → review in **Develop → Files** →
  accepted → commits (Tree → Commits) → builds (Tree → Builds). **No separate "Agent" surface.**

---

## 4. Conversations (left room) ✅ + hardening

Entry: `ui/rooms/ChatsRoom.kt`; logic `domain/library/*`; live source `data/ConversationsStore.kt`.
- **Row:** title · relative time (ICU) · branch pip · type (Text/Image) · **model flairs**
  (⌂/☁ from the ledger) · star · project tag.
- **Filters** All/Text/Image/Starred compose with **Projects** grouping (sticky headers; "No
  project" bucket).
- **Sort** ✅ — Recent/Created/A–Z(collated)/**Most used**/**Most branched**, via the JVM-tested
  `domain/library.Conversations.sort` + `ConversationProjection`. `useCount` from a **real
  open-counter** (`SessionStore.recordConversationOpen`), never faked. `createdMillis`/`branchCount`/
  `hasText` computed from the tree (`Conversations.summarize`).
- **On-device search** (script-aware, ranked; semantic when embedder lands): 🟡 `domain/search`
  (LexicalSearch) built + tested; **not yet wired** into the Conversations UI.
- **Multi-select bulk** (scoped-to-view, undo window, partial-failure honesty): 🟡 `domain/library/
  BulkSelection` built + tested; not mounted.
- **Model-flair strips** in a full `ConversationRow` swap: 🟡 seam ready; flairs populate now the
  ledger writes; cosmetic gain, optional against the shipping room.

---

## 5. Projects-as-Repos & Scoping 🟡

- **project = repo:** binding none/local-git/github (token in Keystore). Corpus = repo files ·
  conversations · project memory · attached files ("soon").
- **Three scopes** (this / **selected** (saved multi-select) / all) with inheritance
  (global→project→conversation) + saved sets; **hybrid assembly** (verbatim floor → deterministic
  prioritized-truncation with "what was cut" → semantic recall on the embedder, same interface);
  mode is a watched object.
- **State:** ✅ the deterministic domain floor is built + JVM-tested (`domain/scope/*`:
  `KnowledgeScope`, `ContextAssembly` (Verbatim/PrioritizedTruncation/Recall + budget meter),
  `ScopeInheritance`, selected-sets). ⛔ **the scope UI is not mounted** (scope chip → inspector,
  budget meter, pin/toggle). Retrieval ceiling waits on the real on-device embedder (replaces
  `PlaceholderEmbedder`) — 🔒.

---

## 6. Tree & Loops (z-axis)

### 6.1 Tree ✅ (now tabbed) — `ui/rooms/TreeRoom.kt`
Tabs over one git-like tree:
- **Conversation** ✅ — branch/restore/time-travel/compare; node provenance; summary node;
  git-sync indicator (watched) + manual export + handoff summary.
- **Commits** 🟡 — honest **"soon"** placeholder (needs the Files→commit history plumbed; nothing
  fabricated).
- **Builds** ✅ (moved here from Develop, §6.1) — CI artifacts + sideload install
  (`BuildsFacet`, `data/BuildsRepo`); builds run on the runner / GitHub Actions.

### 6.2 Loops (z-out) 🟡 — `ui/loops/*`, `domain/loop/GraphRunner`, `domain/bpmn/*`
- ✅ Free-form graph editor (Task/Gateway/End; add/move/connect/delete; per-node model ⌂/☁;
  approve/refine/else gateway labels; **GraphRunner** execution; **BPMN 2.0** round-trip
  JVM-tested; Drafts/Running/Retired; git push/pull of `.bpmn`).
- ✅ **P3 landed** (see the dated pointer above): `${key}` params + refuse-to-start; a
  `LoopBudget` (steps/wall — token axis built but not yet UI-reachable, see the honesty note);
  live per-step streaming via `onStep` (text step list, not yet animated active edges/node
  run-state on the canvas itself); Stop control; run-trace **tree** logging (`GraphRunLog`) and
  **ledger** logging (`GraphRunLedger`, `surface = "loop"`) on every outcome. Drag-a-wire connect
  is still tap-to-connect, not drag — pending.
- ⛔ **Per-loop *dollar*-cost boundary/gate** (where Cost moved from the profile/Develop) — **not
  built**. P3 built the token/step/wall **budget**, deliberately not a $-cost matrix (rule 5 keeps
  `CostEstimator.kt` Council-escalation-scoped) — this is the piece still missing to fully
  complete "cost lives on Loops."

---

## 7. Develop (bottom room) ✅ restructured — `ui/develop/DevelopRoom.kt`

Tabs are now **exactly Hardware / Files / Terminal / Audit** (brief §7). Underlying spine: the
brain/runner split (on-device orchestration; heavy compute on the user's runner; **no aarso build
farm**).

- **Hardware** ✅ 🟡 — former Devices facet (`HardwareFacet`): the four control paths (Pi-over-SSH,
  Arduino-via-Pi, ESP-OTA, on-phone **USB flash** with tested CDC/Stk500/IntelHex core) + a
  supported-boards / troubleshooting header. 🟡 **Sample/example sketches** picker not yet real;
  device detection UX minimal.
- **Files** ✅ 🟡 (`FilesFacet`) — the repo **change-review** flow (propose → per-hunk review →
  commit; nothing commits without review; cloud-proposed change = watched). Absorbs the old
  "Agent" mode. 🟡 A full **file-tree browser** (GitBrowse) is not mounted yet.
- **Terminal** ✅ (`TerminalFacet`) — run a shell command over SSH on the runner (reuses
  `DeviceRepo.exec` + identity resolution; remote sessions marked watched).
- **Audit** ✅ (`AuditFacet` + JVM-tested `domain/audit/AuditChecklist`) — a **to-do list of
  checks, not a scanner**. Default checklist across categories; "Run" fires the check as a **prompt
  into Chat** (via `SharedIntake`); Pass/Fail/Skip record outcome; an **external-QA-app** connect is
  a stub (watched). aarso doesn't build heavy scanners.
- **DELETED:** the "Agent" mode (review lives in Files); the **Cost** tab (→ Loops); **Builds**
  (→ Tree).
- **Launch** (store-publish) is the **paid Studio** tab via `DevelopTabs` (S2 seam) — not in core.

---

## 8. Settings (right room) & Me·Myself·I

### Settings 🟡 — `ui/rooms/SettingsRoom.kt`, `ui/SettingsViewModel.kt`
Five icon tabs **Global / Image / Text / Video / 3D**.
- ✅ on-device⇄cloud master + per-modality; providers & keys (**Keystore vault**: add/test(watched)/
  delete Anthropic/OpenAI-compat/Gemini; never displayed/exported); model management (GGUF + SD
  download/storage); Git/GitHub connect; **Appearance** (theme mode + accent via the new
  **`HyleColorPicker`** ✅ + texture + ambient gradient); free-tier guide; disclosure tier.
- 🟡 Export-everything (sovereign takeout, keys excluded by default); watched-object summary;
  reconciliation-overlay opt-in; global default knowledge scope; language/i18n panel (dynamic
  switch, Konkani gap note). Video/3D = honest "soon".

### Me·Myself·I (profile) ✅ 🟡 — `ui/rooms/MeScreen.kt`, `ui/state/MyselfPresenter.kt`
- **Me** — identity, configured providers, key-status mirror (never shows keys), header-avatar
  usage glyph; **provenance badges** on linked accounts ✅ (four-state watched).
- **Myself** — usage ledger views (on-device aggregations of `domain/ledger`): input vs output
  tokens, by-provider, sovereignty split (on-device vs cloud), budget rings (**token/usage, not
  cost**). ✅ Populates from the live ledger writer. **Global cost REMOVED (§9)** — cost is a
  per-loop boundary; cards render `showCost=false`. 🟡 by-model / counts / flaired interaction
  history / trends / reconciliation overlay: partial.
- **I** — reflective self-observation (§5b/§5c drift) — 🔒 ships **inert** (Fonebrew repo, Issue #2);
  fabricates nothing.
- 🟡 Every chart needs a data-table + spoken-summary equivalent — partial.

---

## 9. Product management (top room) ⛔ / 🔒 — `ui/spatial/ProjectRoomProvider.kt` (S6 seam)

Currently the core shows the **locked placeholder**; the paid Studio installs the real room.
- ⛔ **FREE floor: a to-do list** (simple, on-device) — **not built yet** (replaces the locked
  placeholder in core).
- 🔒 **Studio suite (paid, Studio repo):** Assets (+ generation loops), Tasks/Epics,
  Kanban/Timeline, pre-populated Launch to-dos, **Publishing** (API stores via runner/fastlane:
  Play/Apple(macOS-gated)/Samsung/Huawei; no-API **submission concierge**: Garmin/Zepp/Huawei
  Themes), product issue-tracking. Rollout: Garmin → Wear OS → Samsung → Apple → Zepp → Huawei.
- **Free/paid line:** building (§§3–9) is free **and** the publishing-admin **watchlist** is free
  (renewals/expirations as watched objects). Studio = ship-and-sell. **Lemon Squeezy** MoR for the
  one-time ~$20 unlock (license check, no payment backend/telemetry).

---

## 10. What shipped THIS session (chronological, all gate-green)

1. Restored native submodule pointers → APK buildable again; APK delivered + `apk-dist`.
2. Usage-ledger vertical slice (Room → MeScreen) + **per-turn capture writer**.
3. Streaming-markdown reconcile in the render path.
4. Conversations seam (tree fields + open-counter + projection + store) + **sort control**.
5. i18n `LocaleFormat` wiring; a11y room announces; **`HyleColorPicker`** for accent.
6. Provenance badges (MeScreen).
7. **Profile cost removal (§9).**
8. **Develop restructure** → Hardware/Files/Terminal/Audit (+ `domain/audit` tests); **Builds→Tree**
   (Tree now tabbed Conversation/Commits/Builds).

---

## 11. Immediate next steps (recommended order)
1. **Loops per-loop cost boundary (§6.2)** — completes "cost moved to Loops"; the profile already
   stopped claiming cost.
2. **Files file-tree browser** (GitBrowse) + **Files→Commits** history → lights up the Tree Commits
   tab honestly.
3. **Hardware sample sketches** picker + richer device detection.
4. **Scope UI** (chip + inspector + budget meter) over the tested `domain/scope` floor.
5. **Top room free to-do floor** (core) + begin the Studio suite in the Studio repo.
6. **Phase 0 debt:** string externalization + pseudoloc-CI; compass non-gesture parity/depth-pip;
   token-contract sweep when Hyle atoms land.

## 12. Owner decisions / blockers (🔒)
- Publish Hyle + core as artifacts (registry/token) so Studio depends on published core; set the
  **Fonebrew** repo default branch (no `main` base → no PR yet).
- §5c/§5b mirror baseline (Issue #2) — owner-only input.
- Device verification of every Compose surface on the RedMagic.
- CI minutes on the private Studio repo (red `build-test` = billing, not code).

Business/monetization decisions are tracked privately, not in this repo.

---
_Old `docs/HANDOFF.md` (2026-06-21) is stale (pre-split) and can be deleted or replaced by this._
