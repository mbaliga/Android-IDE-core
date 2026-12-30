> **MERGE-NOTE (2026-08-21):** the launch line (`fix/models-carousel-and-terminal`) carries its own parallel history of this doc; this copy kept the dev line's version wholesale during reunification — reconcile when next editing.

# Fonebrew (lens: Aarso) — Project State, Roadmap & End Goal

> Single source of truth: what's **done**, what's **pending**, and the **end goal**. Written
> 2026-06-28; **header, TL;DR and Settings description re-framed 2026-11-11** to the real state
> (the sections below keep their original dates — a "(2026-06-28)" marker means it was not
> re-audited then). Companion to `CLAUDE.md` (build rules) and `docs/design/*` (per-surface
> specs). When in doubt, this file is the map; the others are the territory.
>
> **Current state (2026-11-11):** product **Fonebrew** (host app; "Workbench" is retired, "Aarso"
> is only the inert self-reflection lens). **Version 0.4.1 (versionCode 32)** — the launch spine
> reset of 2026-07-16; the old "v0.13.0" below is the pre-reset dev-line number and is historical.
> **Source package `dev.fonebrew`** (`core-engine/src/main/java/dev/fonebrew/`); the
> **applicationId is `dev.fonebrew`** (play), `dev.fonebrew.full` (full) and `dev.fonebrew.foss` (F-Droid). Modules: `:app` (thin shell), `:core-engine`
> (all app code + tests), `:sdengine`, `:hyle-probe`, `:watch-bridge`, `:watchbrew`; Hyle and
> crash-recovery come from submodules via `includeBuild`. The JVM gate is **six tasks**
> (`CLAUDE.md` "Building"; same as CI): `:core-engine:testFullDebugUnitTest`
> `:core-engine:testPlayDebugUnitTest` `:core-engine:checkLicense` `:watch-bridge:test`
> `:watchbrew:testFullDebugUnitTest` `:watchbrew:testPlayDebugUnitTest`. **Owner-unverified:**
> everything that runs on a device — rendering, gestures, Regular/asoc feel, inference, cloud,
> USB, SSH, WatchBrew pairing/Tile/battery. This environment has no device or emulator.

> **22 Dec 2026, choosing and looking back:** a model on the phone can pick who answers a message, a loop step or
> the agent (`docs/design/model-choice.md`), and kept or imported runs are looked over for signs that they went
> wrong (`docs/design/drift.md`). The Aarso drift surface stays inert. `docs/phone-proof.md` is what only a phone
> can show, step by step.

> **22 Dec 2026, reach:** GitLab, Bitbucket and any Git address; themes from a file; video by cloud key, and
> showing a video to a model. Choices and what isn't proved: `docs/design/reach-completion.md`.

---

## 0. TL;DR
A **local-first, sovereign AI computing environment** for a high-end Android phone — "an open,
on-device Claude Code with loop engineering," extending into a real **agentic IDE** (read repos,
propose+review+commit changes, drive devices like a Pi/Arduino), with **deterministic on-device
search** across everything you've ever said to a model. Free and open to *build*; a paid
"Studio" layer to *ship & sell* a product. Current build: **v0.4.1 (32)**, delivered on the
`apk-dist` branch as `fonebrew-sd.apk` (+ `fonebrew-watch.apk`). The app compiles, all JVM tests pass, the full APK assembles; everything
runtime/device-side is **owner-verified only** (no device, board, or SSH host in CI).

---

## 1. North star & binding thesis
- **Sovereign primary device.** The phone does real computing work without desktop fluency,
  because every layer is **legible** — routing/influence is visible, the user stays in the loop.
- **Binding rules** (`CLAUDE.md`, do not relax): no telemetry/analytics/phone-home ever;
  on-device is the default, cloud is opt-in + marked a "watched object"; council is never "MoE";
  §5b/§5c drift metric is owner-blocked on Issue #2; API keys encrypted in Keystore, never leave;
  plan before code, small legible commits, honest uncertainty; **never claim on-device behaviour
  works** — owner verifies on the phone.

---

## 2. The constellation (multi-repo / multi-app)
The product is becoming a **family of apps that work together**, not one monolith. Each is a repo;
the dependency direction sinks toward the routing engine.

| Component | What it is | Source | Status |
|---|---|---|---|
| **Fonebrew** (main app) | The computing environment: chat, models, loops, tree, agentic IDE | **Open core** (this repo, `mbaliga/mobile-llm`) | Shipping (v0.4.1 / 32; the v0.13.0 label is the pre-reset dev-line number) |
| **Hyle** | The render-side **design system** (tokens + contract; later the Compose atoms) | **Open** | **Done** — its own repo `mbaliga/Hyle-Design-System`, single source of `com.asystemofcells:hyle:0.2.0`, consumed here via git submodule + includeBuild (vendored copy deleted; `0.1.0` retired) |
| **PM + authoring** | A companion project-management surface | not in this repo | New repo pending owner; code mostly lives in main today, to be carved out |
| **Sound & haptics authoring** | A companion authoring app | **Open** | Not started here |

**Integration rule:** the routing engine needs a **stable, documented public API** from day one —
it's the spine everything else hangs off. Hyle / sound-haptics / PM / main app may depend on the
router's interface; never the reverse.

---

## 3. What's DONE (shipped, this repo)
Built and merged across this work (the v0.9.0→v0.13.0 labels in this section are the pre-reset
dev-line numbers; the shipping build is now v0.4.1 (32)). **Runtime/gesture/device behaviour is
owner-verified only.**

### Core chat & sovereignty
- One append-only git-like **message tree**; branch / restore / model-switch / council are
  operations over it. Per-token logprob/entropy surface from token one (why llama.cpp).
- On-device GGUF inference (`LlamaCppEngine`, JNI) + Echo dev engine; **cloud providers**
  (Anthropic / OpenAI-compatible / Gemini, SSE streaming) — every cloud model badged "watched".
- Image generation (cloud + on-device SD). KV-cache snapshots. Keystore-encrypted keys.

### Spatial IA (the room model) — full set landed
- *Two shells over these rooms (owner ruling 2026-09-15):* **asoc** = the room model below
  (edge drags + pinch, `ui/spatial/SpatialRoot`); **Regular** = a bottom-tab shell (Chat / Chats /
  Projects / Develop / Settings, `ui/regular/RegularShell`) and the default for new installs.
  Global search is mounted in both (Regular gained it 2026-11-11 — it was previously dead there).
- **Chat** = home; **Conversations** left (All / Text / Image / Starred / **Projects** grouping);
  **Settings** right (4 tabs as of 2026-11-11 — General / Models / Dev / About; the Models tab
  nests Text / Image / Video / 3D, each with an on-device⇄watched-cloud toggle; the earlier
  five-icon-tab layout is gone; Git & coding/GitHub connect, **Export everything**, the **Me · Myself · I** profile);
  **Project** top (Tasks: Board / List / **Waterfall** + **Incidents** w/ trend); **Tree** on the
  z-axis (+ git-sync indicator, manual export, handoff summary); **Loops** (see below);
  **Develop** bottom.
- **Chat composer**: Gemini-style **`+` sheet** (image is no longer a pill; video/3D honest
  "soon"); interaction model = Single / Council·personas / Council·models; **interaction model is
  immutable once a chat starts** — changing it **branches with a summary**.
- **Council = editable participants** (group-chat style): per-member name, instructions, **own
  model** (on-device ⌂ / cloud ☁), and long-term memory. (Per-member *files* = honest "soon".)
- **Me · Myself · I**: linked accounts + usage overview; **drift/self-observation ships INERT**
  (blocked on Issue #2). Reached via a header **profile avatar**.

### Agentic IDE
- **Agentic repo loop** (Develop → **Agent**): read repo files → model proposes a `ChangeSet`
  (`<<<FILE>>>` blocks, parser JVM-tested) → **per-hunk review sheet** → commit. Commits as **one
  squashed commit** via the Git tree API (per-file Contents-API fallback). Review-first; read-set
  shown.
- **Editable CodeLens** (✎ Edit → review → commit through `GitEdit`).
- **Devices** (Develop → Devices): **Raspberry Pi** shell over SSH; **Arduino-via-Pi** (FQBN +
  port + sketch → list/compile/upload, `arduino-cli` output parsed); **ESP-OTA**; **This phone
  (USB)** direct flash (CDC transport + `Stk500`/`IntelHex` core, **JVM-tested**; USB runtime is
  device-gated, CDC boards only).
- **Loop editor** (now a **full free-form graph editor**): long-press to add nodes (Task/Gateway/
  End), drag to move, tap to edit (name/instructions/own model), long-press → connect/delete,
  **tap-to-connect** with gateway branch labels (approve/refine/else); **runs arbitrary graphs via
  `GraphRunner`**; saves/loads as **standard BPMN 2.0**; Drafts/Running/Retired tabs + Git push/pull.

### Reliability & design system
- **Crash-recovery harness** (ships in the final app, both flavors): a global handler captures any
  crash's trace; the next launch shows a minimal **Recovery screen** (Continue / Share report /
  Reset data) instead of bricking — stock Material only, can't re-trigger a theming crash.
