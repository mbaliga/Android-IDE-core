package dev.fonebrew.ui.loops

import kotlin.math.abs

/** How much further apart a loop's steps must sit for none to cover another. Pure. */
internal object LoopSpacing {
    /** [width] and [height] are a step's own size with its margin. 1 when nothing overlaps. */
    fun factor(places: List<Pair<Float, Float>>, width: Float, height: Float): Float {
        var need = 1f
        for (i in places.indices) for (j in i + 1 until places.size) {
            val dx = abs(places[i].first - places[j].first)
            val dy = abs(places[i].second - places[j].second)
            if (dx >= width || dy >= height) continue
            // Two steps in one spot can't be told apart by any amount of stretching.
            val apart = minOf(if (dx > 0) width / dx else Float.MAX_VALUE, if (dy > 0) height / dy else Float.MAX_VALUE)
            if (apart < MOST) need = maxOf(need, apart)
        }
        return need
    }

    private const val MOST = 12f
}
