<!-- SPDX-License-Identifier: Apache-2.0 -->
# Theme file, version 1

A theme file changes how Fonebrew looks. It is one JSON object in UTF-8, named `something.theme.json`,
at most 64 KB. It holds data only: no code, no links, no pictures. Anyone may read, write and implement
this format under Apache-2.0. The schema is [`theme.schema.json`](theme.schema.json), an example is
[`example.theme.json`](example.theme.json).

## What is in it

| Field | What it says |
|---|---|
| `format`, `formatVersion` | `"fonebrew-extension"` and `1` |
| `id` | Small letters, digits, dots and hyphens, like `org.example.sea`. Adding a file with an id you already have replaces it. Ids starting `dev.fonebrew.` are kept for the themes that ship. |
| `name`, `version`, `author`, `license`, `description` | Shown before the theme is added. `version` is like `1.0.0`. `license` is an SPDX id, or `NOASSERTION` when nobody said. |
| `kind`, `capabilities` | `"theme"` and `["appearance.write"]`, the only thing a theme may do |
| `theme.mode` | `DARK`, `LIGHT` or `SYSTEM` |
| `theme.accent` | `#RRGGBB`. Buttons and selections. Lightened or darkened as needed to stay visible. |
| `theme.texture` | 0 to 1, the grain of the page |
| `theme.gradient` | Optional `#RRGGBB`. The page is tinted from the accent to this, at 16%. |
| `theme.colors` | Optional. The page's own grounds and words, all seven: `background`, `surface` (a raised card), `field` (an input), `outline`, `line`, `text`, `quiet`. Needs `mode` to be `DARK` or `LIGHT`. |

A reader ignores fields it doesn't know.

## What a theme can't change

The colors that say something: on this phone, in the cloud, a warning, a mistake, done. Fonebrew also
says each of these with a shape or a word, so none depends on telling two hues apart.

## When a file is refused

Fonebrew checks a file before it shows it, and says why when it refuses. The numbers are WCAG 2 AA.

- `text` and `quiet` need 4.5 to 1 on the background, a raised surface and a field, and on the tinted
  page when there is a gradient.
- With `colors`, the colors that say something need 4.5 to 1 on those three, the edge of a control 3 to
  1, and the accent 3 to 1 on the background and a raised surface. On a tinted page the colors that say
  something need 3 to 1.
- It is larger than 64 KB, isn't UTF-8 JSON, is nested more than 8 deep, or has hidden or
  direction-changing characters in its words.

What those colors are:

| | dark | light |
|---|---|---|
| on this phone | `#CCEC75` | `#35600F` |
| in the cloud | `#3ED4FF` | `#00786A` |
| a warning | `#E0941A` | `#7D5200` |
| a mistake | `#F0786E` | `#B3261E` |
| done | `#5BBF7A` | `#17652F` |
| the edge of a control | `#6F737B` | `#80848C` |

## In the app

Settings, Look: add a theme from a file, see it before anything changes, remove one, or save the look
that is on now as a file.
