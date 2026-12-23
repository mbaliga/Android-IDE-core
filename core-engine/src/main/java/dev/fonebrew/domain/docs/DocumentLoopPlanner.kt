package dev.fonebrew.domain.docs

import dev.fonebrew.domain.bpmn.Bounds
import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.bpmn.BpmnEdge
import dev.fonebrew.domain.bpmn.BpmnGraph
import dev.fonebrew.domain.bpmn.BpmnNode
import dev.fonebrew.domain.bpmn.BpmnNodeKind
import dev.fonebrew.domain.council.Generator
import dev.fonebrew.domain.loop.Loop
import dev.fonebrew.domain.loop.LoopState

/** A loop a document could become, before it is made. */
data class ProposedLoop(val name: String, val goal: String, val steps: List<Step>, val check: String) {
    /** [sections] are indices into the document's sections: where this step reads. */
    data class Step(val name: String, val instruction: String, val sections: List<Int>)

    val sections: List<Int> get() = steps.flatMap { it.sections }.distinct().sorted()
}

sealed interface PlanResult {
    /** [sectionsRead] of [sectionsTotal]: a long document is sampled, and the person is told so. */
    data class Ok(val loops: List<ProposedLoop>, val sectionsRead: Int, val sectionsTotal: Int) : PlanResult
    data class Failed(val reason: String) : PlanResult
}

/** The keys a loop made from a document carries, on its start event and on each of its steps. */
object DocLoopKeys {
    const val DOC_ID = "docId"
    const val DOC_TITLE = "docTitle"
    /** Section indices, comma separated. */
    const val SECTIONS = "docSections"
    const val PLACES = "docPlaces"

    fun sections(ext: Map<String, String>): Set<Int> = ext[SECTIONS].orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
}

/**
 * Reads a document and proposes loops that follow what it says.
 *
 * The model does the understanding: it says what could be done with the document, in what steps, and
 * which places each step needs. This class does the building, so what comes out is always a graph
 * that runs. A document longer than the model can read at once is read in pieces, taking notes, and
 * the plan is made from the notes. When a loop runs, every step looks its places up again in the
 * document itself (see [GroundedGenerator]), so nothing rests on the notes.
 */