- **Hyle** design-system module: pure tokens (`Finish`/`Pulse`/`RadiantHues`), JVM-tested,
  published as `com.asystemofcells:hyle:0.1.0` at the time, since superseded by 0.2.0 in its own repo
  (see §2); `:hyle-probe` render harness.
- **Build**: two flavors (full sideload / play policy-safe), `arm64-v8a`, NDK r28; CI runs the JVM
  unit-test gate (the native APK assemble is disabled to avoid runner OOM — **CI never launches
  the app**, which is why device-only crashes were invisible).

### Sovereign on-device search (`FONEBREW_SEARCH_SPEC.md` M0→M3)
> The spec is an **owner-held document, not committed to this repo** — the `FONEBREW_SEARCH_SPEC.md`
> section references throughout `domain/search/`, `data/search/` and `ui/search/` KDocs point at
> it, not at a file you'll find here. Worth committing to `docs/design/search.md` alongside the
> other per-surface specs so those references resolve.

App-wide conversation search, **100% on-device and deterministic** — no embeddings, no model
downloads, no network, nothing to opt into (binding rules 1/2 hold trivially). The spec runs
M0→M6; **M0–M3 shipped**, M4 (vectors) / M5 (AI, ASOM, NL→query) / M6 (self-organization) are a
separate future pass.

- **M0 — segmentation.** `domain/search/Segmenter.kt` (ICU `BreakIterator` + NFKC) fixes FTS5's
  documented Unicode failure modes (unbroken Han/Khmer/Lao/Myanmar runs; Devanagari/Arabic
  diacritics acting as separators) *before* text reaches the index. `LexicalSearch.kt` — the
  pre-existing, tested scorer — is untouched except additively (`explain = true` →
  `MatchExplanation`, which backs the "why did this match?" panel).
- **M1 — the index.** A **second SQLite database** alongside Room's message tree, via SQLDelight +
  bundled SQLite: Room has no `@Fts5` (only `@Fts3`/`@Fts4`), so a bundled-SQLite substrate is the
  entry ticket for FTS5, not an optimization. `SearchProjector` flattens conversations into index
  rows; `SearchIndexer` writes them chunked + resumable; `SearchQuery` runs FTS5 as a **candidate
  generator only**, with `LexicalSearch` doing the actual ranking (pinned by a golden-ordering
  test). Incremental sync keeps the index current while the app runs, comparing facet columns and
  not just timestamps — starring or filing a conversation changes what it matches without touching
  its last-activity time.
- **M2 — the query language.** A hand-written recursive-descent parser: `AND`/`OR`/`NOT`, phrases,
  `/regex/`, `?semantic`, faceted fields with comparison/range operators and DST-safe relative
  dates (`before:`/`after:`/`during:` go through `LocalDate`, never raw millisecond arithmetic).
  **It never throws** — malformed input always degrades to a best-effort parse plus a diagnostic,
  because a search box that throws is a search box people stop using. Facets evaluate against the
  index for real (`is:`/`has:`/`project:`/`in:`/`model:`/dates/`turns:`/`branch:`/`cost:`); the
  Chats tabs are now presets over that same pipeline rather than bespoke per-tab logic.
- **M3 — the surfaces.** A full-screen search overlay (zero state with index health + saved
  searches + operator reference, as-you-type results with highlights, editable facet chips, the
  why-matched panel, honest indexing/no-results states); find-in-chat with `n of m` + wrap and
  two-way continuity with the overlay; a reachable subset of hardware-keyboard shortcuts
  (`Ctrl+K`, `Esc`, `Ctrl+S`, `Ctrl+Enter`); the cyan accent promoted to a real Hyle token.

**Honest limits, stated rather than discovered:**
- Facet *vocabulary* is complete so chips round-trip, but `tool:`/`file:`/`build:`/`loop:`/
  `room:`/`tag:`/`lang:` describe domain concepts that **do not exist in this codebase yet**.
  They parse and then report "not indexed yet" — an honest zero, never a silent no-op.
- A facet OR'd with text (`gradle OR is:starred`) is evaluated narrowly: too few rows, never wrong
  ones. Detected and said out loud in the UI.
- Regex has no trigram sidecar (spec D3 deferred), so it scans the already-narrowed candidate set
  — correct and bounded, but slower per candidate than an indexed lookup.
- Indexing runs only while the app does. No `WorkManager` job and none of the spec's
  battery/thermal/idle scheduling ladder — that's explicitly M6.
- In-chat find highlights the matching **row**, not the substring: turn bodies render through the
  mikepenz Markdown composable, which owns its own text layout.
- Perf numbers from `SearchBenchTest` (10k synthetic docs index in ~1s; searches in tens of ms)
  are **container/JVM numbers, not device numbers** — real p50/p95 is owner-verified, like every
  other runtime claim in this repo.

### Notable fixes this cycle
- **Launch/send crash** root-caused & fixed: markdown renderer 0.35.0 needed Compose **Foundation
  1.8**; the BoM pinned 1.7.6 → `NoSuchMethodError(BasicText…TextAutoSize)` on every markdown turn.
  Bumped `composeBom` → 2025.05.01 (Foundation 1.8.2).
