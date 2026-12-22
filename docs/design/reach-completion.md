# Git hosts, themes and video

What was built on 22 Dec 2026, the choices made without asking, and what can't be proved here.

## Git beyond GitHub and Gitea

- **Two ways in.** GitHub, Gitea and Forgejo keep their file APIs. GitLab, Bitbucket and any other Git
  address use the app's own Git engine for reading, syncing and publishing, over HTTPS or SSH, through a
  bare copy of one branch in the app's cache (`domain/git/RepoMirror`). A plain address has no merge
  requests and no builds, so those aren't offered.
- **Nothing is forced.** A push that would replace someone else's work is refused, fetched and tried again.
- **Chats and loops** go and come in pages of 500 messages, one commit and push each, so stopping halfway
  keeps what went. Only ids are held in memory. Coming back only adds what isn't here, so a new phone gets
  everything and an old one gets no doubles. Tested with 3,000 messages against `git http-backend`.
- **Drafts**: GitLab marks one with "Draft:" in the title. Bitbucket pull requests open ready for review.
- **Read for this**: docs.gitlab.com `api/repository_files`, `commits`, `merge_requests`, `pipelines`;
  support.atlassian.com "Using API tokens". Atlassian's REST reference needs a script to show and couldn't
  be read, so Bitbucket's pull request, pipeline and download shapes come from secondary pages.

## Themes

- A theme file may set the four things the app's own picker sets, and seven colors for the page and its
  words. It can't set the colors that say something. The format is in `docs/format/theme.md`, Apache-2.0.
- A file that misses WCAG AA is refused with the pair that failed and by how much. There is no "use it
  anyway": a look in which "in the cloud" can't be read would hide what the app promises to show.
- Picking light, dark or system by hand drops a theme's page colors, since they belong to one of the two.
- A look saved from the app names no licence (`NOASSERTION`), because that is the person's to say.
- Hyle needed no change. `HyleColors` and `HyleRoles` already take values at runtime.

## Video

- **Making one** needs a provider and the person's own key: Runway (gen4.5), Luma (ray-3.2) or Google
  (Gemini Omni). OpenAI's video API closed on 24 Sep 2026 and Google's Veo 3.1 previews on 22 Oct 2026, so
  neither is here. The button carries the price from the provider's own page on 22 Dec 2026. Luma sells
  credits and doesn't publish what one costs, so its button says credits.
- A video is asked for once. If the answer is lost, the app doesn't ask again by itself, because the
  provider may have charged. Closing the app loses nothing: it carries on asking how the video is going.
- The chat holds two ordinary messages that never change. What is shown follows from the file being here.
- **Showing one to a model**: up to eight pictures taken out on the phone, and what is said in the first
  five minutes, written out by Android's offline recognizer. That needs Android 13 and the microphone
  permission already given; otherwise the app says why there are no words. The sent message shows what went.
- **On the phone**: no model that makes video fits in the memory a phone gives an app, and Settings says so.
- **Read for this**: docs.dev.runwayml.com (API reference, pricing), docs.agents.lumalabs.ai (generations,
  pricing), ai.google.dev and aistudio.google.com pricing (Interactions API, Gemini Omni). Google's
  `duration` field was confirmed only on a third-party page, flaviocopes.com.

## Not proved here

Each provider and host is tested against a server on the test machine that answers in the documented
shapes. A real Runway, Luma, Google, GitLab or Bitbucket account needs its owner's key. Speech from a video
needs a real phone, since an emulator has no offline recognizer.
