# Store listing

Copy for the Play listing. Each line describes the code this file stands beside, so publish it only with
a build made from the same commit. When a feature lands, move its line up from "Ready for when it's true".

The F-Droid text (`fastlane/metadata/android/en-US`) is the same text with another last paragraph.
`StoreTextTest` fails when the two part, or when the text promises more than the app's settings do.

- **Title** (≤30): `Fonebrew: agentic coding`
- **Short description** (≤80): `Open AI models on your phone, and a coding agent you can check. No account.`
- **Category**: Tools. Contact email required.
- **Privacy policy URL**: `https://fonebrew.app/privacy` (open it signed out before you submit).
- News: none. Ads: none. In-app purchases: none in the beta.

## Full description

```
Fonebrew runs open AI models on your phone. Use them to chat, read documents, repeat work in loops and write code. Pick a model that fits, download it once, and it works with no connection and no account.

CHATS YOU CAN REWIND
Every chat is a tree. Go back to any message, try another path and keep both. Tell the model which messages matter more, and shorten a long chat from any point.

ASK YOUR DOCUMENTS
Add PDFs, Word files, spreadsheets and photos of pages, and ask about them. Fonebrew can also turn a document into a loop that follows it.

LOOPS YOU CAN SEE
Draw the steps you repeat as a graph and run it. Set limits on steps, time and spending. Loops save as BPMN 2.0, an open standard.

A CODING AGENT YOU CAN CHECK
Clone a repository or start a project, edit it yourself, or give the agent a task. You decide how much it may do. It can only suggest changes for you to approve, ask before each step, or change files, run your tests and commit without asking. Whichever you pick, it asks before it pulls, pushes or runs any other command, and before it tests changed code inside Fonebrew itself. Afterwards you see every change it made and choose what to keep.

The phone alone has a basic shell. For Python, Node or a compiler, Fonebrew uses Termux, a separate free app, and shows you how to set it up. Termux from F-Droid works. The one on Google Play doesn't.

YOUR CHOICE OF MODEL
Bring your own model file, or add your own key for Anthropic, Gemini or any OpenAI-compatible service. Cloud models are always marked and never the default.

YOURS
There is no Fonebrew server, no analytics and no advertising. Settings, About, What leaves this phone lists every connection the app can make. Save a copy of your chats, loops, to-dos, notes, documents and pictures whenever you like, and save a code project with its history to a file.

Fonebrew is in beta. Models on a phone suit small steps, and bigger changes usually need a cloud model with your own key.
```

## Ready for when it's true

Use a line only once its condition is met.

| Line | Condition |
|---|---|
| "The agent edits, runs your tests, fixes what fails and commits, all with your approval." | Seen on a real phone, not only in tests |
| "Works in airplane mode with a model on the phone." | The same task finished on a real phone with no network |
| "No telemetry, and no library that could send any." | No Google library is left in that build, and the network test passes |
| "Every run leaves a record in an open format that you can export." | The export is in the installed build and its format is documented |
| "Tells you when an agent goes off course." | It works on recorded sessions, with its error rate stated |
| "A model on the phone suggests which model to use." | It is in the installed build, and the person can see and change the choice |
| "Free software, on F-Droid." | The licence is settled and F-Droid has accepted the app |

## Don't say

- "First" or "only". Other Android apps have agents that run on the phone.
- That word-by-word confidence works with every model. Today it needs a GGUF model on the phone.
- Anything about a real phone that nobody has seen on one.

## Assets

- App icon 512×512, exported from the adaptive icon.
- Feature graphic 1024×500.
- At least two phone screenshots, **taken on a real phone**: a chat with the instruments open, the
  tree, a review of proposed changes, and a loop.
