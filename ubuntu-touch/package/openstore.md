# The OpenStore page

- **Package name:** `fonebrew.asystemofcells`. It can't be changed after the first upload.
- **Title:** Fonebrew
- **Tagline:** Models, loops and code, all on your phone
- **Category:** Development Tools
- **License:** GPL-3.0-or-later
- **Source:** https://github.com/mbaliga/Android-IDE-core
- **Support:** https://github.com/mbaliga/Android-IDE-core/issues
- **Icon:** `fonebrew.png`, taken from the package
- **Pictures:** take them on a real phone

## Description

```
Fonebrew runs open models on your phone. Chat with them, turn work you repeat into loops, and let an agent change code while you approve each step.

CHAT
Pick a model size from S to XL and Fonebrew tells you what suits your phone. Every chat is a tree: go back to any message, try another way and keep both. Ask your own documents, and see which page an answer came from.

LOOPS
Say what should get done and Fonebrew lays out the steps, with a check at the end that sends the work back until it holds up. Change the steps in words or on a map. Loops are saved as BPMN 2.0, an open standard.

CODE
Keep Git projects on the phone. Give the agent a job, see what it changes line by line, and keep only what you want. There is a terminal with a shell and the usual small tools.

YOURS
No account, no Fonebrew server and no tracking. If you want a bigger model, add your own key for a cloud service. Cloud models are always marked, and you can set what they may spend.

GOOD TO KNOW
Ubuntu Touch pauses apps you leave, so Fonebrew works while it is open and keeps the screen on for that. Models on a phone suit small jobs. Voice and reading words in photos aren't here yet.
```

## What's new, for the first version

```
The first Fonebrew for Ubuntu Touch.
```

## Before each upload

1. The run of `ubuntu-touch.yml` for that commit is green, and its package installs on a phone.
2. `VERSION` went up. The OpenStore refuses a version it already has.
3. Upload one package for each framework and processor under the same version.
