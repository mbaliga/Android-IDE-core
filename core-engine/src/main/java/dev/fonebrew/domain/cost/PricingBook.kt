package dev.fonebrew.domain.cost

import org.json.JSONObject

/**
 * Per-model prices, **set by the user** (Cost epic, P2). Provider prices change and are not ours
 * to assert as authoritative (binding rule 8: don't invent the numbers) — so this is a book the
 * user fills, with a single, clearly-labelled fallback for anything unpriced. It backs the
 * "Provider pricing" config surface (the Compose form is 🎨; this is the model + persistence
 * codec it reads/writes). Pure Kotlin; JVM-tested.
 *
 * Model ids match the engines' `tokenizerId` (e.g. `cloud:claude-…`). On-device models cost no
 * money, so [priceFor] returns [UsagePricing.ON_DEVICE] for non-`cloud:` ids unless the user has
 * set an explicit price — time/energy is their real cost, not money (handoff thesis).
 */
data class PricingBook(
    val byModel: Map<String, UsagePricing> = emptyMap(),
    val fallback: UsagePricing = UsagePricing.CONSERVATIVE_DEFAULT,
) {
    /** The price for [modelId]: an explicit entry, else ON_DEVICE for local models, else [fallback]. */
    fun priceFor(modelId: String): UsagePricing =
        byModel[modelId]?.takeIf { it.settled } ?: if (isCloud(modelId)) fallback else UsagePricing.ON_DEVICE

    /** True when the user has set an explicit price for [modelId] (vs. a fallback/on-device guess). */
    fun isExplicit(modelId: String): Boolean = byModel[modelId]?.settled == true

    /** True for a bare zero from an older version: nobody has said yet whether [modelId] is free. */
    fun asksIfFree(modelId: String): Boolean = byModel[modelId]?.settled == false

    fun with(modelId: String, pricing: UsagePricing): PricingBook =
        copy(byModel = byModel + (modelId to pricing))

    fun without(modelId: String): PricingBook = copy(byModel = byModel - modelId)

    fun withFallback(pricing: UsagePricing): PricingBook = copy(fallback = pricing)

    private fun isCloud(modelId: String): Boolean = modelId.startsWith("cloud:")
}

/**
 * JSON (de)serialisation for persisting a [PricingBook] (the data-layer store writes this string, and it sits
 * in a copy of everything). Prices are [TokenPrice.millionths] under "inPerMillion" and "outPerMillion". Until
 * December 2026 they were whole smallest units for a thousand tokens under "in" and "out", which [decode]
 * still reads, without losing anything.
 */
object PricingCodec {
    private const val IN = "inPerMillion"
    private const val OUT = "outPerMillion"

    fun encode(book: PricingBook): String {
        val models = JSONObject()
        for ((id, p) in book.byModel) models.put(id, write(p))
        return JSONObject().put("fallback", write(book.fallback)).put("models", models).toString()
    }

    fun decode(json: String): PricingBook {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return PricingBook()
        val models = root.optJSONObject("models")
        val map = LinkedHashMap<String, UsagePricing>()
        if (models != null) for (key in models.keys()) models.optJSONObject(key)?.let { map[key] = read(it) }
        return PricingBook(map, root.optJSONObject("fallback")?.let(::read)?.takeIf { it.settled } ?: UsagePricing.CONSERVATIVE_DEFAULT)
    }

    private fun write(p: UsagePricing) = JSONObject().put(IN, p.input.millionths).put(OUT, p.output.millionths).also { if (p.saidFree) it.put("free", true) }

    private fun read(o: JSONObject): UsagePricing =
        if (o.has(IN) || o.has(OUT)) UsagePricing(TokenPrice(o.optLong(IN).coerceAtLeast(0)), TokenPrice(o.optLong(OUT).coerceAtLeast(0)), o.optBoolean("free"))
        else UsagePricing.perThousand(o.optLong("in"), o.optLong("out"))
}
