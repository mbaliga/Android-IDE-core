# Store listing

Copy for the Play listing. Each line describes the code on `main` today. When a feature lands, move
its line up from "Ready for when it's true".

- **Title** (≤30): `Fonebrew: agentic coding`
- **Short description** (≤80): `A coding agent you can check. Your phone, your models, your approval.`
- **Category**: Tools. Contact email required.
- **Privacy policy URL**: `https://fonebrew.app/privacy` (open it signed out before you submit).
- News: none. Ads: none. In-app purchases: none in the beta.

## Full description

```
Fonebrew is a coding agent you can check. It works from your phone, shows what ran on the phone and what went to the cloud, and changes your code only after you approve it.

REVIEW BEFORE ANYTHING CHANGES
The agent reads a repository on GitHub or Gitea and proposes changes. You approve or reject each part, and only what you approve is committed.

YOUR CHOICE OF MODEL
Run open models on the phone, or add your own key for Anthropic, Gemini or any OpenAI-compatible service. Cloud models are always marked, and nothing goes to one unless you choose it.

CHATS YOU CAN REWIND
Every chat is a tree. Go back to any message, try another path and keep both. Tell the model which messages matter more, and compact the chat again from any point.

LOOPS YOU CAN SEE
Draw an agent's steps as a graph and run it. Set limits on steps, time and spending for a run. Loops save as BPMN 2.0, an open standard.

YOURS
No account and no Fonebrew server. Your keys are encrypted on the phone and go only to the provider they belong to. Export everything, or back it up to your own Git host.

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
