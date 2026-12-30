# This phone chooses who answers

22 December 2026. `domain/choose/WhoAnswers` decides, `data/Chooser` runs the model that is asked and keeps
the settings, and `ui/rooms/ChooserScreen` is where a person says who takes part. None of it has been tried
on a real phone.

## How it decides

1. **Plain rules first.** A model that can't see a picture, search the web or read that much is passed over.
   A message that holds what looks like a key or a password never goes to a cloud model, and neither does
   anything after it in that chat, or with a document that holds one, because the whole chat is sent. If no
   model on this phone is left to choose, the chat says so; a cloud model never steps in. Nothing
   goes there from a chat that has used up its limit. If one model is left, it answers and nothing is asked.
2. **Then a model on this phone.** It is shown the message and a numbered list of who may answer, each with the
   words the person wrote about it, and it can answer only with a number: the engine holds it to a grammar.
   The model that is loaded already is the one asked. If none is, it is the smallest from about 4B up, or else the
   biggest there is. The list doesn't say who is in the cloud, because small models took "large" to mean better.
3. **Unsure means here.** How sure it was is the probability that the model gave its own answer. Under one half,
   a pick in the cloud is dropped and the first model on this phone answers.

The choice, who made it, how sure it was and why are kept with the answer and shown under it. In a run by a
loop or the agent it is a `choice` line in the run's record.

## Where it works

- **Chats.** "Let this phone choose" is one more model in the model sheet. "Try again" chooses again.
- **Loops.** A step that names a model keeps it. The rest are settled before the first step runs, so the run
  sheet can say which cloud models might be used. A run nobody is watching never gets a cloud model this way. A run
  somebody started asks before it uses a cloud model that was picked, and a no gives the step to a model here.
- **The agent.** One model is chosen for the whole run, from the task as it was written.

## Defaults taken

- Off until it is turned on. Turning it on lets in the models on this phone and no cloud model.
- A cloud model is let in by hand, and each time one is picked the app asks before anything is sent. That can
  be turned off. In voice mode there is nobody looking at the screen, so it stays on the phone instead.
- What each model is for starts as a guess from its name and size. The person's own words replace it.
- One half as the line for "sure" was chosen by hand. `RealModelChoiceTest` measures how often small models
  pick as a person would on 24 made up messages. On 23 December 2026, on a computer: Qwen2.5 7B 24, Gemma 3 4B
  23, Qwen3 4B and Qwen2.5-Coder 7B 21, Qwen2.5 3B 16, Qwen2.5-Coder 3B 14. Nobody has measured it on real ones.
- Changing the model on the phone takes seconds, because a phone holds one at a time.
