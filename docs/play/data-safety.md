# Data safety form — answers (truthful, verifiable from the dependency list)

> **Which build this is for.** This form is for the Play build (`play`). No analytics library was
> found in any build, and `:app:checkNoTrackers` fails the build if one appears. The Play build does
> include Google Play services (for the watch link) and AICore (for Gemini Nano). Before you submit,
> check Google's current data disclosure for each library that the dependency report lists, because
> you answer for them too. The open build (`foss`) carries neither library, and isn't on Play.

**Does your app collect or share any of the required user data types?** → **No**, for the Play
build, once the library check above is done.

Rationale the form may ask you to confirm:

- **Collection**: none. Conversations, downloaded models, embeddings, and
  preferences live in app-private storage (Room/SharedPreferences/files) on the
  device. Nothing is transmitted to the developer — there is no backend.
- **Sharing**: none by Fonebrew. No analytics, ads, or crash-reporting SDKs
  (check the `:core-engine:checkLicense` report for the `play` flavor, because
  `gradle/libs.versions.toml` doesn't show what a library brings with it, and
  `:app:checkNoTrackers`, which fails the build if one appears). Words in
  pictures are read by Tesseract on the phone.
- **Network traffic exists only as user actions** (the whole list:
  `docs/network.md`), chiefly: (1) model downloads the user
  taps (Hugging Face URLs), (2) requests to cloud AI providers the user has
  configured with their own API key — chat content goes to that provider, by
  explicit per-use choice, under that provider's policy, (3) the Git hosts, SSH
  hosts and local AI servers that the user connects, (4) picture, video and 3D
  providers the user has added with their own key, which get the request and, for
  a video, the picture it starts from if the user chose one.
- **Audio**: the microphone is used only while the user dictates or talks. Android's
  own offline speech service turns it into words on the phone. No sound is kept or
  sent by Fonebrew.
- The app marks every cloud provider as a "watched object" in the UI.
- **API keys**: encrypted at rest with Android Keystore (AES-GCM,
  `security/KeystoreSecret.kt`), sent only to the provider they belong to.
- Data deletion: uninstall removes everything (no account, no server copy).

Ephemeral processing note (if asked about "data sent off device"): chat text
sent to a user-configured cloud provider is user-initiated functionality, not
developer collection; declare per current form guidance if the form's
definitions require it.
