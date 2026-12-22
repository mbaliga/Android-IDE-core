# Data safety form — answers (truthful, verifiable from the dependency list)

> **Two builds, two answers.** This form is for the Play build. The sideload build isn't on Play,
> but it differs in one way that matters here:
>
> - **Play build (`play`)**: no analytics library was found in it. It does include Google Play services (for
>   the watch link) and AICore (for Gemini Nano). Before you submit, check Google's current
>   data disclosure for each library that the dependency report lists, because you answer for them too.
> - **Sideload build (`full`)**: includes Google's ML Kit text recognition, which brings Google's
>   logging transport with it (`transport-backend-cct`, listed in `NOTICE`). Google's
>   [ML Kit disclosure](https://developers.google.com/ml-kit/android-data-disclosure) says that its
>   SDKs send device, app and performance data for diagnostics and usage analytics. So don't say
>   "no telemetry" about this build until ML Kit is out of it.

**Does your app collect or share any of the required user data types?** → **No**, for the Play
build, once the library check above is done.

Rationale the form may ask you to confirm:

- **Collection**: none. Conversations, downloaded models, embeddings, and
  preferences live in app-private storage (Room/SharedPreferences/files) on the
  device. Nothing is transmitted to the developer — there is no backend.
- **Sharing**: none by Fonebrew. No analytics, ads, or crash-reporting SDKs in the
  Play build (check the `:core-engine:checkLicense` report for the `play` flavor,
  because `gradle/libs.versions.toml` doesn't show what a library brings with it).
- **Network traffic exists only as user actions**: (1) model downloads the user
  taps (Hugging Face URLs), (2) requests to cloud AI providers the user has
  configured with their own API key — chat content goes to that provider, by
  explicit per-use choice, under that provider's policy, (3) the Git hosts, SSH
  hosts and local AI servers that the user connects.
  The app marks every
  cloud provider as a "watched object" in the UI.
- **API keys**: encrypted at rest with Android Keystore (AES-GCM,
  `security/KeystoreSecret.kt`), sent only to the provider they belong to.
- Data deletion: uninstall removes everything (no account, no server copy).

Ephemeral processing note (if asked about "data sent off device"): chat text
sent to a user-configured cloud provider is user-initiated functionality, not
developer collection; declare per current form guidance if the form's
definitions require it.
