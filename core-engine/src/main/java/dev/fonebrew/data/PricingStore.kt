package dev.fonebrew.data

import android.content.Context
import dev.fonebrew.domain.cost.CurrencyPref
import dev.fonebrew.domain.cost.PricingBook
import dev.fonebrew.domain.cost.PricingCodec
import dev.fonebrew.domain.cost.Till
import dev.fonebrew.domain.cost.UsagePricing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists the user's [PricingBook] (Cost epic G1 / P2) plus their **display-currency**
 * preference — an ISO-4217 code, nothing more ([CurrencyPref]: no exchange rate is ever
 * fetched, binding rule 1). Prices are the user's to set, not ours to assert (binding rule 8) —
 * this just remembers what they entered, serialised by [PricingCodec] in private
 * SharedPreferences. Read it to price a finished cloud turn, or to label a cost figure with the
 * right currency symbol.
 */
class PricingStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("fonebrew.pricing", Context.MODE_PRIVATE)
    private val over = context.applicationContext
        .getSharedPreferences("fonebrew.tills", Context.MODE_PRIVATE)
    private val tills = HashMap<String, Till>()

    private val _book = MutableStateFlow(load())
    val book: StateFlow<PricingBook> = _book.asStateFlow()

    private val _currencyCode = MutableStateFlow(loadCurrencyCode())
    /** ISO-4217 code every cost figure should be labelled with (default [CurrencyPref.DEFAULT]).
     *  A plain text/pick preference — this store never fetches or infers an exchange rate. */
    val currencyCode: StateFlow<String> = _currencyCode.asStateFlow()

    private val _moneySince = MutableStateFlow(prefs.getLong(SINCE_KEY, 0))
    /** When the currency last changed. What was spent before is in another one, so it isn't added to what came after. */
    val moneySince: StateFlow<Long> = _moneySince.asStateFlow()

    fun set(book: PricingBook) {
        prefs.edit().putString(KEY, PricingCodec.encode(book)).apply()
        _book.value = book
    }

    fun setPrice(modelId: String, pricing: UsagePricing) = set(book.value.with(modelId, pricing))
    fun setFallback(pricing: UsagePricing) = set(book.value.withFallback(pricing))
    fun clear(modelId: String) = set(book.value.without(modelId))

    /** The currency alone, for a copy that brings its prices along. A person who changes it goes through [MoneySettings]. */
    fun setCurrencyCode(code: String) {
        val normalized = CurrencyPref.normalize(code)
        prefs.edit().putString(CURRENCY_KEY, normalized).apply()
        _currencyCode.value = normalized
    }

    /** Another currency from [now] on. Prices were typed in the old one, so none of them is right any more. */
    fun startCurrency(code: String, now: Long = System.currentTimeMillis()) {
        setCurrencyCode(code)
        set(PricingBook())
        prefs.edit().putLong(SINCE_KEY, now).apply()
        _moneySince.value = now
        synchronized(tills) { tills.clear() }
        over.edit().clear().apply()
    }

    /** The one till for [what] is priced under, such as a chat. What it has over is kept when the app closes. */
    fun till(what: String): Till = synchronized(tills) {
        tills.getOrPut(what) { Till(over.getLong(what, 0)) { over.edit().putLong(what, it).apply() } }
    }

    /** True once limits are known to be in the currency's own smallest unit ([MoneySettings.putLimitsRight]). */
    var limitsInOwnUnits: Boolean
        get() = prefs.getBoolean(UNITS_KEY, false)
        set(v) { prefs.edit().putBoolean(UNITS_KEY, v).apply() }

    private fun load(): PricingBook {
        val kept = prefs.getString(KEY, null) ?: return PricingBook()
        val book = PricingCodec.decode(kept)
        // Prices of an older version are written in today's form at once, so they are converted a single time.
        PricingCodec.encode(book).let { if (it != kept) prefs.edit().putString(KEY, it).apply() }
        return book
    }

    private fun loadCurrencyCode(): String =
        prefs.getString(CURRENCY_KEY, null)?.let(CurrencyPref::normalize) ?: CurrencyPref.DEFAULT

    private companion object {
        const val KEY = "book"
        const val CURRENCY_KEY = "currency"
        const val SINCE_KEY = "currency_since"
        const val UNITS_KEY = "limits_in_own_units"
    }
}
