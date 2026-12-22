# Chats, completed: what each part does and the defaults taken

22 December 2026. Seven pieces that finish the chat side of the app. The tree stays append-only throughout:
everything below that describes a chat is kept beside it. None of it has been tried on a real phone.

## Chats that organise themselves
`domain/organise`, `data/organise`, `ui/rooms/TidyScreen`.
- It suggests; a person keeps. A name someone gave is never touched, and one tap undoes the last Keep.
- Read by a model on this phone, or by simple rules when there is none. A cloud model reads only when picked, for that one time.
- By itself it runs 90 seconds after a chat goes quiet, and only with a model that is already loaded. On by default, with a switch on the page.
- A model may only file a chat in a group that already exists, unless there are none.
- Chats not opened in 60 days are put forward for the archive, starred ones never. Archiving hides, nothing deletes.
- Something turned down comes back only after the chat itself has moved on.

## Incognito
`data/incognito`, `ui/chat/IncognitoScreen`. Option B of `incognito-chats.md`, taken further: its own small object and
its own screen, so there is no store to keep it out of. Its open questions were settled this way:
- **Usage record:** cloud use is filed as amounts under one shared name, so spending stays true. Use on this phone files nothing.
- **Swiping the app away** ends it, and so does Back out of the app. Turning the phone or switching apps doesn't.
- **No idle timer.** Android closing the app ends it.
- **Screenshots and the Recents picture** are blocked while it shows.
- **The model's reading of the chat** is never saved to a file, and the model is put away on closing.
- One model, words only: no council, documents, pictures or voice in it yet.
- The keyboard is asked not to learn. A keyboard can ignore that, and text can still sit in memory until Android reuses it.

## The most a chat may spend
`domain/cost/ChatLimit`, `ui/chat/ChatLimitSheet`. Money, cloud tokens or both; none by default. Counted from the usage
record over every branch, since a branch left behind was paid for. Warns at four fifths. The answer that crosses the
line finishes, as with monthly limits. At the limit it asks: carry on with a model on this phone, or raise it. Turns from
several voices, merges, rewrites and picks now count as well; before, only plain turns did. An answer that was stopped or broke off counts by an estimate when the provider didn't say
what it used, each voice of several is held to the limit before it is asked, and parts of a cent are added up. Money can't be counted for a
model without a price, and the sheet says so. Questions from the watch are not held to it yet.

## Free allowances
`domain/cost/FreeAllowance` (pure, callable from anywhere), `data/FreeAllowanceStore`. Off by default, and turning it on
names no provider. Chosen as a chat's model, it is not restored on the next start, like any cloud model.
- Only an ongoing allowance without a card counts. Sign-up credits don't; on OpenRouter only models ending in `:free` do.
- Whoever is next is named above the message box. If a provider says its allowance is used up, the chat stops, names the
  next one and waits for Retry, so nothing goes to anyone who wasn't named first.
- The answer keeps who was asked and why. Its cost is recorded as nothing.
- The published numbers come from `free_tiers.json` and this phone's own count. Use on another device isn't seen, and a
  provider account with billing turned on may still charge. The page says so.

## Versions and what a branch came to
`ui/chat/VersionsSheet`, `domain/tree/BranchNotes`. Any two versions side by side; no ranking. The note is written on
asking, by a model on this phone, or is the branch's own last words when there is none, and says which.

## Picking up
`data/PickUpStore`. Drafts by chat, photos, documents and the photo being taken, the reading place, and the answer being
written (put aside every two seconds). A half answer comes back marked, with a way to go on; it is never sent again by
itself. Voice mode does not reopen: a microphone should never open unasked.

## How sure a cloud model was
`domain/inspect/ProviderLogprobs`. Asked only while the confidence view is on. From the providers' public pages on 22 December 2026:
- OpenAI-style chat completions take `logprobs` and `top_logprobs`; DeepSeek documents 0 to 20.
- Gemini takes `responseLogprobs` and `logprobs`, but people report many current models refusing with a 400.
- A model that refuses is asked again without it and not asked again until the app restarts.
- Five choices are asked for. Entropy from them, with the rest counted as one more choice, can only be too low, so it is
  labelled an estimate. Anthropic and Gemini Nano give nothing, and the view says that.
