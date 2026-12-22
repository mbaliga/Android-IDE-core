package dev.fonebrew.domain.cost

import org.json.JSONObject
import java.time.YearMonth

/** What one cloud provider reported using in one calendar month, on this phone. */
data class MonthlyUse(val month: String, val input: Long = 0, val output: Long = 0) {
    val total: Long get() = input + output

    fun plus(r: UsageReport) = copy(input = input + r.inputTokens, output = output + r.outputTokens)
}

/** Use and limits for every provider, by id. A new month starts from nothing; a limit stays until it is changed. */
data class CloudUse(val use: Map<String, MonthlyUse> = emptyMap(), val limits: Map<String, Long> = emptyMap()) {
    fun of(id: String, month: YearMonth): MonthlyUse = use[id]?.takeIf { it.month == month.toString() } ?: MonthlyUse(month.toString())

    fun record(id: String, r: UsageReport, month: YearMonth): CloudUse =
        if (r.totalTokens <= 0) this else copy(use = use + (id to of(id, month).plus(r)))

    /** Zero or less takes the limit off. */
    fun limit(id: String, tokens: Long?): CloudUse = copy(limits = if (tokens == null || tokens <= 0) limits - id else limits + (id to tokens))

    /**
     * Why [id] may not be asked again this month, or null when it may. The check comes before a request, so
     * the reply that crosses the line still finishes: nobody knows its length until it is written.
     */
    fun refusal(id: String, name: String, month: YearMonth): String? {
        val limit = limits[id] ?: return null
        val used = of(id, month).total
        return if (used < limit) null
        else "You set $name to stop at ${count(limit)} tokens a month, and it has used ${count(used)}. You can change that in Settings, Models."
    }

    fun toJson(): String = JSONObject()
        .put("use", JSONObject().also { o -> use.forEach { (id, u) -> o.put(id, JSONObject().put("month", u.month).put("in", u.input).put("out", u.output)) } })
        .put("limits", JSONObject().also { o -> limits.forEach { (id, n) -> o.put(id, n) } })
        .toString()

    companion object {
        fun count(n: Long): String = "%,d".format(java.util.Locale.ROOT, n)

        fun fromJson(json: String): CloudUse = runCatching {
            val o = JSONObject(json)
            val use = LinkedHashMap<String, MonthlyUse>(); val limits = LinkedHashMap<String, Long>()
            o.optJSONObject("use")?.let { u -> for (id in u.keys()) u.optJSONObject(id)?.let { use[id] = MonthlyUse(it.optString("month"), it.optLong("in"), it.optLong("out")) } }
            o.optJSONObject("limits")?.let { l -> for (id in l.keys()) l.optLong(id).takeIf { it > 0 }?.let { limits[id] = it } }
            CloudUse(use, limits)
        }.getOrDefault(CloudUse())
    }
}

/** Asked before every cloud request and told what each one used. */
interface UseMeter {
    /** Throws with a sentence for the owner when the request may not be made. */
    fun check()
    fun used(report: UsageReport)
}
