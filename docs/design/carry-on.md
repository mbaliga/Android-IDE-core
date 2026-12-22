# Work that carries on

A loop or an agent run takes minutes. It used to belong to the room that started it, so leaving the
room ended it. Now both belong to the app.

- **Loops:** `ui/loops/LoopRunState.kt`, one run at a time. The loop that ran shows its run when it is
  opened again; another loop says which one is running and offers to stop it.
- **The agent:** `data/AgentWork.kt`. The proposal waits for review however long the tab is closed.
  Nothing is written before that review, exactly as before.
- **Staying alive:** both hold `GenerationService` under their own name, and so does the chat. The
  service stops when the last one lets go. Android can still end the app under memory pressure, and
  then a run is lost. Runs are not resumed after that.
- **Being told:** `service/WorkNoticePoster.kt` posts a notification when something ends while
  Fonebrew is off screen, and "Your review is needed" when the agent has changes. The lock screen says
  only that something finished. The switch is in Settings, General.
- **Asking Android:** the permission question comes with the first long run, once. After that only the
  switch in Settings brings it up.

**Tested:** what is said and when (JVM), the agent's run without its tab (JVM). **Needs a phone:** that
the maker's battery rules leave a long run alone, and how the notifications look.
