# The Cost epic — what acting on advice actually costs

> **Epic, not a story.** A feature-family: model the *true*, multi-dimensional,
> risk-adjusted cost of a decision — including the cost of asking the model and the
> expected cost of the model being wrong. On-thesis: it makes the price of trusting AI
> **legible**, the model's own price included.

## The story that prompted it

A chat model advised salvaging a BlackBerry keyboard to attach to the RedMagic. What
the model's "≤ ₹500" estimate missed:

1. **Point estimate vs reality.** The seller wanted ₹1000. Truth is a *range*, not a
   number; confident point estimates lie.
2. **Transaction cost that recurs per attempt.** ₹250–300 to travel there and back —
   so going *back* to close at a better price nets the *same* total. Per-attempt costs
   don't amortise into the prize.
3. **The cost of being wrong.** ~₹3000 went on an apparatus that turned out unusable.
   Error has an expected value: `chance × impact`. It must be a first-class input, not
   a footnote.
4. **The cost of the advice itself** (the model's blind spot about itself): the tokens
   / money / time spent consulting, **plus** the expected cost of the advice being
   wrong — added as an explicit risk against the recommendation.

## Dimensions (kept separate — legibility)

| Axis | Holds | Notes |
|---|---|---|
| **Money** | infra + purchases | smallest unit (paise/cents) |
| **Time** | manpower + opportunity | minutes; "manpower abstracts to infra" via a rate |
| **Tokens** | the LLM I/O | the model's own cost — money via pricing, and the raw tokens |

They are never silently collapsed. A `Valuation` (value-of-an-hour, price-per-1k-tokens)
gives a single comparable figure shown *alongside* the breakdown, never instead of it.

## The model (built, headless, JVM-tested — `domain/cost/DecisionCost.kt`)

- `CostVector(moneyMinor, minutes, tokens)` — add + scale.
- `RiskedOutcome(label, chance, extra)` — the error EV term.
- `Decision(onSuccess, perAttempt, successChance, risks, adviceCost)`.
- `DecisionCost.forecast(d, maxAttempts)` → `CostForecast(expected, worst,
  expectedAttempts, successProbability, riskContribution)`. Attempts are geometric
  (attempt *k* happens iff the first *k−1* failed); the forecast returns a **band**
  (expected **and** worst case), because the lesson is that a point estimate lies.
- `LlmAdvice.cost(tokensIn, tokensOut, pricing, readingMinutes)` — the model's own cost.
- `Cost.toCostVector()` bridges the loop's internal `Cost` (council/Escalation) into a
  decision's advice cost — one cost language across the loop *and* the world.

The worked BlackBerry case forecasts **~₹2213 expected / ₹4750 worst** vs the naive
"₹500" — and that gap is the whole point.

## Sovereignty stance (binding)

The engine supplies the *framework*; it **never invents the numbers**. Chances, impacts,
and rates are user/observed inputs (a model may *propose* them, but they're shown as the
model's claim, with its own advice-cost and advice-error counted). Consistent with the
"don't default measurement methodology" rule (Issue #2): decision theory (expected value)
is standard, but the parameters are the user's.

## Prices, limits and the currency

- A price is what providers publish: an amount for a million tokens, with decimals, in the person's currency.
  `TokenPrice` keeps it as a whole number of millionths of the smallest unit, so nothing typed is rounded and no
  floating point is involved. Prices from before December 2026 (whole cents for a thousand tokens) are read by
  `PricingCodec` and written once in today's form, on the phone and out of an old copy.
- A blank is no price. A zero is not a price either: that a model is free is said with its own choice
  (`UsagePricing.FREE`), or a limit would look kept while it counted nothing.
- `Till` carries the parts of a cent. Every path that writes money goes through one, and what it has over is kept
  for each chat, for the agent and for loops (`PricingStore.till`), so many small requests add up.
- Money is typed and kept with the currency's own number of decimals (`MoneyText`): none for yen, three for dinars.
- Another currency takes off every price and limit typed in the old one, and says so first. No rate is looked up,
  and an amount is never relabelled. What was spent before stays in the ledger but is no longer added up
  (`LedgerMoney`), because rows don't name their currency.

## Where it connects

- **Loops / Escalation.** `Escalation` already gates a step by its `Cost`/`Budget`. The
  decision forecast is the same idea pointed at the *world*: an action's risk-adjusted
  cost, with the user as terminal authority over big spends.
- **LLM usage.** Token I/O (and, later, provider-reported usage) feeds `adviceCost`, so
  every recommendation can carry "and this cost N tokens / ₹X to produce."

## UI (RESOLVED — owner, 2026-09-06 — see `open-ux-decisions.md`, item G)

A wireframe **Cost facet** in the Develop room lets you enter a decision and read the
forecast. Whether Cost should also attach inline to a chat turn ("this advice cost X;
acting on it risks Y") **was** the open call — the owner ruled **G1-MODIFIED**: yes, but
only behind an intentional, **default-OFF** Settings toggle, not unconditionally on
(verbatim: *"Cost always visible has to be a toggle turned on intentionally as it takes up
screen space and will make the interface look more cluttered"*).

**2026-09-01 — accounting pipeline, last mile landed.** The Provider-pricing settings form
(per provider/model input+output rates + a fallback rate + a display-currency preference, all
over the already-wired `PricingStore`) now has UI, so a price shown anywhere is either
something the user actually typed or clearly labelled a placeholder — never invented, never
silently one or the other. `showCost` is on at all three mounted ledger-view call sites (the
chat Instruments panel, both Me·Myself·I usage cards), and a loop run's cloud steps price
through the same `PricingBook` path a chat turn uses (`GraphRunLedger`). **2026-09-01 correction:**
the sentence this note originally carried here overclaimed — it said this closed the
`estCostMinor = 0` hole "that used to swallow every loop's real spend." It didn't: a node with no
per-node model override (`LoopRoom`'s default authoring state) still executed on the run's
fallback model but priced through a resolver that returned `null` for it, so that step was
recorded as `UsagePricing.ON_DEVICE` regardless of real spend. That specific gap is now closed —
the resolver wired at `LoopRoom.kt` mirrors the same `?: fallback` resolution the generator itself
uses, pinned by `GraphRunLedgerTest`. The **honest remainder**: `LoopRoom`'s real run still does
not wire a `tokenCounter` into `GraphRunner` (see `docs/HANDOFF-CURRENT.md`'s P3 honesty note), so
every step today reports `estimated = true` no matter which model ran it — a live loop run's
ledger rows are still all `Tier.ON_DEVICE` / `estCostMinor = 0` in practice, until that counter
lands. This wave fixed the pricing *math* (`GraphRunLedger` + its resolver), not that remaining
plumbing gap. **Item G was still open at the time** — that wave was the facet + ledger-view
accounting getting real numbers, not a decision on whether a chat turn should carry its own
inline cost line.

**2026-09-06 — item G resolved (G1-MODIFIED), Lane G landed.** The owner ruled: an inline
per-turn cost line ships, but only behind an intentional, **default-OFF** Settings toggle
("Per-turn cost in chat," Settings → Text, next to the Provider-pricing form) — never
unconditionally visible, per the owner's own screen-space/clutter concern quoted above. With the
toggle on, a **CLOUD** turn carrying recorded `costMinor`/`tokensIn`/`tokensOut` metadata
(`ChatViewModel.kt` around :963-980) shows a small, quiet footnote line under its bubble — amount
via the existing display-currency preference, token counts alongside, label/typography only (no
hue-only semantics; the owner is red-green colorblind). On-device turns never show one (they cost
nothing), and a turn with no recorded metadata stays silent too — this still never estimates a
number at render time. The toggle-x-provenance-x-metadata decision lives in one pure, exhaustively
JVM-tested presenter, `dev.fonebrew.ui.state.CostLinePresenter` (`resolve` + its `TurnProvenance`/
`TurnCostMetadata` types) — `ChatScreen.kt`'s `MessageBubble`/`MessageTurn` composables just render
whatever it returns. The Cost facet and every ledger view (chat Instruments, both Me·Myself·I
usage cards) are untouched by this toggle; only the inline chat footnote is gated. G3 (decisions
as first-class tree nodes) was not adopted — out of scope for this ruling. See
`open-ux-decisions.md` item G for the ruling's own text.
