# Design: Documents

Add a document once; chats answer from it and loops are made from it. Everything is read on the phone.

## Reading

`domain/docs/DocumentReader` turns a file into `ReadDocument`: a title and a list of sections, each with
the name of its place ("Page 3", "Slide 2", a heading, "Costs, rows 2 to 41"). What a file is gets decided
from its bytes, then its name.

| Kind | How |
|---|---|
| PDF | PdfBox-Android (Apache 2.0), page by page. A page with almost no text is drawn and read as a picture where the build has a picture reader (`flavor/PictureText`: full only). |
| Word, PowerPoint, Excel, OpenDocument, EPUB | zip and SAX, in plain Kotlin. Parts are size-capped as they unpack; a file that declares its own XML entities is refused. |
| Web pages, Markdown, text, CSV, code, RTF | plain Kotlin |
| Photos | the picture reader, full only |

Not read: Office files from before 2007, locked files, Pages/Numbers/Keynote. Each says so and gives the way round.

`data/docs/DocumentStore` keeps a copy of the original, the text and an index in the app's private files
(`filesDir/documents`). Backup is off for the whole app, so nothing leaves with it.

## Finding

`DocSearch` ranks ~170-word passages with BM25 over the same word breaking and stemming the app's search
uses. It matches words, not meanings; "summarise this" and questions that share no words get an even spread
across the document. A document that fits the budget goes in whole. The budget is at most 40% of the model's
window and never more than 12,000 tokens.

## Chat

The set of documents travels as metadata on the message that changes it (`DocMetadata.DOCS_KEY`), so
branches, exports and reopened chats keep the right set and the message text is never altered. The reply
records the places it was given (`PLACES_KEY`), shown as "Read pages 2 and 3 of ...", which open the page.
That line says what the model was given, not what it used. With a cloud model the composer says that the
parts it needs go to the cloud.

## Loops

`DocumentLoopPlanner` has the model suggest up to three loops as plain lines (LOOP, GOAL, STEP, CHECK), and
builds the graph itself: the steps in a row, then a check that sends a poor answer back. A document longer
than the model can take at once is read in up to eight pieces, with notes; the screen says how much was read.
Every step carries the document's id and its sections in `ext` (`DocLoopKeys`), and `GroundedGenerator` looks
the passages up again each time the step runs. A run whose document is gone does not start.

`Distiller` is still there for copying the *shape* of a described method (docs/design/loop-distillation.md).

## Tested where

JVM: readers, search, store, planner, the built graph run end to end with a scripted model, chat grounding.
Emulator: PdfBox, Android's XML parser and word breaks, the screens. Only a phone with a model can show how
good the suggestions and answers are.
