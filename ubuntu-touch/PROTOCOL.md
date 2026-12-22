# How the window and the core talk

Fonebrew on Ubuntu Touch is two programs in one package. The window (`app/`) is Qt and draws every room.
The core (`core/`) is the Kotlin that also runs on Android, on its own small Java runtime. The window
starts the core and they exchange lines over the core's input and output: one JSON object a line, UTF-8,
in both directions. No socket is opened, so nothing else on the phone can listen in or join.

When the window goes, the core's input ends and it stops. Anything a library prints goes to the error
output, never between two messages.

## The first line

The core says it is ready:

```json
{"hello": "fonebrew", "version": "0.1.0"}
```

The window may write before that; the lines wait in the pipe.

## Asking for something once

```json
{"id": 7, "op": "chat.send", "args": {"text": "Make me a study plan"}}
{"id": 7, "ok": true, "result": {}}
{"id": 7, "ok": false, "say": "Get a model first.", "code": "model"}
```

- `id` is the window's own and comes back unchanged. Answers can come in another order than the questions.
- `say` is a whole sentence, ready to show. The window never has to make words out of a code.
- `code` is there only when the window does something other than show the sentence.
- An op the core doesn't know is answered with `ok: false`, not with silence.

## Watching something

```json
{"op": "watch", "key": "k3", "topic": "loop", "args": {"id": "l1"}}
{"key": "k3", "state": {"name": "Morning summary", "nodes": []}}
{"key": "k3", "piece": {"text": "evenings "}}
{"op": "unwatch", "key": "k3"}
```

- A `state` is always the whole state. A window that missed one is right again after the next.
- States can be skipped when the window is slow, and the same state isn't sent twice.
- A `piece` is what was added since the last state: words of an answer as it is written, or what a command
  printed. `{"start": true}` empties what was collected before.
- Watching a `key` again, with other `args` or another topic, replaces the earlier watch.
- What nobody watches is not worked out.

A value that isn't there is left out. Times are already words in the person's own time zone; sizes and
counts are too. Text a model or a page wrote arrives as blocks (`p`, `head`, `item`, `code`, `table`,
`quote`, `rule`) whose rich text is made from escaped characters, so it can't bring its own tags.

## What there is

`protocol/examples/everything.json` holds one example of every topic. `ProtocolTest` checks it against
what the core really sends, and that every op and topic the window uses is answered.

| Topics | |
|---|---|
| `chat` `sizes` `models` | the open chat, the four sizes to get, everyone who can answer |
| `chats` `todo` `tree` `search` | the lists |
| `documents` `voices` `incognito` `compact` | what opens on top of a chat |
| `loops` `loop` `run` | all loops, one loop, the run going on |
| `projects` `project` `agent` `terminal` `records` | Develop |
| `look` `work` `here` `cloud` `git` `copy` `about` | Settings, and what is at work |

Ops are named after the topic they change, such as `chat.send`, `loop.edit` and `project.commit`.
