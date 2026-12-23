# Proving it on a real phone

A simulated phone and a computer in a data centre can't show that the agent works on the phone in your hand.
This is the shortest way to show it, and to record it. It takes about 20 minutes, most of it waiting.

Before you start: 6 GB free, the phone charged and cool, and notices from other apps silenced.

## Once, to get ready

1. Install the build. Remove any earlier "Fonebrew trial" first, because each trial is signed with its own key.
2. Open **Settings, Models, On this phone** and download the model that is marked for this phone.
3. Open **Develop, Projects** and tap **See the agent work**. That makes a small project called Practice, with
   one mistake in it and tests that catch it.

## Which model to pick

The app's own agent, with real files, tests and Git, was given ten small jobs per model on 22 December 2026: five
different ones, twice each, with eight minutes for one. A job counts only when the tests pass and the work is
committed. This ran on a shared computer without a graphics card, so it says nothing about a phone's speed.

| Model | Jobs done, of 10 |
|---|---|
| Qwen2.5-Coder 7B | 7 |
| Gemma 3 4B | 6 |
| Qwen3 4B | 6 |
| Qwen2.5 7B | 5, and one more was right but not committed in time |
| Qwen2.5 3B | 1 |
| Qwen2.5-Coder 3B | 1 on an earlier try; the computer stopped during the last one |

Most of what failed ran out of time. Pick a 7B model if the phone has 12 GB of memory, and a 4B one if it has 8.
Below that, the agent seldom finishes. The jobs are small: this isn't a promise about large ones.

## The recording

1. Pull down the quick settings and turn on **airplane mode**. Make sure Wi-Fi is off too. Leave both in view
   for a second or two.
2. Start Android's screen recorder from the same place.
3. Open **Develop, Projects, Practice, Agent**. Pick the model on this phone. Turn on **Work without asking
   each time**. Tap **Start**.
4. Wait. It should say "Finished", "The tests passed on what is there now" and "Committed".
5. Tap **Look at the changes**, then go back and open **Changes** to show the commit in the history.
6. Pull down the quick settings once more, so that airplane mode is seen at the end, and stop the recording.

To do it on work of your own, make or clone a project first, with the network on, and say how its tests are
run. The phone alone has a basic shell. Python, Node and compilers need Termux, which Fonebrew can use.

## What to write down

- The phone, its memory and its Android version.
- The model, and how long the run took from Start to Committed.
- Whether the phone got hot, and whether Android closed anything.
- If it didn't finish: tap the run in **Develop, Past runs**, then **Save as a file**. That file holds all that is
  needed to see why.

## Also only a phone can show

| What | How |
|---|---|
| A photo of a page is read well | Add a photo of a printed page to a chat and check a few lines |
| Voice works with no network | Airplane mode on, then the talk button in a chat |
| A half written answer survives | Swipe the app away while it answers, open it again |
| A loop runs by itself | Set one for ten minutes from now, lock the phone, look later |
| Nothing leaves | **Settings, About, What leaves this phone**, next to Android's own network use for the app |
