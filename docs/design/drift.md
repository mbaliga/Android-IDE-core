# When a run leaves its course

22 December 2026. For coding work by the agent and for loops. It has nothing to do with the self reflection
features, which stay off.

## What is watched

`domain/drift/RunWatcher` goes by what a run did, with no model and no network, and gives the same answer each
time. Every sign is a plain fact and not a guess at why:

| Sign | When |
|---|---|
| Doing the same thing again | the same call with the same result three times and no change between |
| The same test failure after several fixes | three failing runs that say the same, with changes between them |
| Undoing and redoing its own changes | a file back at an earlier text twice |
| Making the tests check less | an edit to a test file that takes checks out or skips one, or, right after a failure, changes what one expects |
| Changing files outside what you asked about | a write outside the paths the run was given |
| Several steps with nothing new | six steps without a new file, change or result |

`LoopWatcher` does the same for the answers of a loop's model steps. With "Check that it stays on the task" on,
a model on this phone is also asked now and then whether the last steps are still about the task. That is an
opinion, and the record names the model that gave it.

## What happens then

A lighter sign is told to the model, which is asked to try something else. A heavier one stops the run and
asks the person; with nobody there the run ends. Either way it is a `check` line in the run's record.

## What it was tried on

- Made up runs in `RunWatcherTest` and `LoopWatcherTest`.
- The runs of `RealModelAgentTest`, where small models do small jobs with real files and tests.

The numbers in `WatchLimits` were chosen by hand. How often a sign is right, and how often one is missed, on
someone's real sessions isn't known. The records the app keeps, and the sessions it reads in from Claude Code
and Codex, are what it can be measured on once there are some.
