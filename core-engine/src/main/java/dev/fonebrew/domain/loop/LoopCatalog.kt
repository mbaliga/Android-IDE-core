package dev.fonebrew.domain.loop

import dev.fonebrew.domain.bpmn.BpmnArchive
import dev.fonebrew.domain.council.PatternLibrary
import dev.fonebrew.domain.council.ReferencePattern

/**
 * Bridges the curated reference patterns (`domain/council/PatternLibrary`) into the
 * Loops world — the *floor* of loop distillation (docs/design/loop-distillation.md).
 * Each pattern becomes an **Unused** [Loop] whose [Loop.bpmnXml] is the pattern's BPMN
 * (its provenance — source/summary — already rides in the BPMN's start-event
 * `<fonebrew:meta>`). These are the seed loops the user can duplicate-to-edit.
 *
 * Pure Kotlin; JVM-tested.
 */
object LoopCatalog {

    fun fromPattern(pattern: ReferencePattern, id: String = "loop_${pattern.id}", now: Long = 0L): Loop =
        Loop(
            id = id,
            name = pattern.title,
            bpmnXml = BpmnArchive.write(pattern.graph),
            state = LoopState.UNUSED,
            createdAt = now,
            updatedAt = now,
        )

    /** The whole curated library (MoA, self-consistency, reflexion, debate) as seed loops. */
    fun reference(now: Long = 0L): List<Loop> = PatternLibrary.all.map { fromPattern(it, now = now) }

    /** What came with the app before, by the same [printOf] that drafts use. None of these did what it said. */
    private val before: Map<String, Set<String>> = mapOf(
        "loop_moa" to setOf(
            "9d83f103d46a6048dfe92431cf40d33ebe3455cdb86ce9924891dbc009243b4c",
            "4053d7181d0bf49e5ab4de3661103f7394b8bf92d27556f90a93283ecf4aba40",
            "c7d8ce4c5e600f445061ac4fce91e0cc2e390fafa2283bce23d0336fbfa50c5f",
        ),
        "loop_self-consistency" to setOf(
            "5e116b77ae516d9059c80e0732acd7e946d9dcc438f1e7dca817449e3a3f9515",
            "7854e4da3be8c6df444246ad9b9237f27c73533df3a35e492a25a408f5264888",
            "99333d1a30c23438a50dcef416fd5a5b71ad8a30b5f32cf7ae895b3397d36593",
        ),
        "loop_reflexion" to setOf(
            "aad7036c40a11c349d4550fafd6b27109a0f74875e2df3f5dfa0fb3f63e282a3",
            "a0a0e2b6e2dbdef063e4570d5093e55b93118b0f3704c76c4fe7107cd08cd057",
            "b540177599f8eaa5630b8109ccc457c04c5be1a2f128ee83d776c7c2c4eb8c18",
        ),
        "loop_debate" to setOf(
            "d2552e77eab3b41fd8ad722654214f8ab9aae0b5c1086a45acaf0b354367ea7b",
            "1f093105c55406d90d27422be4a18c44590921f3a62932b548dc862ebdc9915e",
            "022eacb2cf65c78b393ba33aa9ec5f9d4a815d8c63df2bcc29d5358f2d486bf2",
        ),
    )
    private val current by lazy { reference().associateBy { it.id } }

    /** Whether this is a drawing that came with the app in an older version, and that nobody has touched since. */
    fun isOutdated(id: String, bpmnXml: String?): Boolean = before[id]?.contains(printOf(bpmnXml)) == true

    /** Whether [loop] is just as it came with the app, now or in an older version, and so holds nobody's work. */
    fun asItCame(loop: Loop): Boolean {
        val here = current[loop.id] ?: return false
        return loop.name == here.name && (loop.bpmnXml == here.bpmnXml || isOutdated(loop.id, loop.bpmnXml))
    }

    /** [loop] as it comes with the app now, when it is an older one that nobody changed. Any other is given back as it is. */
    fun corrected(loop: Loop): Loop =
        if (asItCame(loop) && isOutdated(loop.id, loop.bpmnXml)) loop.copy(bpmnXml = current.getValue(loop.id).bpmnXml) else loop
}