class DocumentLoopPlanner(
    private val model: Generator,
    /** Tokens of document the model can take in one request. */
    private val room: Int,
) {
    suspend fun plan(
        search: DocSearch,
        wish: String = "",
        onProgress: suspend (String) -> Unit = {},
    ): PlanResult {
        val doc = search.document
        val sections = doc.sections
        if (sections.isEmpty()) return PlanResult.Failed("There is nothing in that document to work from.")

        // A chat isn't read for what it says but for how the answer in it was reached.
        @Suppress("NAME_SHADOWING")
        val wish = wish.ifBlank { if (doc.kind == DocKind.CHAT) CHAT_WISH else "" }
        val whole = sections.indices.map { numbered(it, sections[it].label, sections[it].text) }
        val read: Set<Int>
        val source: String
        if (whole.sumOf(::roughTokens) <= room) {
            read = sections.indices.toSet()
            source = "DOCUMENT\n" + whole.joinToString("\n\n")
            onProgress("Working out the steps")
        } else {
            val batches = batches(search, wish)
            read = batches.flatten().map { it.section }.toSet()
            val notes = StringBuilder()
            batches.forEachIndexed { i, batch ->
                val labels = Grounding.placesText(batch.map { it.label })
                onProgress("Reading ${labels.replaceFirstChar { it.lowercase() }} (${i + 1} of ${batches.size})")
                val text = batch.groupBy { it.section }.entries.joinToString("\n\n") { (s, ps) -> numbered(s, sections[s].label, ps.joinToString("\n") { it.text }) }
                val note = model.complete(NOTES, "TITLE: ${doc.title}\n${wishLine(wish)}\n$text").trim()
                notes.append(clip(note, room / batches.size)).append("\n\n")
            }
            source = "NOTES FROM THE DOCUMENT\n$notes"
            onProgress("Working out the steps")
        }

        var hint = ""
        repeat(2) {
            val raw = model.complete(SYSTEM, "$hint" + "TITLE: ${doc.title}\n${wishLine(wish)}\n$source")
            val loops = parse(raw, sections.size)
            if (loops.isNotEmpty()) return PlanResult.Ok(loops, read.size, sections.size)
            hint = "Your last answer did not use the lines asked for. Start with LOOP: and use only those lines.\n\n"
        }
        return PlanResult.Failed("The model read it but didn't give steps that could be used. Try again, say what you want it to do, or pick a larger model.")
    }

    /** The passages to read, in batches the model can hold: everything, or the best spread of it. */
    private fun batches(search: DocSearch, wish: String): List<List<Passage>> {
        val most = room * MAX_BATCHES
        val chosen = if (search.tokens <= most) search.passages else {
            val spread = search.spread(if (wish.isBlank()) most else most / 2)
            val asked = if (wish.isBlank()) emptyList() else DocSearch.select(listOf(search), wish, most / 2)
            (spread + asked).distinctBy { it.order }.sortedBy { it.order }
        }
        val out = ArrayList<MutableList<Passage>>()
        var spent = Int.MAX_VALUE
        for (p in chosen) {
            val c = DocSearch.cost(p)
            if (spent + c.toLong() > room) { out += ArrayList<Passage>(); spent = 0 }
            out.last() += p
            spent += c
        }
        return out
    }

    companion object {
        const val MAX_BATCHES = 8
        const val MAX_LOOPS = 3
        const val MAX_STEPS = 7

        private const val CHAT_WISH =
            "This is a chat in which something was worked out. Make one loop that does the same work again for a new case: the steps that led to the answer, " +
                "without the wrong turns, and with what was settled along the way as its rules."

        private val NOTES =
            "You are reading part of a document so that someone can plan work from it. Each part starts with its number in square brackets.\n" +
                "Write short notes on what a person would act on: procedures, rules, limits, figures, decisions, criteria, deadlines.\n" +
                "Begin every note with the number of the part it came from, like [12]. At most 12 notes. Add nothing that is not in the text."

        private val SYSTEM =
            "You turn a document into loops. A loop is a short list of steps a model carries out for someone, using the document as its reference, and then checks.\n" +
                "Each part of the document starts with its number in square brackets.\n" +
                "Suggest between 1 and $MAX_LOOPS loops that this document is really useful for. If the person says what they want, make only that loop.\n" +
                "Reply with only these lines, for each loop in turn:\n" +
                "LOOP: <a name of two to five words>\n" +
                "GOAL: <one sentence on what the person gets from running it>\n" +
                "STEP: <two or three words> | <what to do, in one or two sentences, naming the rules or figures to use> | <the numbers of the parts it needs, like 3-5, 8>\n" +
                "CHECK: <what the answer must satisfy, taken from the document>\n" +
                "Give each loop 2 to 5 STEP lines."

        private fun wishLine(wish: String) = if (wish.isBlank()) "" else "THE PERSON WANTS: ${wish.trim()}\n"
        private fun numbered(i: Int, label: String, text: String) = "[${i + 1}] $label\n$text"

        private fun clip(text: String, tokens: Int): String {
            if (roughTokens(text) <= tokens) return text
            val cut = text.substring(0, (text.length.toLong() * tokens / roughTokens(text)).toInt())
            return cut.substringBeforeLast('\n', cut)
        }

        fun parse(raw: String, sectionCount: Int): List<ProposedLoop> {
            class Draft(val name: String) { var goal = ""; var check = ""; val steps = ArrayList<ProposedLoop.Step>() }
            val drafts = ArrayList<Draft>()
            for (line in raw.lines()) {
                // Small models dress lines up: "**STEP 2:** ..." and "- STEP: ..." both mean STEP.
                val m = LINE.matchEntire(line.trim()) ?: continue
                val value = clean(m.groupValues[2])
                if (value.isEmpty()) continue
                when (m.groupValues[1].uppercase()) {
                    "LOOP" -> drafts += Draft(value.take(60))
                    "GOAL" -> drafts.lastOrNull()?.let { if (it.goal.isEmpty()) it.goal = value }
                    "CHECK" -> drafts.lastOrNull()?.let { if (it.check.isEmpty()) it.check = value }
                    "STEP" -> {
                        val d = drafts.lastOrNull() ?: Draft("").also(drafts::add)
                        val cells = value.split('|').map(::clean).filter { it.isNotEmpty() }
                        val last = cells.lastOrNull().orEmpty()
                        val hasPlaces = cells.size > 1 && NUMBERS.matches(last)
                        val said = if (hasPlaces) cells.dropLast(1) else cells
                        val instruction = if (said.size > 1) said.drop(1).joinToString(" ") else said.firstOrNull().orEmpty()
                        if (instruction.isNotEmpty() && d.steps.size < MAX_STEPS) {
                            val name = if (said.size > 1) said.first() else instruction.split(' ').take(4).joinToString(" ")
                            d.steps += ProposedLoop.Step(name.trimEnd('.', ',').take(40), instruction, if (hasPlaces) numbers(last, sectionCount) else emptyList())
                        }
                    }
                }
            }
            return drafts.filter { it.steps.isNotEmpty() }.take(MAX_LOOPS).mapIndexed { i, d ->
                ProposedLoop(
                    name = d.name.ifEmpty { d.goal.split(' ').take(5).joinToString(" ").ifEmpty { "Loop ${i + 1}" } },
                    goal = d.goal.ifEmpty { d.steps.last().instruction },
                    steps = d.steps,
                    check = d.check.ifEmpty { "Every statement is supported by the document." },
                )
            }
        }

        /** "3-5, 8" to section indices 2, 3, 4 and 7, dropping any the document doesn't have. */
        internal fun numbers(text: String, count: Int): List<Int> {
            val out = java.util.TreeSet<Int>()
            for (m in RANGE.findAll(text)) {
                val a = m.groupValues[1].toIntOrNull() ?: continue
                val b = m.groupValues[2].toIntOrNull() ?: a
                for (n in a..minOf(b, a + 60)) if (n in 1..count) out += n - 1
            }
            return out.toList()
        }

        private fun clean(s: String) = s.replace("**", "").replace("__", "").replace('`', ' ').replace(Regex("\\s+"), " ").trim().trim('<', '>').trim()

        private val LINE = Regex("[\\s>#*\\-•]*(?:\\d+[.)]\\s*)?[*_]*(LOOP|GOAL|STEP|CHECK)\\b\\s*\\d*\\s*[*_]*\\s*[:：][*_]*\\s*(.*)", RegexOption.IGNORE_CASE)
        private val NUMBERS = Regex("(?i)[\\[(]*(?:none|n/a|all|(?:parts?|pages?|slides?|sections?)?\\s*\\[?\\d+.*)[\\])]*")
        private val RANGE = Regex("(\\d{1,5})\\]?(?:\\s*(?:-|–|to)\\s*\\[?(\\d{1,5}))?")

        /**
         * The proposal as a loop: its steps in a line, then a check that sends a poor answer back
         * once more round and lets a good one through.
         */
        fun build(
            loop: ProposedLoop,
            docId: String,
            document: ReadDocument,
            id: String,
            madeBy: String,
            madeOn: String,
            now: Long,
        ): Loop {
            fun places(sections: Collection<Int>) = Grounding.placesText(sections.sorted().mapNotNull { document.sections.getOrNull(it)?.label })
            fun ground(sections: Collection<Int>) = linkedMapOf(DocLoopKeys.DOC_ID to docId, DocLoopKeys.DOC_TITLE to document.title).apply {
                if (sections.isNotEmpty()) {
                    put(DocLoopKeys.SECTIONS, sections.sorted().joinToString(","))
                    put(DocLoopKeys.PLACES, places(sections))
                }
            }
            val nodes = ArrayList<BpmnNode>()
            val edges = ArrayList<BpmnEdge>()
            nodes += BpmnNode(
                "start", BpmnNodeKind.START_EVENT, "Start", Bounds(40.0, 140.0, 36.0, 36.0),
                ground(loop.sections) + linkedMapOf(
                    "objective" to loop.goal, "source" to document.title, "pattern" to "document",
                    "distilledBy" to madeBy, "distilledOn" to madeOn, "summary" to loop.goal,
                ),
            )
            var prev = "start"
            loop.steps.forEachIndexed { i, s ->
                val nid = "step${i + 1}"
                nodes += BpmnNode(
                    nid, BpmnNodeKind.SERVICE_TASK, s.name, Bounds(160.0 * (i + 1), 110.0, 130.0, 64.0),
                    linkedMapOf("role" to s.name, "systemPrompt" to s.instruction) + ground(s.sections),
                )
                edges += BpmnEdge("e${i + 1}", prev, nid)
                prev = nid
            }
            val n = loop.steps.size
            nodes += BpmnNode(
                "check", BpmnNodeKind.SERVICE_TASK, "Check", Bounds(160.0 * (n + 1), 110.0, 130.0, 64.0),
                linkedMapOf(
                    "role" to "Check",
                    "systemPrompt" to "Check the work so far against the document. It must satisfy this: ${loop.check} " +
                        "If it does, start your reply with APPROVE and then give the finished answer in full. " +
                        "If it does not, start with REFINE and list what to put right.",
                ) + ground(loop.sections),
            )
            edges += BpmnEdge("e${n + 1}", prev, "check")
            nodes += BpmnNode("holds", BpmnNodeKind.EXCLUSIVE_GATEWAY, "Does it hold up?", Bounds(160.0 * (n + 2), 117.0, 50.0, 50.0))
            edges += BpmnEdge("e${n + 2}", "check", "holds")
            nodes += BpmnNode("end", BpmnNodeKind.END_EVENT, "Done", Bounds(160.0 * (n + 3), 124.0, 36.0, 36.0))
            edges += BpmnEdge("yes", "holds", "end", name = "yes", condition = "approved")
            edges += BpmnEdge("no", "holds", prev, name = "no", condition = "!approved")
            val graph = BpmnGraph(id, loop.name, nodes, edges)
            return Loop(id = id, name = loop.name, bpmnXml = BpmnArchive.write(graph), state = LoopState.UNUSED, createdAt = now, updatedAt = now)
        }
    }
}
