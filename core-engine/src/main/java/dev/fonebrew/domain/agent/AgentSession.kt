package dev.fonebrew.domain.agent

import dev.fonebrew.domain.Role
import dev.fonebrew.domain.drift.Act
import dev.fonebrew.domain.drift.CourseWatch
import dev.fonebrew.domain.drift.DriftSign
import dev.fonebrew.domain.drift.SignKind
import dev.fonebrew.domain.diff.FileChange
import dev.fonebrew.domain.record.ApprovalDecision
import dev.fonebrew.domain.record.CheckResult
import dev.fonebrew.domain.record.Cost
import dev.fonebrew.domain.record.CostSource
import dev.fonebrew.domain.record.Fate
import dev.fonebrew.domain.record.FileAct
import dev.fonebrew.domain.record.RunEvent
import dev.fonebrew.domain.record.Sha
import dev.fonebrew.domain.record.TokenSource
import dev.fonebrew.domain.record.Words
import kotlinx.coroutines.CancellationException

/** Live hooks for the UI. Called on the caller's coroutine. */
interface AgentObserver {
    fun onStepStart(number: Int) {}
    fun onStep(step: AgentStep, totals: RunTotals) {}
    /** What the step log leaves out: the reply itself, what the model was fed, and who allowed what. */
    fun onEvent(event: RunEvent) {}
}

/** What the app looks up before the model's first turn: the names of the files, and calls it makes itself. */
data class Opening(val files: String = "", val calls: List<RawCall> = emptyList()) {
    companion object { val NONE = Opening() }
}

/**
 * The multi-step loop. Pure over [AgentTurnSource], a [ToolRegistry] and the workspace behind it,
 * so a scripted fake engine drives every path in a JVM test.
 *
 * Invariants this loop enforces itself (never trusting the engine or the tools):
 *  - tool calls are parsed ONLY from the model's own reply, never from tool-result text;
 *  - a malformed/unknown call is fed back as an error, counted, and never run or guessed;
 *  - every tool runs through the per-class [ConsentPolicy]; PER_CALL asks [gate] for that call;
 *  - what the app looks up before the first turn goes through the same consent, and only what needs no question;
 *  - the step cap, token, byte and malformed budgets stop the run with a stated [StopReason];
 *  - cancel is honoured between steps, between calls, and a cancelled reply is never executed.
 */
