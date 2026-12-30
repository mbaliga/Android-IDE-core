# Generative AI declaration notes (play flavor)

> **Scope (FAQ):** Play's GenAI declaration is about the app's **function** —
> Fonebrew uses generative AI to produce content for users (text, images, video and 3D objects) — and the
> **safeguards** shipped (the in-app output reporting below). It is **NOT** a
> disclosure that the app's source code was written with AI. Google requires no
> such "AI-authored code" declaration. Answer the questionnaire as "uses GenAI as
> a core function," not "coded by AI."

**What the app is**: a local-first client for open-weight text models (GGUF via
llama.cpp) and user-configured cloud providers; also on-device Stable Diffusion
image generation. Pictures, video and 3D objects can come from cloud providers that
the user adds with their own key. None of those is on by default.

**Play catalog**: official instruct releases only (Qwen 2.5/3 instruct,
Gemma 3 IT, Llama 3.1 Instruct, Phi-4) — standard safety-tuned models. No
policy-restricted fine-tunes are listed or marketed in the Play build.
Users may import any GGUF by URL or from a file on the phone — user-supplied content, like any file the
user loads into a viewer.

**In-app reporting (policy requirement)**: the Play build has a "Report this
answer" action wherever a model's finished answer is shown for reading:

| Where | How to get to it |
|---|---|
| A chat, for text, pictures, video and 3D objects | Hold the answer, then "Report this answer" under More |
| An incognito chat | "Report this answer" under each answer |
| A loop, once it has run or stopped | "Report this answer" under its steps |
| The agent, in a project and on a Git host | "Report this answer" under what it says and changed |
| An answer in search | "Report this answer" under the answer |
| The record of an earlier run | More, then "Report these answers". It is not there when the record was kept without its words |

The person picks a reason, and the app gets a report ready with the reason, the
model's name and the answer. For a run it holds what the models wrote, not what
the person asked or the files the models were given. For a picture, a video or a
3D object there are no words to put in, so the report asks the person to add the
picture or a screenshot. A very long answer is cut, and the report says so.

**The person sends it**: by email when a reporting address is set
(`InvocationFeatures.FLAG_REPORT_EMAIL`; OWNER: it is empty today, set it before
listing), and until then through Android's share sheet. The app never sends
anything itself, because its rule is no telemetry. Reports that arrive help
decide what stays in the catalog.

**Places without the action**: words a model writes that are a tool of the app and
not an answer to read, such as a suggested name for a version, a chat's summary, or
the steps of a loop made from a description. The sideload (`full`) build has no
report action anywhere.

**Honest residual risk**: a reviewer may read "in-app reporting" as requiring
automated transmission. If rejected on that ground, the fallback is a hosted
report form opened from the same dialog (still user-initiated; never silent
telemetry). On-device generation also cannot enforce server-side output
filtering; mitigations are the safety-tuned catalog + reporting + content
rating. Comparable local-model apps are on Play.
