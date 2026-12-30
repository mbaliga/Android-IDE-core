# Fonebrew privacy policy (draft)

_Last updated: 2026-12-30_

> **Hosting:** the published policy lives at `https://fonebrew.app/privacy`, and its source is the
> site repo's `apps/fonebrew-app/src/pages/privacy.astro`. This file is the app repo's copy. When one
> changes, change the other.

Fonebrew is a local-first AI app. **We do not collect, store, or share any of your
data.** There is no Fonebrew server, and Fonebrew has no analytics of its own.

- **Conversations and models are kept on your device**, in app-private storage, and
  Fonebrew never sends them to us. Uninstalling the app deletes them. They leave
  the device only when you ask for it, in the ways listed here.
- **Copies you ask for (optional)**: you can send your chats and loops to a Git host
  you connect, or save a copy of everything to a folder you pick. You do this by hand,
  or you can turn on doing it by itself once a day or once a week. What you send to a
  Git host can be read by anyone who can read that repository, so Fonebrew asks the
  host who can read it before your chats go there. If the folder belongs to a cloud
  drive, that app uploads the copy. Uninstalling Fonebrew does not delete these copies.
- **Your watch (optional)**: if you use the watch app, your question, the answer, and the
  lists of tasks and loops go to the watch paired with your phone, through Google
  Play services.
- **Model downloads**: when you tap download, the file is fetched directly from
  the source you chose (e.g., Hugging Face). That host sees a normal HTTP
  request from your device.
- **Cloud providers (optional)**: if you add a provider (e.g., Anthropic,
  OpenAI-compatible, Gemini) with your own API key, the messages you
  send with that provider selected, and the files the answer needs, go to that
  provider under their privacy policy. So does what you ask it to reword,
  shorten, sum up, answer in Search or tidy up. Fonebrew marks every cloud provider as
  "watched" in the UI and never routes to the cloud by default.
- **Cloud pictures, video and 3D (optional)**: if you add a provider that makes
  pictures, video or 3D objects, it gets what you ask for, the picture a video
  starts from if you choose one, and your key for it. Pictures can also be made
  on the phone, and then nothing is sent.
- **Microphone**: used only while you dictate or talk to Fonebrew, after Android
  has asked you. Your voice is turned into words by Android's own speech service
  on the phone. Fonebrew asks it for the offline kind only, and doesn't keep the
  sound.
- **Commands and Termux**: commands you, the agent or a loop run on the phone can
  use the network themselves. If you set up Termux, a separate app, the files of
  the project you run there are copied into it.
- **Google libraries**: the Play build and the standard build you install directly include Google
  Play services (for the watch link) and AICore (for Gemini Nano). The open build (`foss`) includes
  neither. No build includes an analytics or crash-reporting library. Text in pictures is read on
  the phone by Tesseract, which is open source and can't use the network.
- **Hosts you connect**: if you add a Git host, an SSH host or your own AI server, the app talks to
  it directly. It sends your sign-in for that host, what you type or run there, and the files and
  messages you push. If you pick a model on your own server, your message, the earlier messages and
  the files the answer needs go to it.
- **Loops**: a loop you start, or give a time to run by itself, uses the models, sites and commands in
  its steps. A loop with a web step lists its sites before you start it, and reaches no others.
- **API keys** are encrypted at rest with Android Keystore and are sent only to
  the provider they belong to.
- **Reports you send**: only the build from Google Play has "Report this answer". It gets an
  email or a share ready that you look at and send yourself. Nothing is sent by itself. The other
  builds don't have it.

Contact: the contact page at `https://asystemofcells.com/contact`.