class AgentSession(
    private val registry: ToolRegistry,
    private val turns: AgentTurnSource,
    private val budgets: AgentBudgets = AgentBudgets(),
    private val policy: ConsentPolicy = ConsentPolicy(),
    private val gate: ConsentGate = ConsentGate.DENY_ALL,
    private val cancel: CancelToken = CancelToken(),
    private val observer: AgentObserver = object : AgentObserver {},
    private val mode: AgentMode = AgentMode.PROPOSE,
    /** Watches whether the run keeps to its course; null leaves only the limits. */
    private val course: CourseWatch? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    /** One block an answer, held to the shape of one: for a model on this phone. */
    private val oneCall: Boolean = false,
) {
    private fun bytes(s: String) = s.toByteArray(Charsets.UTF_8).size

    /** [workspace] only supplies the final change set / summary / files read; the tools in [registry] close over it. */
    suspend fun run(objective: String, seed: Map<String, String>, workspace: AgentWorkspace, opening: Opening = Opening.NONE): SessionOutcome {
        val messages = mutableListOf(
            AgentMessage(Role.SYSTEM, if (oneCall) AgentPrompt.oneCallAtATime(registry, budgets, mode) else AgentPrompt.system(registry, budgets, mode)),
            AgentMessage(Role.USER, AgentPrompt.user(objective, seed, look(opening))),
        )
        val closed = HashMap<String, String>()
        var grammar = if (oneCall) ToolGrammar.of(registry) else null
        var shakeUp = false
        var contextBytes = messages.sumOf { bytes(it.text) }
        val steps = mutableListOf<AgentStep>()
        var totals = RunTotals()
        var malformed = 0
        var stop: StopReason? = null
        var detail = ""
        val startedAt = clock()
        val saidLeftOut = HashSet<String>()

        fun end(r: StopReason, d: String) { if (stop == null) { stop = r; detail = d } }

        while (stop == null) {
            val n = steps.size + 1
            when {
                cancel.isCancelled -> { end(StopReason.CANCELLED, "stopped before step $n"); break }
                steps.size >= budgets.effectiveSteps -> { end(StopReason.STEP_LIMIT, "used all ${budgets.effectiveSteps} steps without finishing"); break }
                totals.knownTokens >= budgets.maxTotalTokens -> { end(StopReason.TOKEN_LIMIT, "${totals.knownTokens} tokens used, budget ${budgets.maxTotalTokens}"); break }
                contextBytes >= budgets.maxContextBytes -> { end(StopReason.BYTE_LIMIT, "$contextBytes bytes of context, budget ${budgets.maxContextBytes}"); break }
                budgets.maxWallMs?.let { clock() - startedAt >= it } == true -> { end(StopReason.TIME_LIMIT, "ran for ${(clock() - startedAt) / 60_000} minutes"); break }
                budgets.maxSpendMinor != null && totals.costUnknownSteps > 0 -> { end(StopReason.PRICE_UNKNOWN, "a spending limit is set, and there is no price for this model"); break }
                // A run on the phone costs nothing, so a limit of zero still lets it work.
                budgets.maxSpendMinor?.let { totals.costMinor > 0 && totals.costMinor >= it } == true -> { end(StopReason.SPEND_LIMIT, "the limit for this run is used up"); break }
            }
            val fitted = AgentMemory.fit(messages, budgets.maxPromptChars)
            for (name in fitted.leftOut) if (saidLeftOut.add(name)) observer.onEvent(
                RunEvent.ContextPart(step = n, part = "history", name = name, fate = Fate.LEFT_OUT, why = "older, and the model can hold only so much"),
            )
            observer.onStepStart(n)

            val reply = try {
                turns.next(fitted.messages.toList(), TurnLimits(budgets.maxStepOutputBytes, budgets.maxStepOutputTokens, oneCall, grammar, shakeUp))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val s = AgentStep(n, emptyList(), null, "model call failed")
                steps += s; totals = totals.plus(null)
                observer.onStep(s, totals)
                end(StopReason.ENGINE_ERROR, (e.message ?: e::class.java.simpleName).take(200))
                break
            }
            totals = totals.plus(reply.usage)
            observer.onEvent(
                RunEvent.ModelTurn(
                    step = n, inputTokens = reply.usage?.inputTokens, outputTokens = reply.usage?.outputTokens,
                    tokens = reply.usage?.let { if (it.estimated) TokenSource.ESTIMATED else TokenSource.REPORTED } ?: TokenSource.UNKNOWN,
                    cost = reply.usage?.costMinor?.let { Cost(CostSource.PRICE_LIST, it) } ?: Cost.UNKNOWN,
                    output = Words.of(reply.text),
                ),
            )

            if (cancel.isCancelled) {
                val s = AgentStep(n, emptyList(), reply.usage, "cancelled mid-step; reply discarded, nothing run")
                steps += s; observer.onStep(s, totals)
                end(StopReason.CANCELLED, "stopped during step $n")
                break
            }

            var text = if (oneCall) firstBlock(reply.text) else reply.text
            var note: String? = null
            if (bytes(text) > budgets.maxStepOutputBytes) {
                text = text.toByteArray(Charsets.UTF_8).copyOf(budgets.maxStepOutputBytes).toString(Charsets.UTF_8)
                note = "reply cut at ${budgets.maxStepOutputBytes} bytes"
            }
            messages += AgentMessage(Role.ASSISTANT, text)

            val parsed = ToolCallParser.parse(text)
            val calls = mutableListOf<StepCall>()
            val feedback = StringBuilder()
            val signs = mutableListOf<DriftSign>()
            var byteLimitHit = false
            var again = reply.ranOn
            val malformedBefore = malformed

            fun feed(tool: String, subject: String, ok: Boolean, data: String) {
                var d = data
                if (bytes(d) > budgets.maxResultBytes) {
                    d = d.toByteArray(Charsets.UTF_8).copyOf(budgets.maxResultBytes).toString(Charsets.UTF_8) +
                        "\n[truncated at ${budgets.maxResultBytes} bytes]"
                }
                var fate = if (d === data) Fate.INCLUDED else Fate.SHORTENED
                var block = ToolResultFormat.wrap(tool, subject, ok, d)
                if (contextBytes + bytes(feedback.toString()) + bytes(block) > budgets.maxContextBytes) {
                    byteLimitHit = true
                    fate = Fate.LEFT_OUT
                    block = ToolResultFormat.wrap(tool, subject, false, "context byte budget exhausted; this result was omitted")
                }
                observer.onEvent(
                    RunEvent.ContextPart(
                        step = n, part = "tool_result", name = tool, fate = fate,
                        bytesBefore = bytes(data).toLong(), bytesAfter = if (fate == Fate.LEFT_OUT) 0 else bytes(d).toLong(),
                        why = when (fate) { Fate.SHORTENED -> "over the size one result may take"; Fate.LEFT_OUT -> "no room left for it"; else -> null },
                        text = Words.of(data),
                    ),
                )
                feedback.append(block).append('\n')
            }

            if (reply.ranOn && parsed.calls.isEmpty()) {
                malformed++
                calls += StepCall("(none)", "", CallStatus.ERROR, "it kept repeating itself, so it was stopped")
                feed("agent", "stopped", false, "You were repeating yourself, so the app stopped you and nothing was run. Say in one line what you will do, then write one tool block and end it.")
            } else if (parsed.isEmpty) {
                malformed++
                calls += StepCall("(none)", "", CallStatus.ERROR, "no tool block in the reply")
                feed("agent", "no tool call", false, "Your reply contained no tool block. Reply with a tool block, written exactly as shown at the start.")
            }
            for (e in if (reply.ranOn) emptyList() else parsed.errors) {
                malformed++
                calls += StepCall(e.tool ?: "(unknown)", "", CallStatus.ERROR, e.message)
                feed(e.tool ?: "agent", "malformed call", false, e.message)
            }
            var executed = 0
            var finished = false
            for (written in parsed.calls) {
                val raw = registry.settle(written)
                val argsSummary = summarizeArgs(raw)
                if (finished) {
                    calls += StepCall(raw.name, argsSummary, CallStatus.REFUSED, "not run: the agent already finished")
                    continue
                }
                if (cancel.isCancelled) {
                    calls += StepCall(raw.name, argsSummary, CallStatus.REFUSED, "not run: stopped by you")
                    continue
                }
                if (executed >= AgentBudgets.MAX_CALLS_PER_STEP) {
                    calls += StepCall(raw.name, argsSummary, CallStatus.REFUSED, "not run: more than ${AgentBudgets.MAX_CALLS_PER_STEP} calls in one step")
                    feed(raw.name, "not run", false, "Too many calls in one step; this one was not run. Send fewer calls per reply.")
                    continue
                }
                when (val v = registry.validate(raw)) {
                    is ToolRegistry.Validated.Bad -> {
                        malformed++
                        calls += StepCall(raw.name, argsSummary, CallStatus.ERROR, v.message)
                        feed(raw.name, "invalid call", false, v.message)
                    }
                    is ToolRegistry.Validated.Ok -> {
                        val standing = v.spec.name in policy.allowedForRun && !v.spec.askAgain()
                        val consent = if (standing) Consent.AUTO else policy.forEffect(v.spec.effect)
                        if (standing) observer.onEvent(RunEvent.Approval(v.spec.name, v.spec.effect.name.lowercase(), argsSummary, ApprovalDecision.ALLOWED_FOR_RUN, step = n))
                        val allowed = when (consent) {
                            Consent.AUTO -> true
                            Consent.DENY -> false
                            Consent.PER_CALL -> gate.approve(ConsentRequest(v.spec.name, v.spec.effect, argsSummary, raw.body, about(v))).also { yes ->
                                val said = if (yes) ApprovalDecision.ALLOWED_ONCE else ApprovalDecision.REFUSED
                                observer.onEvent(RunEvent.Approval(v.spec.name, v.spec.effect.name.lowercase(), argsSummary, said, step = n))
                            }
                        }
                        if (!allowed) {
                            val why = if (consent == Consent.DENY) "this kind of tool (${v.spec.effect}) is denied" else "you did not approve this call"
                            calls += StepCall(raw.name, argsSummary, CallStatus.REFUSED, "not run: $why")
                            feed(raw.name, "refused", false, "Not run: $why.")
                        } else {
                            executed++
                            val r = try {
                                v.spec.execute(v.args)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                ToolResult.error("tool failed: ${(e.message ?: e::class.java.simpleName).take(120)}")
                            }
                            calls += StepCall(raw.name, argsSummary, if (r.ok) CallStatus.OK else CallStatus.ERROR, r.summary)
                            feed(raw.name, r.summary, r.ok, r.data.ifEmpty { r.summary })
                            r.next?.let { feedback.append("From the app: ").append(it).append('\n') }
                            if (r.again) again = true
                            if (oneCall) {
                                val before = closed.keys.toSet()
                                if (r.ok) closed.values.removeAll { it == raw.name } else r.instead?.let { closed[raw.name] = it }
                                if (closed.keys != before) grammar = ToolGrammar.of(registry, closed.keys)
                            }
                            r.wrote?.let { w -> observer.onEvent(RunEvent.FileTouch(w.path, w.act(), w.before?.let(Sha::hex), w.after?.let(Sha::hex), Words.of(FileChange(w.path, w.before.orEmpty(), w.after.orEmpty()).unifiedDiff()), step = n)) }
                            r.committed?.let { observer.onEvent(RunEvent.CommitMade(it, message = raw.body?.let(Words::of))) }
                            course?.watcher?.see(
                                Act(n, raw.name, v.spec.kind, argsSummary + (raw.body?.hashCode() ?: ""), r.data.ifEmpty { r.summary }, r.ok, r.wrote?.path ?: raw.args["path"], r.wrote?.before, r.wrote?.after),
                            )?.let(signs::add)
                            if (r.ok && v.spec.terminal) finished = true
                        }
                    }
                }
            }
            if (executed > 0 && malformed == malformedBefore) malformed = 0
            shakeUp = again
            contextBytes += bytes(feedback.toString())
            val step = AgentStep(n, calls, reply.usage, note)
            steps += step
            observer.onStep(step, totals)
            if (!finished && !cancel.isCancelled && course != null) {
                course.watcher.endOfStep(n)?.let(signs::add)
                if (n % course.judgeEvery == 0) offTask(course, objective, steps, n)?.let(signs::add)
                shakeUp = shakeUp || signs.isNotEmpty()
                for (sign in signs) {
                    val ask = course.needsPerson(sign)
                    val goOn = !ask || course.gate.mayGoOn(sign)
                    observer.onEvent(RunEvent.Check("course", if (goOn) CheckResult.WARNING else CheckResult.STOPPED, Words.of("${sign.kind.label}. ${sign.detail}"), step = n))
                    if (!goOn) { end(StopReason.OFF_COURSE, sign.detail); break }
                    feedback.append("Note from the app: ").append(sign.detail).append(if (ask) ". The user said to go on.\n" else ". Try something different, or finish and say what is left.\n")
                }
            }
            if (finished) end(StopReason.FINISHED, workspace.finishSummary?.takeIf { it.isNotBlank() } ?: "finished")
            else if (cancel.isCancelled) end(StopReason.CANCELLED, "stopped during step $n")
            else if (malformed > budgets.maxMalformed) end(StopReason.MALFORMED_LIMIT, "$malformed malformed calls in a row, allowed ${budgets.maxMalformed}")
            else if (byteLimitHit) end(StopReason.BYTE_LIMIT, "$contextBytes bytes of context, budget ${budgets.maxContextBytes}")
            else if (oneCall && again && calls.none { it.status == CallStatus.OK }) {
                // A small model copies what stands in front of it. So an answer that only said the same again is
                // taken out, and the app's word on it goes to the end of what came before. The record keeps it.
                messages.removeAt(messages.lastIndex)
                val last = messages.last()
                messages[messages.lastIndex] = last.copy(text = last.text.substringBefore(TRIED).trimEnd() + "\n\n$TRIED\n" + feedback)
            } else messages += AgentMessage(Role.USER, feedback.toString())
        }
        return SessionOutcome(
            stop = stop!!, stopDetail = detail, steps = steps,
            changeSet = workspace.changeSet(), summary = workspace.finishSummary,
            filesRead = workspace.filesRead, totals = totals,
        )
    }

    /** A question is still asked when what belongs beside it can't be found. */
    private suspend fun about(v: ToolRegistry.Validated.Ok): Asking? = try {
        v.spec.asking(v.args)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Runs what [opening] names, if it may run without a question, and gives back what the model is told of it. */
    private suspend fun look(opening: Opening): String = buildString {
        if (opening.files.isNotEmpty()) append(ToolResultFormat.wrap("files", "in the project", true, opening.files)).append('\n')
        for (raw in opening.calls) {
            val v = registry.validate(raw) as? ToolRegistry.Validated.Ok ?: continue
            val standing = v.spec.name in policy.allowedForRun && !v.spec.askAgain()
            if (!standing && policy.forEffect(v.spec.effect) != Consent.AUTO) continue
            val args = summarizeArgs(raw)
            if (standing) observer.onEvent(RunEvent.Approval(v.spec.name, v.spec.effect.name.lowercase(), args, ApprovalDecision.ALLOWED_FOR_RUN, step = 0))
            val r = try { v.spec.execute(v.args) } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }
            val all = r.data.ifEmpty { r.summary }
            val short = bytes(all) > budgets.maxResultBytes
            val d = if (!short) all else all.toByteArray(Charsets.UTF_8).copyOf(budgets.maxResultBytes).toString(Charsets.UTF_8) + "\n[truncated at ${budgets.maxResultBytes} bytes]"
            observer.onEvent(
                RunEvent.ContextPart(
                    step = 0, part = "tool_result", name = raw.name, fate = if (short) Fate.SHORTENED else Fate.INCLUDED,
                    bytesBefore = bytes(all).toLong(), bytesAfter = bytes(d).toLong(), text = Words.of(all),
                ),
            )
            append(ToolResultFormat.wrap(raw.name, r.summary, r.ok, d)).append('\n')
            r.next?.let { append("From the app: ").append(it).append('\n') }
        }
    }

    /** Whatever a model writes after its first finished block is made up, because nothing has run yet. */
    private fun firstBlock(text: String): String {
        val open = text.indexOf(ToolCallParser.OPEN)
        val end = if (open < 0) -1 else text.indexOf(ToolCallParser.END, open)
        return if (end < 0) text else text.substring(0, end + ToolCallParser.END.length)
    }

    private suspend fun offTask(course: CourseWatch, objective: String, steps: List<AgentStep>, n: Int): DriftSign? {
        val judge = course.judge ?: return null
        val lately = steps.takeLast(course.judgeEvery).flatMap { s -> s.calls.map { "${it.tool} ${it.argsSummary}: ${it.summary}".take(160) } }
        val o = try { judge.ask(objective, lately) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        if (o == null) { observer.onEvent(RunEvent.Check("on task", CheckResult.NOT_RUN, step = n)); return null }
        observer.onEvent(RunEvent.Check("on task", if (o.onTask) CheckResult.OK else CheckResult.WARNING, by = o.by, step = n))
        return if (o.onTask) null else DriftSign(SignKind.OFF_TASK, n, "${o.by} thinks the last steps have left the task")
    }

    private companion object {
        /** A name cut short is a different name. */
        val WHOLE = setOf("path", "dir", "file", "url", "branch")
        const val TRIED = "Your last answer did the same as before, so it isn't repeated here. What the app said to it:"
    }

    private fun Wrote.act() = when { before == null -> FileAct.CREATED; after == null -> FileAct.DELETED; else -> FileAct.MODIFIED }

    private fun summarizeArgs(c: RawCall): String =
        c.args.entries.joinToString(", ") { "${it.key}=${if (it.key in WHOLE) it.value.take(400) else if (it.value.length > 60) it.value.take(59) + "\u2026" else it.value}" } + if (c.body != null) ", body ${bytes(c.body)} bytes" else ""
}
