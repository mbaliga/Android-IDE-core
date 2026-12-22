# Licensing

Fonebrew, Copyright 2026 Madhav Baliga and contributors.

This file says which licence covers what. The licence texts themselves are unmodified copies.

| What | Licence | Text |
|---|---|---|
| The app and engine: everything not listed below | **GPL-3.0-or-later**, with the additional permission below | [`LICENSE`](LICENSE) |
| The open formats: `contracts/`, `schemas/`, `fixtures/`, `docs/ratified/` | **Apache-2.0** | [`LICENSES/Apache-2.0.txt`](LICENSES/Apache-2.0.txt), with a copy in each folder |
| The loops and themes that ship as samples in `core-engine/src/main/assets/loops/` and `core-engine/src/main/assets/extensions/` | **Apache-2.0** | as each file's own licence field says |
| Third-party code: submodules, `third_party/`, bundled fonts and libraries | their own licences | [`NOTICE`](NOTICE), `docs/licenses/` and the submodules |
| The names and logos | **not licensed** | [`TRADEMARKS.md`](TRADEMARKS.md) |

A file that carries its own `SPDX-License-Identifier` or licence field follows that.

## Notice for the app and engine

> This program is free software: you can redistribute it and/or modify it under the terms of the
> GNU General Public License as published by the Free Software Foundation, either version 3 of the
> License, or (at your option) any later version.
>
> This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
> even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
> General Public License for more details.

### Additional permission under GNU GPL version 3 section 7

If you modify this Program, or any covered work, by linking or combining it with the Google Play
services, ML Kit or AICore client libraries for Android (or a modified version of those libraries),
containing parts covered by the terms of the Android Software Development Kit License, the ML Kit
Terms of Service or the AICore Terms of Service, the licensors of this Program grant you additional
permission to convey the resulting work.

This permission exists because some builds link those proprietary Google libraries. A build without
them doesn't need it, and you may remove it from your own copy, as section 7 allows.

## Why two licences

- **The app can be checked, and so can every changed copy of it.** Fonebrew asks people to trust
  that it shows what ran on the phone and what went to the cloud. Under the GPL, anyone who
  distributes a changed version has to offer its source too, so that promise can be tested there as
  well.
- **The formats can be used by anyone, in anything.** A record of what an agent did is more useful
  when other tools can read and write it, closed ones included. So the contracts, schemas, example
  files and format documents stay under Apache-2.0.

The GPL doesn't forbid commercial use, and neither does Apache-2.0.

## Earlier versions

Versions published before this change came with an Apache-2.0 licence, and anyone who has one keeps
those rights. The earlier `LICENSE` file was a slightly edited copy of the Apache-2.0 text. It is
replaced here by exact copies.

## Contributions

Contributions come in under Apache-2.0 with a sign-off, and go out under the licence in the table
above. Apache-2.0 code can be included in a GPLv3 program
([Apache Software Foundation](https://www.apache.org/licenses/GPL-compatibility.html)). See
[`CONTRIBUTING.md`](CONTRIBUTING.md).
