package dev.fonebrew.ui.state

import dev.fonebrew.domain.cost.MoneyText
import dev.fonebrew.domain.cost.PricingBook
import dev.fonebrew.domain.cost.TokenPrice
import dev.fonebrew.domain.cost.UsagePricing

/**
 * Where a [PricingRow]'s current [PricingRow.pricing] actually comes from — the label/glyph the
 * Provider-pricing form shows instead of ever leaning on colour (the owner is red-green
 * colorblind: state must never live in hue alone).
 */
enum class PriceOrigin {
    /** The user typed a price for this exact model ([PricingBook.isExplicit] is true). */
    EXPLICIT,

    /** No per-model price, but the *fallback* rate has itself been changed away from
     *  [UsagePricing.CONSERVATIVE_DEFAULT] — still a number the user chose, just not
     *  model-specific. */
    CUSTOM_FALLBACK,

    /** No per-model price and the fallback is still the built-in placeholder — a labelled
     *  guess, never presented as a real quote (`docs/design/cost.md`'s binding sovereignty
     *  stance: the engine never invents the numbers). */
    DEFAULT_PLACEHOLDER,
}

/** One row of the Provider-pricing form: a priceable model, its current effective prices,
 *  and where that price came from. */
data class PricingRow(
    /** The exact key [PricingBook.priceFor] uses — an engine's [dev.fonebrew.domain.model.
     *  ModelSpec.tokenizerId] (e.g. `cloud:claude-sonnet-4-5`), so a price set here is
     *  guaranteed to be the price a real turn on that model gets charged. */
    val tokenizerId: String,
    /** Human label for the row (e.g. "Anthropic · claude-sonnet-4-5"). */
    val label: String,
    val pricing: UsagePricing,
    val origin: PriceOrigin,
    /** An older version kept a bare 0 here. Nobody has said whether that means free. */
    val asksIfFree: Boolean = false,
)

/** One parsed price field: the raw text, the price, and what is wrong with it in words. A blank is no price
 *  and nothing wrong. A zero is turned back: that a model is free is said with its own choice, never by a
 *  number, because a limit can't stop a model that seems to cost nothing. */
data class RateField(val raw: String, val value: TokenPrice?, val error: String?) {
    val isValid: Boolean get() = error == null && value != null
}

/**
 * Pure presenter for the "Provider pricing" settings form (Cost epic, last mile —
 * `docs/design/cost.md`'s binding sovereignty stance: **the engine never invents the
 * numbers**). Every figure a [PricingRow] shows was either typed by the user or is the
 * clearly-[PriceOrigin]-labelled [UsagePricing.CONSERVATIVE_DEFAULT] placeholder — never
 * presented as a real quote, and never fetched (binding rule 1: no phoning home — pricing is
 * typed in, not looked up).
 *
 * No Android, no I/O, no clock: the Compose form + [dev.fonebrew.data.PricingStore] own
 * reading/writing the actual [PricingBook]; this object only derives row state and parses
 * input, so both are JVM-tested without a device.
 */
object PricingFormPresenter {

    /** One row per (tokenizerId, label) pair in [models], in the given order — the caller
     *  decides sort order (e.g. the provider list's own display order); this never re-sorts. */
    fun rows(book: PricingBook, models: List<Pair<String, String>>): List<PricingRow> =
        models.map { (tokenizerId, label) ->
            PricingRow(
                tokenizerId = tokenizerId,
                label = label,
                pricing = book.priceFor(tokenizerId),
                origin = originFor(book, tokenizerId),
                asksIfFree = book.asksIfFree(tokenizerId),
            )
        }

    /** [PriceOrigin] for one [tokenizerId] against [book] — see the enum's own KDoc for what
     *  each value means. */
    fun originFor(book: PricingBook, tokenizerId: String): PriceOrigin = when {
        book.isExplicit(tokenizerId) -> PriceOrigin.EXPLICIT
        book.fallback != UsagePricing.CONSERVATIVE_DEFAULT -> PriceOrigin.CUSTOM_FALLBACK
        else -> PriceOrigin.DEFAULT_PLACEHOLDER
    }

    /** One price for a million tokens, as the person typed it in [currency]. Never rounded: a price with more
     *  decimals than can be kept is turned back. */
    fun parseRate(raw: String, currency: String): RateField {
        val n = MoneyText.number(raw)
        val places = TokenPrice.PLACES + MoneyText.digits(currency)
        return when {
            raw.isBlank() -> RateField(raw, null, null)
            MoneyText.groupedByComma(raw) -> RateField(raw, null, MoneyText.NO_GROUPS)
            n == null -> RateField(raw, null, "Write a number.")
            n.signum() == 0 -> RateField(raw, null, "If it costs nothing, choose Free.")
            n.scale() > places -> RateField(raw, null, "Write it with $places decimals at most.")
            else -> runCatching { TokenPrice(n.movePointRight(places).longValueExact()) }
                .fold({ RateField(raw, it, null) }, { RateField(raw, null, "That is too much.") })
        }
    }

    /** What the form would save: both prices, or [UsagePricing.FREE] when the person said so. Null while there
     *  is nothing to save, which keeps Save off. */
    fun parsePricing(inputRaw: String, outputRaw: String, free: Boolean, currency: String): UsagePricing? {
        if (free) return UsagePricing.FREE
        val input = parseRate(inputRaw, currency).value ?: return null
        val output = parseRate(outputRaw, currency).value ?: return null
        return UsagePricing(input, output)
    }

    /** What a field starts with: a price the person set, or nothing. A guess is never put in their mouth. */
    fun draft(price: TokenPrice?, currency: String): String = price?.takeIf { !it.isZero }?.text(currency).orEmpty()
}
