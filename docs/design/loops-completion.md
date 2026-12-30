# Loops, finished

What was added to loops in December 2026, and the choice taken wherever there was one. `workflow-builder.md`,
`loop-tools.md`, `documents.md` and `docs/ratified/loops/` still hold for everything not named here.

## One way to run

`ui/loops/LoopRunner` is the only place that starts a loop. The Loops room, a loop made from a document, a
chat or a template, and a loop that runs by itself all go through it, so what follows holds for each of them.
Widgets, the watch and search only open a loop.

## Spending

- A loop with a cloud step starts only with a limit set, or with "No limit" said in words. The choice is
  remembered and shared with the agent (`AgentChoiceStore`). Loops that stay on the phone aren't asked.
- A limit is looked at between steps. One step can go past it. A cloud model without a price stops the run.
- A run that nobody started by hand always needs a limit; "No limit" isn't offered there.

## Watching the course

`domain/drift/LoopWatcher` looks at the answers of model steps. It asks when one step gives the same answer
three times running, returns twice to an answer it had left, or when six steps in a row add nothing new. Two
answers are the same when nine tenths of their three word runs are shared. These numbers were chosen by hand
and tried only on made up runs; nobody has measured them on real loops. After a yes the count starts again.
With nobody there the run ends. The optional model on the phone is the agent's own setting. None of this
touches the self reflection features, which stay off.

## Signatures

- Ed25519, over the record that `schemas/loops/loop-package-signature.schema.json` describes, written in the
  `fb-loop-canon-1` form (`LoopCanon`). The public key goes along as `publisherPublicKey`, which the schema
  allows and doesn't name.
- Digests are worked out again from what the file holds. The notes, the licence, the author and what the loop
  asks for are signed too. When it was made isn't, and isn't shown.
- Where the phone's key store can make an Ed25519 key itself, the private half never leaves it
  (`PHONE_KEYSTORE`). Elsewhere the key is kept locked by one that the key store holds (`SOFT_KEY`).
- A changed file is turned away, as `LOOP_PACKAGE_SPEC.md` section 11 asks. An unsigned one opens and says so.
- A loop shows as signed only while it is the loop that was signed: the first change made here ends it. What a
  file says about its own origin is dropped when it comes in and when it goes out.
- There is no list of withdrawn keys and no publisher's name behind a key. A person names a key themselves.
- The key is in no backup. A new phone signs with a new key, and people have to be told.

## From a document, from a chat

- Procedures are found by their numbering, without a model, and keep the document's words. A procedure written
  as plain sentences isn't found this way; the model's own suggestions still read for those, three at most.
- "Make a loop from it" is in the menu of every chat in the list. The chat is kept as a document, because the
  loop's steps look things up in it.

## Trying out

The same runner walks the loop with stand-in answers and tools that answer without being called. The short
way through is shown step by step; the long way gives the most steps and the most cost, taking each answer to
be about 700 words.

## Running by itself

- Android's job scheduler, not an exact alarm: no new permission. Android may be late. More than six hours
  late and the turn is skipped.
- Nothing asks to start with the phone, so after a restart the times hold again once Fonebrew is opened.
- A step with no model of its own turns to a model on the phone first.
- A loop that doesn't say what it is for is asked about on the way to its time. What is written there is kept with the
  time (`LoopTiming.purpose`), and the loop itself stays as it is. Without it no model step starts, however the run began.
- A command is shown whole before a yes, and the yes is for that command only.
- A step that reaches the network, runs a command or searches your chats waits for a yes each time, with a
  notification. If Android closes the app meanwhile, the list says that the run was cut off.
- Android gives a job about ten minutes and may refuse to let work go on after that. How long a real phone
  allows has not been tried.
- In a copy of everything the list comes back switched off, or two phones would both run it.

## The map

It opens with the whole loop in view. One finger on an empty place moves it, two fingers zoom from a quarter to twice the
size, and Fit brings the whole loop back. The sums are in `MapSight`. A step's sheet lists each way into and out of it, with
Remove, and with Change where something decides when it is taken. A step added in Steps goes in just before the end
(`GraphEdit.addLast`). How it feels on a real phone has not been tried.

## Not done

A marketplace, its listings and withdrawn keys. The frozen `.floop` archive: files stay one JSON document.