- Dev-Echo send: foreground service no longer started for non-on-device turns + hardened.
- **One-click model downloads + the free-tier guide now come from Nooz, not this repo.** Per the
  owner's constellation-wide data-sharing model (Nooz owns `ai-catalogue/` — models + free tiers —
  and other apps consume it, same shape as D13/D15 in Nooz's own STATE.md), the two hand-maintained
  `full`/`play` `ModelCatalog` objects are gone; `ModelCatalogMapper` now builds the chat-GGUF and
  SD-checkpoint lists from a shared `RemoteModelCatalog` (JVM-tested `RemoteCatalogCodec` parses
  Nooz's `ai-catalogue/models.json` schema). `ModelCatalogStore`/`ModelCatalogUpdater` mirror the
  existing `FreeTierStore`/`FreeTierUpdater` shape exactly: a bundled `assets/model_catalog.json`
  fallback, a `filesDir` override, and a refresh that only ever runs on explicit consent (Models
  screen "Update" button, same `AlertDialog` pattern as the free-tier screen — binding rules 1/2).
  The `play`/`full` split is now a runtime `policySafe` filter
  (`InvocationFeatures.CATALOG_POLICY_SAFE_ONLY`) instead of two separate lists. `free_tiers.json`'s
  default source URL moved from a stale `mbaliga/mobile-llm` link to Nooz's
  `ai-catalogue/free-tiers.json`; this repo's own `scripts/update_free_tiers.py` +
  `.github/workflows/update-free-tiers.yml` freshness pipeline is retired — Nooz's
  `ai-catalogue-sentry` is now the one canonical updater for both files. A model with no
  independently-verified mirror (`downloadUrl: null`) renders "not available in this build — no
  verified mirror yet" rather than a dead download button (Nooz's own honesty rule, carried
  through). **Resolved 2026-07-24**: Nooz's real app build landed on its `main` branch (that
  repo's PR #1); the placeholder-history branch this originally pointed at
  (`claude/app-build-d1f9s6`) is superseded, and the owner flagged the stale pointer when closing
  the docs-only PR this repo had open against Nooz (nooz#2 — closed unmerged, its two pieces of
  lasting value ported to `main` directly via nooz#4). `SessionStore.DEFAULT_FT_URL`/
  `DEFAULT_MC_URL` now point at `main`; both raw URLs reverified live (HTTP 200) before repointing.

### Version history (this cycle)
v0.9.0 full IA · v0.9.1 B4 depth + loop streaming + profile icon · v0.10.0 agentic IDE + devices ·
v0.11.0 per-hunk review + squashed commits + USB runtime · v0.12.0 Echo-send fix · v0.12.1 crash
harness · v0.12.2 markdown/Compose fix · **v0.13.0 full Loop graph editor** (last pre-reset dev-line number; the launch spine then reset
to 0.1.0 on 2026-07-16 and is now **0.4.1 (32)**).

---

## 4. What's PENDING
### Tracked as owner-blocked (need an owner action)
- ~~**Hyle repo split** (task #2)~~ **DONE (2026-07-02):** Hyle lives in its own repo
  `mbaliga/Hyle-Design-System` (`com.asystemofcells:hyle:0.2.0`); core consumes it via git submodule
  (`hyle-design-system/`) + `includeBuild`, and the vendored `:hyle` module is deleted.
- **PM/authoring repo**: owner creates the closed repo → carve the Studio layer (Project room,
  Develop→Launch pipeline, playbooks) out of main.
- **USB Arduino on-device verification**: the CDC flasher is unexercised in CI — needs a real CDC
  board (Uno R3 / Leonardo / Micro / ESP-CDC). Clone chips (CH340/CP210x/FTDI) need a vendor driver.

### Engineering follow-ups (no owner action needed)
- **Chat §B4 remainders**: per-member **files** (needs multimodal/file→context plumbing);
  optionally a unified model-per-member surface.
- ~~**Live per-step streaming in the graph Loop run**~~ — **built 2026-11-28** on `claude/live-run-progress`
  (JVM-tested; on-device feel owner-verified): `GraphRunner.run(onEvent)`, `RunViewReducer`,
  `RunProgressCodec`, `RunLivePanel`; canvas nodes light up live. Still open: edge highlighting, parallel
  branches, external-agent rows, compaction event — see `docs/design/platforms.md` §6.
- **Video / 3D engines** (Settings tabs exist as honest "planned"; no engine wired).
- **AI-assisted configuration** (fill/automate any config via a model) — parked at owner request.
- **Drag-a-wire connect** for the Loop editor (current = tap-to-connect; layer this on after the
  owner judges the feel on-device).
- **Device independence — no second machine to own and maintain.** See
  `docs/handoff/device-independence.md`. The constraint is precise: a physical device the owner
  buys/houses/maintains is unacceptable; **rented ephemeral cloud compute (Actions minutes) is
  fine**. That kills the "headless box at home" route outright and makes cloud CI a permanent
  architectural component — so unblocking the Actions billing block is *on* the critical path,
  not a distraction from it. Key finding: the client side of the loop is **already built and
  never exercised** (`domain/builds` CI trigger + `BuildsApi` release/dist-branch listing + check
  verdicts → `BuildsRepo` → `ApkInstaller`), because CI has been blocked the whole time. Only two
  steps are genuinely unsolved: **release signing without a laptop**, and **real git
  (rebase/conflict resolution)** — which cloud compute cannot solve, and which is the likeliest
  thing to force a laptop at the worst moment. On-device toolchain is deferred with an explicit
  revisit trigger, not rejected. Research brief, no decision made.
- **Search M4–M6** (`FONEBREW_SEARCH_SPEC.md`): vectors/embeddings, the AI layer (ASOM, answer
  synthesis, NL→query), and self-organization. Note M4 depends on the real on-device embedder
  below — `PlaceholderEmbedder` can't back semantic search. Smaller deterministic follow-ups
  within the shipped line: the trigram sidecar (D3) for fast regex, indexing the deferred facet
  vocabulary once those domain concepts exist, and a `WorkManager` job so indexing survives the
  app being closed.

### Owner-blocked product backlog (from `CLAUDE.md`)
- §5c self-observation + §5b drift metric — **partly unblocked 2026-11-28**: the owner decided the *shape*
  (rolling self-vs-self baseline; stylometric + LLM-register + edit-behaviour + absorbed-phrases; features
  with no single score; opt-in sync to a private git repo) — see `docs/design/aarso-drift.md`. Window sizes,
  feature list, LLM-register reference and phrase source are **still owner input** (binding rule 4). No metric code exists.
- Real on-device embedder (replace `PlaceholderEmbedder`).
- Acceleration (Vulkan/NPU) — an on-device empirical decision, benchmark on the target device.
- Google Play publication mechanics (AAB, signing, data-safety, content rating, screenshots).

---

## 5. The END GOAL
1. **A sovereign, post-desktop computing environment on the phone** — you do real work (chat with
   any model, engineer loops, run agents over your repos, drive hardware) without a laptop, and
   **every layer is legible**: you see which model is chosen and why, every cloud touch is a
   watched object, your history is a git-like tree you own and can export.
2. **A family of cooperating, mostly-open apps** — the main app, Hyle (design), sound/haptics, all
   open; a paid PM/authoring "Studio" layer; and a routing engine that any app can use to pick the
   right model for the least cost.
3. **A FOSS-honest business** — *free to build, pay to ship & sell*; patronage not paywall; the
   commercially-successful and the willing fund a solo dev's modest, sustainable lifestyle, while
   nobody is ever locked out ().

---


---


---

## 8. Open decisions awaiting the owner
1. Create the **Hyle** repo, the **PM/authoring** repo, the **sound/haptics** repo, the **routing
   engine** repo (give the agent access).
5. Device verification: Echo send + relaunch (markdown fix), the Loop editor feel, the Devices/SSH
   flows, and the USB flash with a real board.
6. **WatchBrew** (2026-10-14): run the end-to-end device checklist `docs/watch/OWNER_VERIFY.md` on a
   real Wear OS watch, and answer the four decision points at the foot of `docs/design/watchbrew.md`
   (Data Layer vs BLE transport; v1 surfaces; Apple Watch sequencing; own repo or not). See section 12.

---

## 9. Constraints & honesty
- **No device, emulator, board, or SSH host in this environment.** CI runs JVM unit tests only and
  **never launches the app** — so all runtime, gesture, rendering, network, and hardware behaviour
  is **owner-verified on the phone**. The tested cores (parsers, Intel HEX, STK500, diff, Git
  request builders, BPMN round-trip) are the parts that *are* machine-verified.
- **HISTORICAL (superseded 2026-08-21 — Actions work again and red CI is a real signal; see
  `CLAUDE.md` "CI caveat" for the later infra false-negatives).** **CI "build-test" was red for a
  billing reason, not a code one** (corrected 2026-06-30). Every
  run — `main`, `v0-13-0`, even docs-only PRs — fails in **3–6 seconds with no runner assigned**,
  i.e. the job dies *at startup before any step executes*. That is the signature of **GitHub
  Actions minutes / spending-limit exhaustion on a private repo**, not the "Maven Central 403
  during dependency resolution" previously assumed here (a 403 would surface *minutes* into a run).
  "Re-run to clear it" never worked because nothing transient was there to clear. The code is
  sound: the then-gate (`:app:testFullDebugUnitTest :app:testPlayDebugUnitTest :hyle:test` — the pre-de-fork task names) was
  reproduced locally — **BUILD SUCCESSFUL, 868 tests, 0 failures**. Fix is account-level: top up
  Actions minutes / raise the spending limit, **or** lean on the public repos (public repos get
  unlimited free Actions — e.g. the open `android-ide-core` / Phonebrew). No `ci.yml` edit can fix
  a job that never starts.

---

## 10. Where things live (map)
- `core-engine/src/main/java/dev/fonebrew/` (it was in `app/` before the de-fork; `:app` is now a thin shell) — `domain/` (pure, JVM-tested: tree, council, bpmn, loop, diff,
  device, git, ide, remote, **search** + `search/query/`), `data/` (Room tree, stores, repos,
  transports, AgentRepoRunner, DeviceRepo, **search/** — the FTS5 index, projector, indexer,
  retrieval), `inference/` (engines, cloud), `ui/` (rooms, loops, develop, codelens,
  ide, remote, theme, aeon, spatial, **search/**), `service/`, `security/`.
  Search's SQL schema lives at `core-engine/src/main/sqldelight/…/data/search/Search.sq` — the second,
  FTS5-capable database, separate from Room's.
- `hyle-design-system/` submodule (Hyle, `com.asystemofcells:hyle:0.2.0`; the in-repo `hyle/` module is gone) · `hyle-probe/` render harness · `sdengine/` Stable-Diffusion module.
- `watch-bridge/` WatchBrew wire contract (pure Kotlin) · `watchbrew/` the Wear OS app · phone relay in
  `core-engine/.../data/watch/` — section 12.
- `docs/` — `design/` (per-surface specs incl. `agentic-ide.md`, `information-architecture.md`),
  `handoff/hyle-extraction.md`, **this file**.
- `apk-dist` branch — the installable `fonebrew-sd.apk` (the older `fonebrew-sd.apk` name above is the
  pre-rename file) and, once published, `fonebrew-watch.apk`; the two are always rebuilt together from
  one container so the debug signatures match (section 12, "The signing trap").

---

## 11. Parked substrate (dated)
Built + JVM-tested code with no caller yet, per the owner's standing decision: **park with
honesty, do not cut.** Re-verified 2026-09-15 against `core-engine/src/main/java/dev/fonebrew/`;
each item's KDoc carries the same date and names the same awaited driver. When a later lane wires
one of these up, update its KDoc (drop the PARKED line) instead of leaving it stale here.

**`di/AppContainer.kt` seams (lazy `by lazy`, unread by anything outside the container):**
- `workspaceJournal` / `localWorkspaceProvider` — Workspace Kernel (WP-3). Awaits a Develop-tab
  workspace surface (file browser/editor over an open repo).
- `workspaceSearchIndex` — Workspace Kernel lexical search (WP-6). Awaits the same surface.
- `semanticSearchProvider` — stays `DisabledSemanticSearchProvider` (an `object`, not lazified —
  no construction to defer). Awaits the real on-device embedder replacing `PlaceholderEmbedder`
  (owner-blocked, §4 below).
- `secretHandleBroker` — WP-4 reference (non-Keystore) broker. Awaits a real
  `security/KeystoreSecret.kt`-backed `SecretHandleBroker`.
- `conversationsSource` — Conversations room source (Doc 02). Awaits a
  `ConversationsViewModel`/room mount.
- `modelCatalogUpdater` — **no longer parked (2026-12-22):** "This list" at the foot of both
  on-device shelves says how old the list is and fetches the newest, after asking to go online.
- `issueBoardRepo` — awaits the Project-room Kanban board surface (`docs/design/
  project-management.md`).
- `scaffoldPublishRepo` — awaits the IDE-last-mile "publish scaffold" confirm-before-network
  action.

**Whole/partial domain packages:**
- `domain.material` — fully parked (`MaterialClass`/`Provenance`). Awaits the Hyle
  reflective/radiant renderer that consumes it.
- `domain.pm` — fully parked (`IssueBoard.kt`/`IssueBoardApi.kt`). Same Kanban-board surface as
  `issueBoardRepo` above; `RepoWorkLoop`'s use of `BoardCard` doesn't count as live (see below).
- `domain.integrations` — fully parked (`AssayImportLane`, `CsAppImportLane`, `SarifResults`,
  `ImportReceiptBuilder`). Zero consumers anywhere in this repo, not just no UI. Awaits an
  import-pipeline UI (validate → preview → import) for an Assay/CSApp source.
- `domain.language` — **no longer fully parked (Wave 5, §18):** `LspSessionMachine`, `DiagnosticsOwnership`, `LanguageUriMapper` now have a consumer (`LspClient`); `DapSessionMachine` and `ToolchainDeliveryLegality` remain parked. Original note: (`DapSessionMachine`, `DiagnosticsOwnership`,
  `LanguageUriMapper`, `LspSessionMachine`, `ToolchainDeliveryLegality`). Awaits an owner decision
  on which LSP host to run against on a phone.
- `domain.workspace` — parked (see the Workspace Kernel seams above); its members only
  cross-reference each other, no `ui/` or external `data/` reader.
- `domain.ide` — **mixed**: `CommitAnchor` is live (minted by `data/AgentRepoRunner.kt` on every
  agent commit, reachable from `ui/develop/DevelopRoom.kt`). `RepoWorkLoop` is parked-pending-
  unification — it self-documents having no live caller (own KDoc + `RepoWorkResult.commitAnchor`
  doc); the live agentic-repo path is `data/AgentRepoRunner.kt`, doing the same
  read→propose→review→commit shape as a separate, already-wired implementation. Reconciling the
  two is a named follow-up. `ProjectScaffold`/`ScaffoldPublishApi` are parked with
  `scaffoldPublishRepo` above.
- `domain.authority` — **mixed**: `AuthorityEngine`/`AuditedAuthorityEngine`/`CapabilityRegistry`
  are live — no `ui/` file imports `domain.authority` directly, but they're reached via
  `data/execution/RunSessionDriver.kt` (built from `AppContainer`'s `grantStore`/
  `authorityEngine`/`localExecutionProvider`/`localUserPrincipal`), called from
  `ui/develop/RunFacet.kt` — the Develop → Run authority gate is real. `SecretHandleBroker`/
  `InMemorySecretHandleBroker` (see `secretHandleBroker` above) and `SecretRedactionScanner`
  remain genuinely parked.
- `domain.device.broker` — **mixed**: `WrongBoardPreflight` is live (Direct-USB flashing,
  "This phone USB", agentic-ide #4 — used by `data/device/UsbFlasher.kt` from
  `ui/develop/DevelopRoom.kt`). `DeviceBroker`, `DeviceConnectionMachine`, and
  `FlashOperationDriver` are parked, awaiting the reference-board conformance pass
  `docs/DEVICE_GATE_CHECKLIST.md` names (owner-run; no device/board in this build environment).

**Audit correction (2026-09-15):** an earlier pass flagged `domain.net` (`OperationWorker`) and
the `localExecutionProvider`/`localUserPrincipal`/`principalStore` `AppContainer` seams as unread.
Re-verified: `OperationWorker` is live via `ui/loops/LoopRoom.kt`'s Loop-push retry queue, and the
authority trio is live via the same `RunSessionDriver`/`RunFacet` chain as `domain.authority`
above. None of the four are parked; nothing was changed for them here.

---

## 12. WatchBrew v1 — the wrist surface (2026-10-14)

Design (ratified-by-default; every DECIDED line is an owner-overridable engineering call):
`docs/design/watchbrew.md`. Device checklist: `docs/watch/OWNER_VERIFY.md` (every box unchecked). Not
Studio's "Watch" feature — same word, nothing shared.

**What exists (three pieces, one repo).** `:watch-bridge` (pure-Kotlin wire contract: versioned envelope,
org.json codecs, Data Layer paths, length-prefixed reply-stream framing) · `:core-engine` `data/watch/`
(phone relay: `WearRelayService` + `WearRelayPresenter`; the engine path, the one message tree, `TaskStore`
and the run ledger are reached through it; lazy DI seam in `AppContainer`) · `:watchbrew` (Wear OS app: Ask,
Tasks, Loops, one Tile, one complication; depends only on `:watch-bridge`, never `:core-engine`, no
network permission, no key). Transport is the Wearable Data Layer: device-local pair transport, not telemetry.

**Machine-verified (JVM gate, run 2026-10-14 against `0bcfeb5`, unpiped, every test task re-executed
with `--rerun`, exit 0):**

| Task | Tests | Failures / errors | Skipped |
|---|---|---|---|
| `:core-engine:testFullDebugUnitTest` | 2923 | 0 / 0 | 1 |
| `:core-engine:testPlayDebugUnitTest` | 2923 | 0 / 0 | 1 |
| `:watch-bridge:test` | 118 | 0 / 0 | 0 |
| `:watchbrew:testFullDebugUnitTest` | 202 | 0 / 0 | 0 |
| `:watchbrew:testPlayDebugUnitTest` | 202 | 0 / 0 | 0 |
| `:core-engine:checkLicense` | green | n/a | n/a |

(`:watchbrew:checkLicense` and `:watchbrew:assemble{Full,Play}Debug` were also run and are green, but are
**not** in the CI gate. Counts are a dated snapshot, not a contract: re-run the gate for the live number.)
What those cover: the contract
codecs (round-trip, malformed/truncated/fuzzed input, version handshake, usage invariants), the relay
presenter and turn runner (request to action, chunk stream, snapshot assembly, toggle application), the
watch presenters and reducers (connection state machine, reply accumulation, task reduction, loop/spend,
tile and complication derivation, virtual-time watchdogs), and module guards (dependency law, no network
code, applicationId parity with the phone, brand-asset parity, the colour-blind glyph rule). CI now runs
the three WatchBrew tasks alongside the core gate (`.github/workflows/ci.yml`, retry loop unchanged).

**Owner-verified only — nothing here has run on a watch, an emulator or a paired phone:** pairing and
Data Layer delivery between the real pair; RemoteInput / voice; streaming feel and whether a long reply
survives inside the listener-service callback; whether Android lets a Data Layer callback start the
generation foreground service with the phone backgrounded; a wrist Ask arriving while the phone's own chat
is generating on the one local engine; how the Compose screens, the Tile (vector glyphs through
ProtoLayout) and the complication actually render; and battery over a day.

**As-built behaviour worth knowing (so it is not discovered as a surprise):**
- **On-device answers only.** The v1 relay resolves the model through the phone's `DefaultModelPolicy`,
  which never resolves cloud (binding rule 2). The cloud path and the watched-object glyph on the wrist
  are built and tested with a cloud-shaped fake, but a real wrist Ask cannot be answered by the cloud
  until a per-use opt-in exists ("wrist cloud opt-in", a named, not-started follow-up needing an owner
  decision). So the watched glyph is **not** verifiable on a device today (OWNER_VERIFY section 2).
- **The phone never pushes.** It answers the watch (sync on watch resume / "Check again", a snapshot after
  each toggle). A task or loop run changing on the phone is not seen on the wrist until the watch next
  syncs; loops are point-in-time snapshots labelled with their age, and the complication updates only when
  a snapshot arrives. Push-on-change is not built.
- A relayed turn is an ordinary append-only turn in a visibly named "Wrist · WatchBrew" conversation,
  tagged `via=watchbrew` at insert time; nothing is written retroactively.

**The signing trap.** The Data Layer delivers only between a phone app and a watch app with the same
applicationId **and** the same signing key (`full` = `dev.fonebrew.full`, `play` = `dev.fonebrew`). Debug builds
are signed by the building machine's debug keystore, so `fonebrew-watch.apk` and `fonebrew-sd.apk` must be
rebuilt together from one container in one session and published to `apk-dist` together; one refreshed
alone (or one from CI and one from a laptop) installs cleanly and then never talks. Check with
`apksigner verify --print-certs` on both (identical SHA-256 digests). Neither APK has been published to
`apk-dist` by this wave (the phone's native cross-compile was not attempted here, and the container has no
CMake installed); the first pair there must be built together.

**Deferred (named follow-ups, none started):** wrist cloud opt-in; push-on-change; a Hyle wear target
(Hyle repo; today the colour tokens are a pinned copy); R8 shrinking (25.0 MB to a trial 3.4 MB, held for an
on-device smoke pass); ambient / always-on rendering; tile-carousel preview art; a GMS-free BLE transport;
gating `:watchbrew:checkLicense` in CI; Apple Watch (gated on the owner verifying a real Wear OS device,
then on an iOS host; design doc section 5).

---

## 13. Home-screen widgets (2026-11-04)

Owner ask (constellation-wide): at least five home-screen widgets per app, each in several sizes, usable
by any Android launcher. Spec and owner-verify list: `docs/widgets.md`.

**What exists.** Six standard App Widgets in `:core-engine` (`dev.fonebrew.widget`), so both flavors and,
after its next `core` bump, Studio get them: **Next up** (tasks: overdue and due-today first, then the
To-do order), **Model** (loading / generating / ready, and the active model with ⌂ On-device or ☁ Cloud ·
watched), **Model downloads** (progress, paused, failed), **Agent review** (changes waiting for review,
with provenance), **Loop runs** (latest runs and recorded spend, the same assembly the watch uses), and
**Quick start** (New chat, Tasks, Agent, Loops, Models, Chats). Each has three or four size layouts sent as
one size-mapped `RemoteViews`; updates are pushed from the stores (`WidgetUpdates`), never polled. Two
small process-scoped mirrors made this honest: `GenerationStatus` (the chat mirrors its `GenPhase`, and
where an image / 3D / Council turn really runs, so cloud work is always marked) and `AgentReviewHolder`
(the Agent tab mirrors its run and pending proposal; the proposal itself stays in the tab, as before). No
conversation text, typed input, file path or key reaches the home screen; a task converted from a chat
turn shows with its title hidden. No new permission, dependency or network path. The Aarso mirror has no
widget (it ships inert).

**Machine-verified (2026-11-04, JVM only):** `:core-engine:test{Full,Play}DebugUnitTest` 2,990 tests each,
0 failures, 1 skipped (2,925 before; +65 widget tests, 7 of them from the review pass that fixed cloud
provenance on the Model and Agent review widgets, kept the agent proposal in the Agent tab, and fixed pad
sizes and clipping), `:core-engine:checkLicense`, `:app:process{Full,Play}DebugResources` and both flavors'
`:core-engine` Kotlin compile green.

**Owner-verified only — nothing has been seen on a phone or a launcher:** rendering, resizing, previews,
glyph fonts, day/night, taps in both interaction modes, TalkBack, the due-boundary alarm, and OEM battery
managers (`docs/widgets.md`, Owner-verify).

**Integrated into the dev branch 2026-11-26 (wave 2, lane W4; design note `docs/design/widgets-integration.md`).**
Open core PR #26 merged `--no-ff`; the three conflicts (`ChatViewModel`, `DevelopRoom`, `RegularShell`) kept
both sides. One behaviour change on top, from the privacy review: the two widget fields that are the user's
own words, **task titles (Next up)** and **loop + step names (Loop runs)**, are **off the home screen by
default** and each has its own switch in Settings > Global (`WidgetPrivacyStore`, default OFF, unreadable
storage also OFF). Hidden rows read "Task (title hidden here)" / "Loop run (name hidden here)" and still
carry due words, state glyphs, counts and spend. Chat-derived task titles stay hidden regardless. The six
widgets are **OWNER-UNVERIFIED on a device or launcher**, including the new switches (do they flip a placed
widget at once; do hidden rows read sensibly at 2x1).

---

## 14. Desktop replacement — Wave 1: editor and Git on the phone (2026-11-29)

Plan of record: `docs/plans/desktop-replacement/` (brief: `EXECUTION_BRIEF.md`; ledger: `PROGRESS.md`).
Status of everything below: **implemented_unverified** — JVM, real-`git http-backend` and emulator-compile
evidence only; nothing here has been used on a phone.

**What exists now (Develop → Project, the first Develop tab):**
- **Projects** are Git working trees in app-private storage (`filesDir/projects/trees/<generated-dir>`),
  listed by `ProjectRegistry`. All file access goes through the small `ProjectWorkspace` port
  (`domain/project`, adapter `data/project/PrivateProjectWorkspace`): relative paths only, content-digest
  compare-and-set saves, `.git` protected, symlink escape refused. It is not a file manager and there is no
  all-files access; a Fylz-backed adapter is backlog.
- **Git** (`ProjectGit`, over the clean-room engine; no JGit): clone with recursive pinned submodules
  (checked out as nested `.git` directories — the engine refuses `.git` files), status with ahead/behind,
  stage/unstage/discard, commit (never under an invented identity), branches, fetch/pull/push. A pull that
  **diverges merges**: clean → merge commit; conflicting → a conflict state in `.git` (ours/theirs/base per
  region, whole-file or per-region choices, continue, abort) that survives process death.
- **Access** (`GitAccessStore`, Keystore-encrypted): HTTPS logins per exact host (and port, when one is given), SSH private keys (paste;
  optionally bound to hosts), commit identity. SSH host keys are trusted only when pinned in the existing
  known-hosts record; an unknown or **changed** key is refused and shown with its fingerprint(s) for the user
  to decide — no credential is sent before that.
- **Editor**: `DocumentSession` on the existing editor engine (rope buffer, encoding/BOM/line endings
  preserved, undo/redo). One save path: compare-and-set against the revision the buffer started from;
  external changes (terminal, pull, agent) are detected on resume and on save, never overwritten silently;
  unsaved text is journaled (`FileDraftJournal`) and offered back after a crash. Ctrl+S saves.
- **Agent**: the same agent loop over the project (`ProjectAgentRepo`), hunks applied through the same
  buffer/save path (`ProjectEditApplier`), and `git_status/stage/commit/pull/push` registered into the same
  tool registry, so the per-class consent policy asks before every write or network call. Discard,
  force-push and abort are not offered to the agent. (Dispatch-time authority/receipts for these calls is F05,
  Wave 2.)
- **Terminal (S03)**: the grid draws whole graphemes and wide characters once (`TerminalRowLayout`), a
  focused grid takes hardware keys through `KeyEncoder` (Ctrl+K stays with the app, Ctrl+Shift+V pastes), and
  mouse events are reported only while the program asked for them.

**Evidence:** `ProjectGitFlowTest` runs clone → edit → stage → commit → push → remote divergence → pull →
conflict → resolve → continue → push against a real `git http-backend` with the git CLI as oracle (`fsck`,
server-side parents and content), plus abort, clean merge, fast-forward protection, branches and a pinned
submodule. Emulator smoke additionally renders the Project tab and runs the workspace + Git engine on the
Android runtime. **Not verified:** touch feel, IME, real network/SSH hosts, TalkBack, large repositories.


---

## 15. Desktop replacement — Wave 2: run things (2026-12-02)

Status of everything below: **implemented_unverified** (JVM with a real POSIX shell, real `git`/`tar`/compilers, and CI; nothing has run on a phone or in a real Termux).

- **Termux layer** (`domain/runtime/termux`): paths normalised against the known Termux prefix (no `eval`, `$PREFIX`/`~` expanded by us), argv-safe job protocol, collision-proof correlation (128-bit ids + nonce, PendingIntent made unique by data URI and counter), the plugin's `err` channel (Activity.RESULT_OK == -1 means the plugin ran) kept separate from the command's exit status.
- **Providers**: `TermuxExecutionProvider` (live output, confirmed cancel, unknown-not-failed, reattach after app restart via `RunJournal`) and a rewritten `LocalProcessExecutionProvider` (Android shell, drain-while-running, bounded spool, confirmed cancel).
- **One guarded launch path** (`GuardedLauncher`): authority is evaluated at every dispatch under the caller's own principal; agent and Loops are separate from the user; watched targets start only with a confirmation for the exact prompt just issued; receipts are persisted by the launcher. A source-scan test keeps screens from starting Termux or providers directly.
- **Develop → Audit → Run** (`RunPanel`): pick This phone / Termux / SSH / CI, pick a project, run in its files, live output, stop, write-back summary, reattach to recent runs. `Allow the agent` is explicit and per target, and lasts a day. A Loop's commands are allowed one by one, where the Loop is started or given a time.
- **Agent/Loop**: `run_command` as an agent tool (per-call consent + the agent's own grant) and as a Loop tool (`ToolSideEffect.EXECUTE`: listed whole on the run-start sheet; the yes is kept per loop and per exact command, project and place in `LoopCommandYes`, and checked before the first step). Command output is delimited as untrusted data.
- **Recipes**: Python (venv + native package), TypeScript (build/test/serve + in-app loopback preview), C, Rust — with fixture projects under `assets/recipes/`; toolchain state lives in a per-project directory (`$FONEBREW_ENV`) that survives re-mirroring.
- **Persisted state**: run journal, drafts and project list are versioned JSON files with tolerant readers; Room is unchanged (v11 on main and on the merge), so there is no migration in this wave.
- **Ported compile-only** (no new work): Kindle setup, Workdeck. Dropped from the donor and recorded in PROGRESS: SAF mirror, workspace handoff/coordinator, Windows-compat bridge, browser harness.

## 16. Desktop replacement — Wave 3: cloud builds and self-maintenance (2026-12-04)

Status of everything below: **implemented_unverified** (JVM tests and CI; nothing has run on a phone or against a real Actions run).

- **I06 + I08** (built by the parallel lane, merged here): Actions dispatch correlated to the exact request (nonce, actor, workflow, ref, source SHA), durable reconnect journal, typed and hash-verified artifact retrieval into app-private storage with system-picker export. Publisher authenticity is **not** verified; integrity and compatibility are.
- **I09**: `InstallGate`/`SelfBuild` judge an APK from the file itself before the one system-installer launch point; upgrade only for same package + same signing key + newer version; a phone/watch pair must share application ID and key; `-Pfonebrew.stableSigning=true` signs with the stable key and never falls back; `self-build.yml` builds, tests and signs phone + watch for both flavors from a phone-dispatched, correlated run and never publishes.
- **Honest gaps**: the first stable-signed install replaces an app signed with another key (data lost unless exported); the workflow needs four signing secrets; none of it has run for real. One local full-suite run failed once on `GitCheckIgnoreInteropTest` (`git init` killed, exit 137); cause not established, passes in isolation (see PROGRESS.md).

## 17. Desktop replacement — Wave 4: the Flipper loop (2026-12-04)

Status of everything below: **implemented_unverified** (JVM tests and CI; no Flipper, USB port or real Actions run was available). Pinned to official firmware **1.5.1**, RPC **0.25**, app SDK API **88.2**, f7.

- **Transport, identity, RPC (parallel lane, merged here):** lossless CDC reads/writes with bounded stalls and detach handling; a Flipper is identified by an actual `device_info` reply on the same permissioned link, never by VID/PID alone (both STM32 IDs are shared); a pinned protobuf RPC session with framing, command IDs, `has_next` and status handling; `flipper-build.yml` builds a pinned reference `.fap` and a firmware update package with a manifest.
- **Main lane:** Storage/App/Update RPC with vectors from the pinned schemas; a Flipper serial console on the existing terminal (one device lease: console, RPC and update never share the link); `.fap` deploy with temp-write, MD5 compare, replace, launch/stop that report only what was observed, and a device-error read; firmware update that unpacks the `.tgz` on the phone, stages and MD5-checks each file, requests the update and verifies it only by a **new** attachment reporting the expected firmware; `FlipperLoopRecipe` (build → fetch → validate → deploy → launch) over injected ports.
- **Honest gaps:** the full Loop has no UI entry point yet; the console is Flipper-only (no generic serial console); five protocol assumptions that need a real device are listed in PROGRESS.md (app start by path, remote exit support, update layout, idle-vs-detach wording, MD5 as the device's only digest). Integrity checks do not establish who published an app or firmware.

## 18. Desktop replacement — Wave 5: panes, display access, language server, status (2026-12-05)

Status: **implemented_unverified** (JVM tests and CI; no phone, external display, keyboard, TalkBack or language-server install was available).

- **S02 docked panes.** `domain/layout/Workbench` is one controller over the existing `PaneLayout` model (editor, terminal, problems) with resize, split, close, maximise, focus, undo and per-display persistence; the Develop → **Workbench** tab renders it (`ui/layout/DockedWorkbench`). The terminal pane is the same live session as the Terminal tab. PR #22 was a porting-plan doc plus `PointerLayoutMachine`; nothing from it was kept as a second layout machine.
- **S10 (phone + external display only).** Keyboard shortcuts, focus routing, context menus, TalkBack labels and per-display layouts live in the Workbench UI; the layout is stored per display fingerprint so attach/detach restores the right one. Kindle/Workdeck were not touched.
- **L14 language server.** `LspClient` (framing, handshake, versioned full-text sync, pushed diagnostics with stale-drop, completion call, crash detection, restart with document replay) over a transport; `ProcessLspTransport` runs a command the user types in the project folder; Develop → Workbench → Problems pane shows diagnostics. **No server ships.** How `pylsp` or `typescript-language-server` gets onto the phone (Termux, bundled runtime) is undecided. Tested against an in-memory fake and a real stdio Python stub, not a real server. No completion UI; the debugger is backlog.
- **Status tab.** Develop → **Status** lists what works, where it runs and how far it was checked (`domain/layout/Capabilities`). Nothing is marked device-verified. S01/R03 are only partly covered: the list is hand-written, not a versioned evidence matrix that downgrades stale evidence.

---

## 19. No Google in the open build, and a list of every connection (2026-12-22)

- **ML Kit is gone from every build.** Words in pictures (scans, photos, the screen) are read by Tesseract 5 in
  a new module, `:textengine`, built from source with its English data bundled. Checked on the JVM's host with
  drawn text and on the CI emulator; reading quality on real photos is owner-verified.
- **A third flavor, `foss`** (`dev.fonebrew.foss`): the sideload build without Gemini Nano and the watch link.
  Google-only code is in `core-engine/src/google`. Gates and what is left for F-Droid: `docs/fdroid.md`.
- **What leaves this phone**: `domain/privacy/NetworkUses.kt` is the one list; the page in Settings, About and
  `docs/network.md` are written from it, and `NetworkUsesTest` fails when code that can open a connection isn't
  on it. `NothingLeavesTest` reads Android's own byte count on the emulator.
- **Reproducible builds**: settings, script and the two-machine CI comparison are in `docs/reproducible-builds.md`.
- Onboarding no longer asks Android about Gemini Nano by itself (that can start a download); it waits for a tap.

## 20. Chats, completed (2026-12-22)

Suggested names, tags and groups; incognito chats; a most-it-may-spend for one chat; free cloud allowances in the
owner's order; versions side by side with a note on what a branch came to; picking up after Android closes the app; and
how sure a cloud model was, where it says. What each does and the defaults taken: `docs/design/chats-completion.md`.
Checked on the JVM and the CI emulator with a stand-in model; a real phone, a real local model and real providers are owner-verified.

## 21. After the strict review (2026-12-30)

- **Android's limit on background work.** Android 15 gives an app about six hours a day of it. Running out now pauses
  downloads, loops and the agent, says so, and goes on when the app is next open. Waiting for a yes lets go after ten minutes.
- **The agent's run outlives the app.** Its last run, its changes and its record are in `projects/agent-run.json`, so
  they can still be looked at and kept, and a run that was cut off can go on.
- **What the agent only suggests outlives the page and the app** (`data/AgentWork.kt`, `data/ProjectSuggestions.kt`). It waits in
  `agent/suggestion.json` and `projects/suggestions/`, and each file has to read as the agent read it before anything is written or sent.
- **The Agent tab keeps the spending rule** of projects and loops: a cloud run needs a limit, or "No limit" said.
- **An image is made by whoever the line above the box names.** A provider has to be picked, and its images carry the cloud mark.
- **Questions show the whole answer.** A push shows the address, branch and commits, and a repeated question says why.
- **Tests on this phone alone** run inside Fonebrew with its reach, so changed code is asked about before each run.
- **A project saves to a file and opens from one** (`domain/project/ProjectZip.kt`), history included. Hooks, programs
  named in settings and sign-ins never come in with it. The copy of everything else says which projects it left out.
- **Setting up Termux** is led step by step (`domain/runtime/termux/TermuxSetup.kt`). Before this nothing asked for the permission.
- **The two store texts are one text**, held together by `StoreTextTest`.

A second strict reading found twelve more, all fixed: images say when they go to a provider and one is picked; the Agent tab
keeps to a spending limit; suggestions are kept on disk; what a project had installed in Termux stays for the next run; a server
at home works over http, and only there; chats aren't sent to a repository others can read without asking; a copy holds
everything a person made (`CopyHoldsEverythingTest`); everything the agent changed can be put back at once, what commands
changed is in the review (`CommandTraces`), and it commits only on its own branch; a chat no longer cuts the agent off or
answers for it with another model (`LoadedModelSlot.withModel`). Projects now keep to their `.gitignore`.

A third reading found nine more, fixed as well: no piece of an answer is lost when the screen is busy, and what had come stays when
one breaks off; several models at once include a cloud one only when it was turned on, and say so; prices are for a million
tokens with decimals and limits follow the currency; a model file can be added from the phone; one guard keeps every service's
start and stop in order; a loop's commands are allowed one by one and the yes is kept; a cloud model gets a file that may hold a
key only after a yes (`PrivateFiles`); the agent's branch can be brought into yours, and a branch of the Git host opened.

A fourth reading, mostly of older parts, found eight. Fixed: SSH uses the app's own cryptography, because Android's lacks what
today's servers ask for (`SshSecurity`); a copied chat opens at its end; words in the box survive a share, a refused send and a
restart; a shared picture is attached; photos are turned upright before anything reads them; a remote terminal that ends says so
and hangs up; search knows the names chats were given and opens the branch that holds the words. Left for the owner: whether a
chat can be deleted. Archived chats now say what archiving doesn't do.

A fifth reading found six, fixed: the check for keys knows the shapes services give out and settings without quotes, and says so when
nobody can be asked (`KeyShapes`, `PrivateFiles`); Stop ends a summary; a 3D object a service is still making is looked for again
instead of being given up (`Object3dProviderStore.Making`); builds on a Git host start any workflow that may be started by hand,
not only one that takes the app's mark; the terminal has the keys a phone lacks; a paused download is over before it goes on, and
what arrives is checked against the host's fingerprint where there is one.

A sixth reading found four, fixed: a summary that fails leaves an excerpt again, while a stopped one still starts nothing
(`SummaryRoom` keeps it to what the model can read); an answer that ended at its length, at the edge of what the model holds or
under a provider's own rules is kept and says so (`GeneratedToken.cut`, `CutShort`), and one with no words is an error; deleting
a project names the new files nobody committed (`OnlyHere`); and what changed in a file can be read before it is committed or
dropped (`ProjectGit.changeOf`). With them: a question put differently has its documents back, reading done for loops and search
is in the usage record, suggested loops outlive a look elsewhere, a refused commit keeps its message, and what a command prints
is looked through for keys before a cloud model sees it.

A seventh reading found seven, fixed: stopping a model on this phone never holds the screen up, ends inside a batch, and the next
answer waits until the last one has let go (`LlamaCppEngine`, `llama_jni.cpp`); OpenAI's own models are asked in the words they
take, and a server that refuses how it was asked is asked plainly (`AskingStyle`); a picture or object made in a chat no longer
goes out as an empty message (`forModel`); trying again asks whoever answered, never the text model for a picture; only the
newest three snapshots of what a model had read stay, and none when room is short (`KvCacheStore`); two voices never share a
name; pictures and 3D objects have ways out of the app (`MadeFiles`).

An eighth reading, by two readers with half the app each, found twelve, fixed: the lens in the Git host browser reads with a model
on this phone or not at all, since it reads as it is moved; what is written there is committed on every kind of host, only over the
version that was opened, and is asked about before it is lost (`GitFileCommit`); a prompt never starts from a snapshot's memory with
the last run's words beside it (`llama_jni.cpp`); the next question is asked with what several voices said (`Voices`); a chat is
shortened with its last four messages word for word, shows how far it is and can be stopped; a provider that doesn't say how much
its models read isn't taken for a small one; what Gemini thinks first is counted; loops are sent when asked and say how it went;
builds of a private repository are fetched with its token, which goes to that host alone; and a file a run made and took away again
doesn't stand in the way of its commit. With them: a lock left by an app that was closed is taken away, keys with a passphrase work
for SSH, a clone goes on in the background, half a saved file is removed, and deleting a model is asked about.

A ninth reading found nothing critical and five serious faults, fixed: a cloud service that streams `"content":null` no longer puts
the word null in an answer (`JsonWords`); somebody whose only model is in the cloud is offered it by name at every start, and "Use my
own key" opens the place where a key goes in; a text too long for the model is called that, with a way on that works; a Termux run is
remembered with what was copied for it, so its files come back also after Android closed the app (`AwayRuns`, `ProjectRunner.takeUp`);
and switching or closing a terminal where something runs asks first. With them: loops changed on two phones both stay
(`LoopSync.move`), one project inside another that can't be reached doesn't undo a clone, a list of builds says why it is empty,
Stop also stops the command the agent is waiting for, a pull without a name set doesn't start, putting an agent's changes away is
asked about, publishing goes on when its page is left, downloads that were under way show again after a restart, and the floating
bubble carries Fonebrew's own mark.

A tenth reading found nothing critical and six serious faults, fixed: a command on a machine reached over SSH runs once, however
many look on, and a lost connection says that it isn't known how it ended (`SshExecutionProvider`); two phones that meet for the
first time keep both versions of a loop, except where one has only what came with the app; a Termux run that ended by itself while
the app was closed is not called timed out; what can't come back from Termux stays there for a day, and it is said where; and a
chat that is too long is offered the way on that works, which goes away once it was taken. With them: "Ask again" asks all the
voices again, stopped answers count towards a month's limit, a picture that may have been paid for isn't asked for twice without a
word, commits name the files that Git ignores, and tests an agent runs have half an hour.

An eleventh reading found nothing critical and six serious faults, fixed: a swipe or a drag no longer writes an older version of a
to-do back (`TaskStore.change`); while a service still makes a 3D object, Fonebrew offers to look and not to ask, and pay, again; a
machine that can't be reached over SSH is an answer and not the end of the app; a loop brought in from the Git host while it was
open in the editor is saved beside, never over (`KeptDraft.base`); "All mine" and "All theirs" settle the places that clash and
leave the rest of the file; and a project inside a project that couldn't be cloned keeps its empty folder, is named, and can be
fetched later. With them: deleting a to-do can be undone, Tidy up doesn't call a chat tidy that nobody read, and a Termux run says
which files it didn't have.

A twelfth reading found nothing critical, nothing serious in the chats and two serious faults in the projects, fixed: what was
changed or committed inside a project within a project (a Git submodule) is said wherever the project says how it stands, and before
it is deleted (`ProjectStatus.inner`), and a pull or another branch brings such projects along, except one with work of its own
(`ProjectGit.innerFollow`); a workflow run that can't start says which of the reasons it is, and Gitea, where every run was refused,
isn't offered. Also: a run started from the Run panel goes on when its page is left; putting everything back leaves an empty file
empty; a refused sign-in, an unknown machine and a machine whose key changed each say so; asking again about a photo needs a model
that sees; a 3D object or a picture that the phone has no room for is said to be made and not kept, and never half kept; shortening
reads a message that is too long by its beginning and end, and leaves one alone that no model shortened; a copy of a chat brings what
several voices said; tidying up no longer pays twice for a chat and goes on past those it had nothing for.

A thirteenth reading found nothing critical, one serious fault in the chats and three in the projects, fixed: a second try that comes
to nothing (no network, a refused key, Stop) goes back to the first answer and no longer hides it; a terminal that is still
connecting can be left for another without locking; a branch with a submodule can be left and opened again, or brought in, and a
submodule's files can't be put in as the outer project's own; and what the Run panel started goes on, and stays to be seen, when its
page is left (`PanelRun`). Also: a clash over a submodule's version can be settled; the agent hears which inner projects didn't
follow; Stop in the middle of a switch shows the branch that is open; a copy of a shortened chat is short as well (`CopiedRun`); the
3D service is named and can be picked; and a failed download says that Delete takes what arrived.

A fourteenth reading found nothing critical and two serious faults, fixed: on a full phone the search index waits for the next change
and no longer closes the app, and connecting a Git host, or opening its builds, without a connection or with a mistyped address says
so and no longer closes it either. Also: a search for several words finds each of them in the chat it opens; "Try again" on a command
asks first and stays in its chat; a video that isn't started leaves nothing behind; a run that can't be heard any more can be let go;
a loop that ran by itself says why it stopped; a loop that couldn't be kept keeps its draft; and flashing a board goes on when its
page is left. Left as they are: a loop's spending is entered when the run ends, so one that Android cuts off is missing from the
totals, and a scheduled loop that reads a page asks for its yes each time.

A fifteenth reading found nothing critical and five serious faults, fixed. Four of them came from a full phone or a stopped job: an
answer that arrives when there is no room to keep it waits, comes back once there is, and isn't asked for or paid for twice; whatever
else can't be written down on a full phone is said and no longer closes the app; a run that can't be written down doesn't start, and
says so; and deleting a half-made copy of a project, or emptying the trash, never follows a link out of it. A 3D object that is made
but can't be kept is fetched again from its service for nothing. Also: a loop that couldn't be kept says so on its page; flashing a
board and publishing changes show how they stand when their page is opened again; a machine's door number is checked before it is
kept; the question about a machine's key names the machine, and belongs only to the connection that asked it; a name with a backslash
is refused; and finding in a chat starts again when another chat comes up.

A sixteenth reading found nothing critical and four serious faults, all older than the last fixes, and fixed: a new chat is answered as
Settings says at once, and a chat that is opened is answered as it was, so several models never carry over into another chat;
"Compiled" and "Uploaded" are said only when the tool ended well, and `~/` works in a path on another machine; the address a Git host
gives for SSH (`git@host:you/repo.git`) is taken; and after a run in Termux the panel says what became of the files. Also: a text file
shared from another app is read in; opening a picture opens its chat afresh; loops that couldn't be kept say so where one looks; a full
phone is no longer called a broken connection during a clone; a deleted project takes the agent's last run with it; where a change was
published is still there after its page was left; a zip made on a Mac is one project; and saying no to a machine's key says that.

A seventeenth reading found nothing critical and five serious faults, fixed: a loop that waits for a yes no longer holds up the times
of the others; a project from one's own machine over SSH (`you@host:folder/repo`) can be pulled and pushed again after it was cloned;
signing in by SSH key says what is wrong with the key and never asks for a token; a file on a Git host that isn't UTF-8 text, or is too
large for the host to send its words, isn't opened, because saving it would have damaged it; and after "Close all" the terminal says
that it was closed. Also: a chat answered by several stays so after their answers were put together; a paid service picked for an
object isn't taken into another chat; a shared file is held to the same check as a shared picture; the sentence about locked screens
says what the phone's own setting decides; a command on another machine can be started only once at a time; emptying a file on a Git
host leaves it there, empty; and a wrong passphrase isn't blamed on the server.

For the eighteenth reading there were five readers with one part each, who went deeper. They found two critical and eleven serious faults, all of
them old, and all fixed. Critical: what the crash screen's Reset set aside was deleted at the second start after it; now it stays, is
offered at the next start and under Settings, and goes only when somebody says so (`SetAside`). And the end of a test's output that
somebody kept from the cloud could still reach the model by way of its next edit. Serious: a search with "or" in brackets closed the
app; the four loops every install starts with didn't do what they say, because a fork ran one branch and rounds weren't counted; voice
mode could listen while it showed that it was muted; built-in loops that somebody had changed didn't come back from a copy; the agent
got the middle of a long log in place of its end; publishing to GitHub took a script's right to run; a change that arrived in part was
called not published; words shared from another app were lost when the app had been closed; an SSH key that was saved again was never
used; an expired token in Settings stood in the way of a good one under Git access; and an http address was called a connection fault.
The smaller ones: pictures and objects no longer change who answers, a video can be asked for again, a paused download keeps saying
how much is there, a commit message survives a look at the files, the trash writes its note before it takes a file, half-made projects
are cleaned up, a merge settled by hand can be taken as it is, and command logs that nothing read are no longer kept.

The nineteenth reading, again five readers, found one critical and thirteen serious faults, all of them fixed. Critical: after a reset,
"Restore" on the crash screen put the old data back and deleted whatever had been made since. Everything a reset sets aside is now moved
out of that screen's reach at the next start, a second reset no longer hides the first, and the screen's words say what happens. Serious,
in loops: a new step was joined on after the end, the map could not be moved, a connection could not be removed, a loop could be timed with
no purpose, and every step read the whole transcript, which outgrew models on the phone (`LoopTranscript`, `MapSight`). Serious, in runs and
Git: Stop ended only the first process of a command (`ProcessTree`), a note that didn't fit on a full phone made a finished publish read as
failed, a clash in an ignored but tracked file could not be settled, and a branch that became a folder stopped every fetch. Serious, in chats:
what a model thought was missing from the chat's limit, "Let this phone choose" measured what would not be sent, and words that waited for that
choice were lost when Android closed the app. The smaller ones: a stopped answer that had said nothing yet is entered with what it cost, a model
that can't see is told that a photo was there, tool output is looked through for keys before a cloud step reads it, half-made clones are cleared,
and a first push to a repository that isn't empty says so.

The twentieth reading, one reader for what had just changed and one for the first week of an ordinary owner, found nothing critical, one
serious fault and six small ones, all fixed. Serious: after one photo in a chat, "Let this phone choose" no longer offered the phone. The
small ones: the line beside a clone or a pull showed names out of the code (`TransferWords`), a document picked and not sent was gone after a
look at another chat, a sum-up wasn't kept going when the app was left, a photo was passed over without a word when a 3D object was made, a
notice could stay up, and a branch that was merged and deleted at the host was called never pushed.

A twenty-first, short reading looked at those fixes and at the pages the last one had left out. It found the fixes sound, and two serious and six
small faults elsewhere, all fixed. Serious: the Agent page, opened again while a cloud model worked, named the model on the phone and a cost of
nothing; and a loop with Hindi, Persian or a joined emoji in it was saved to a file that no phone would open, while a key in it went out
unmentioned (`LoopPackageCodec.notToShare`). The small ones: a typed command was replaced by a guessed one, an incognito answer longer than the
screen couldn't be read as it came, a theme on a full phone closed the app, every letter typed on the Agent page asked the Git host again, and two
sentences about saving chats to a Git host said too little.

A twenty-second reading looked at that change and at Settings, to-dos, the library and the builds page. It found the change sound, and two
serious and six small faults, all fixed. Serious: a GitHub account that hides its address had its commits signed with the word null, because
that is what Android makes of an empty answer (everything a Git host says is now read with `words`, and without an address the host signs with the
token's owner); and a free allowance was told by a model's name, so a paid one could be booked as free and a free one be locked out
(`FreeTierMatch` goes by the server alone). The small ones: a typed command stays with its project, a build that broke off can be fetched again,
yesterday's count is gone in the morning, to-dos out of a copy can be moved, a repository picked with another token isn't kept, and a removed model
isn't shown as a row of letters.

A twenty-third reading found the change before it sound, and two serious faults in places it left alone: services that had moved on. OpenAI and Google have
shut the picture models Fonebrew came with, so one added in Settings could only fail; both have a current one now, Google's asked through
`generateContent`, and one added before is moved to it (`ImageProvider.brought`). Stability closed its picture service on 10 December 2026 and Comfy runs
its models with a key of its own, so the old one says so and its key is never sent there. Tripo was asked at Meshy's paths; it has its own address and
words now, and Meshy is asked in the shape that goes on after March 2027. Both make the shape without colours, and a text too long for them is
refused before it is sent. Small ones: a quick model on this phone (SDXL-Turbo) draws in 4 steps without guidance, a half download the host no longer
accepts starts again, a loop that failed says so on the watch, the speed test says that it ends an answer, and flashing a board says that nothing was
read back. None of the services has been asked with a real key.

Checked on the JVM and in CI. Android's limit, Termux's answer and the Android file pickers are owner-verified.
