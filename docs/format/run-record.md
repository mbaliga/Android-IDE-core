<!-- SPDX-License-Identifier: Apache-2.0 -->
# The Fonebrew run record, version 1.0

One file says what one run did: which model answered each step and where, what it was given and what was kept from it, which tools ran and who allowed them, what it used and cost, which files it read and changed, and how it ended.

Fonebrew writes one for every agent run and every loop run, on the phone, as the run goes. A chat can be written down as one from its menu in Chats. Nothing is sent anywhere: a record leaves the phone when its owner saves it somewhere.

- [`run-record.schema.json`](run-record.schema.json): a JSON Schema for one line
- [`example.run.jsonl`](example.run.jsonl): a made-up run
- [`check_run_record.py`](check_run_record.py): checks a file, using only Python's standard library

Anyone may read, write or build on this format, in any product, without asking. These four files are under the Apache License 2.0, whatever licence the rest of this repository has.

## The file

JSON Lines: UTF-8, one JSON object a line, `\n` between lines. The name ends in `.run.jsonl`. It was chosen over one JSON document because a run cut short still leaves a readable file, a long run never has to be held in memory, and ordinary tools (`jq`, `grep`, a spreadsheet import) read it as it is. Claude Code and Codex keep their sessions as JSON Lines too.

Every line has:

| Field | |
|---|---|
| `seq` | 0, 1, 2, and so on |
| `at` | when, in UTC |
| `type` | what kind of line |
| `prev` | SHA-256, in hex, of the bytes of the line before, without its line ending. 64 zeros on the first line |

The first line is `run`. A finished file ends with `end`, then `seal`. Lines may follow a seal, such as the commit someone made from the run an hour later, and then another seal closes it again.

## The lines

| `type` | Says |
|---|---|
| `run` | What was asked, by which app and version, on which project and branch, within which limits |
| `model` | One answer: the model, `place` (`device` for the machine that did the run, or `cloud`), the provider and host, tokens, cost, time taken, the answer |
| `context` | One piece of what the model was given, or was kept from it. `fate` is `included`, `shortened`, `summarised` or `left_out`, with sizes before and after, and why |
| `tool` | One tool call: its arguments, `status`, exit code, result, and any hosts it reached |
| `approval` | Who allowed or refused what: `allowed_once`, `allowed_for_run` or `refused`. `by` is `person`, or the rule that answered for them |
| `file` | A file `read`, `created`, `modified` or `deleted`, or a change only `proposed`, with SHA-256 before and after and a unified diff |
| `commit` | A commit made from the run |
| `choice` | Something the software chose rather than the person: a branch of a loop, a model for a job |
| `check` | A check on the run itself, such as whether it kept to what was asked. `not_run` is a valid result, so that a missing check is never read as a passed one |
| `note` | Anything else worth saying |
| `end` | `finished`, `stopped`, `limit`, `error` or `not_recorded`, and the totals |
| `seal` | How many lines came before it |

### Words

Anything a person wrote, a model produced or a file held is an object, never a bare string:

```json
{ "bytes": 60, "sha256": "1bb8…", "text": "The word count is off by one. …" }
```

`text` can be missing. Size and hash are always there and are of the whole text, even where `cut` says that `text` is only the start of it. `secret_removed` says that something that looked like a key was taken out, and the size and hash are then of what is left.

### Leaving the words out

A record can be saved without any `text`. The first line then has `"contents": "left_out"`, and `original_last_line_sha256` names the last line of the full record, so the two can be matched by someone who has both. Names stay in: files, projects, branches, tools, models, hosts. A hash still lets someone test a guess at a short text, so leaving the words out is not the same as hiding them from someone who already suspects what they were.

### Tokens and money

`tokens` says where the counts come from: `reported` by the provider, `counted` with the tokenizer of the model that ran, `estimated`, or `unknown`. Unknown counts are absent, never zero.

`cost.source` is `on_device` (nobody charged anything), `price_list` (tokens times the prices the person entered, which is not an invoice), `reported`, or `unknown`. `minor` is in the smallest unit of `currency`.

Cached input counts as input, and `gen_ai.usage.cache_read.input_tokens` says how much of it was cached.

## Names shared with OpenTelemetry

Where OpenTelemetry's generative AI conventions have a name for something, this format uses that name as it is: `gen_ai.operation.name`, `gen_ai.provider.name`, `gen_ai.request.model`, `gen_ai.usage.input_tokens`, `gen_ai.usage.output_tokens`, `gen_ai.usage.cache_read.input_tokens`, `gen_ai.tool.name`, `gen_ai.tool.call.id` and `server.address`. A `model` line maps to a `chat` span, a `tool` line to an `execute_tool` span, and the whole file to one `invoke_agent` or `invoke_workflow` trace.

Those conventions were still marked as in development when this was written (December 2026), and had moved to a repository of their own. If they rename something, this format's version 1 keeps the names above.

They have no names for what was left out of a model's context, for approvals, or for where a cost figure comes from. Those are this format's own.

## Versions

`version` is `major.minor`. A minor version only adds fields and types. A reader keeps lines and fields it doesn't know, and opens a later major version with a warning. A writer that adds fields of its own starts their names with `x_`.

## What the chain proves

Change, drop or reorder a line and `prev` no longer matches from there on, so accidents and careless edits show, and the reader can say where. That is all it proves. Someone who wants to deceive can change a line and work out every later hash again. The chain shows that a file agrees with itself. It doesn't show who made it or when. For that, keep the hash of the last line somewhere the author can't change, such as in the commit the run led to.

## Sessions from other tools

Fonebrew reads Claude Code's session files (`~/.claude/projects/…/*.jsonl`) and Codex's (`~/.codex/sessions/…/rollout-*.jsonl`) into this format. Neither is a published format and both change between versions, so the reader depends on no field being there, passes over what it doesn't know, and says how many lines it couldn't read.

What those files don't hold is not filled in:

- Neither says who approved a tool, so no `approval` lines are made. The approval mode is in a `note` where the file gives it.
- Neither gives a price today, so cost is `unknown`. Early Claude Code files did, and there it is `reported`.
- `end` is `not_recorded`.
- `imported_from` on the first line names the tool and its own id for the session.
- Text is cut to 16 KB a piece. Sizes and hashes are of the whole.
