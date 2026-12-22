# Proving it on a real phone

A simulated phone and a computer in a data centre can't show that the agent works on the phone in your hand.
This is the shortest way to show it, and to record it. It takes about 20 minutes, most of it waiting.

Before you start: 6 GB free, the phone charged and cool, and notices from other apps silenced.

## Once, to get ready

1. Install the build. Remove any earlier "Fonebrew trial" first, because each trial is signed with its own key.
2. Open **Settings, Models, On this phone** and download the model that is marked for this phone.
3. Open **Develop, Projects** and tap **See the agent work**. That makes a small project called Practice, with
   one mistake in it and tests that catch it.

## The recording

1. Pull down the quick settings and turn on **airplane mode**. Make sure Wi-Fi is off too. Leave both in view
   for a second or two.
2. Start Android's screen recorder from the same place.
3. Open **Develop, Projects, Practice, Agent**. Pick the model on this phone. Turn on **Work without asking
   each time**. Tap **Start**.
4. Wait. It should say "✓ The tests passed on what is there now" and "✓ Committed".
5. Tap **Look at the changes**, then go back and open **Changes** to show the commit in the history.
6. Open **Develop, Terminal** and run `cd` into the project, then `git log -1`, if you want it seen a second way.
7. Pull down the quick settings once more, so that airplane mode is seen at the end, and stop the recording.

To do it on work of your own, make or clone a project first, with the network on, and say how its tests are
run. The phone alone has a basic shell. Python, Node and compilers need Termux, which Fonebrew can use.

## What to write down

- The phone, its memory and its Android version.
- The model, and how long the run took from Start to Committed.
- Whether the phone got hot, and whether Android closed anything.
- If it didn't finish: tap the run in **Loops, Past runs**, then **Save as a file**. That file holds all that is
  needed to see why.

## Also only a phone can show

| What | How |
|---|---|
| A photo of a page is read well | Add a photo of a printed page to a chat and check a few lines |
| Voice works with no network | Airplane mode on, then the talk button in a chat |
| A half written answer survives | Swipe the app away while it answers, open it again |
| A loop runs by itself | Set one for ten minutes from now, lock the phone, look later |
| Nothing leaves | **Settings, About, What leaves this phone**, next to Android's own network use for the app |
