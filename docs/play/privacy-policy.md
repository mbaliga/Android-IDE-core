# Fonebrew privacy policy (draft)

_Last updated: 2026-12-22_

> **Hosting:** the published policy lives at `https://fonebrew.app/privacy`, and its source is the
> site repo's `apps/fonebrew-app/src/pages/privacy.astro`. This file is the app repo's copy. When one
> changes, change the other.

Fonebrew is a local-first AI app. **We do not collect, store, or share any of your
data.** There is no Fonebrew server, and Fonebrew has no analytics of its own.

- **Conversations and models stay on your device**, in app-private storage.
  Uninstalling the app deletes them.
- **Model downloads**: when you tap download, the file is fetched directly from
  the source you chose (e.g., Hugging Face). That host sees a normal HTTP
  request from your device.
- **Cloud providers (optional)**: if you add a provider (e.g., Anthropic,
  OpenAI-compatible, Gemini) with your own API key, the messages you explicitly
  send with that provider selected go to that provider under their privacy
  policy. Fonebrew marks every cloud provider as "watched" in the UI and never
  routes to the cloud by default.
- **Google libraries**: the Play build and the standard build you install directly include Google
  Play services (for the watch link) and AICore (for Gemini Nano). The open build (`foss`) includes
  neither. No build includes an analytics or crash-reporting library. Text in pictures is read on
  the phone by Tesseract, which is open source and can't use the network.
- **Hosts you connect**: if you add a Git host, an SSH host or your own AI server, the app talks to
  it directly.
- **API keys** are encrypted at rest with Android Keystore and are sent only to
  the provider they belong to.
- **Reports you send**: flagging an output prepares an email/share that you
  send yourself; nothing is transmitted automatically.

Contact: the contact page at `https://asystemofcells.com/contact`.
