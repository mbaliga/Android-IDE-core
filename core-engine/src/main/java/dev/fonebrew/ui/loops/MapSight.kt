// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.ui.loops

import kotlin.math.abs

/** The room that a loop's steps take up on the map, in the map's own measure. */
internal data class MapArea(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Which part of the map is on screen, and how large. A place on the map is on screen at `place * zoom + (x, y)`.
 * Steps keep their places on the map whatever the finger does to this. Pure.
 */
internal data class MapSight(val zoom: Float, val x: Float, val y: Float) {
    fun toScreen(mapX: Float, mapY: Float): Pair<Float, Float> = mapX * zoom + x to mapY * zoom + y
    fun toMap(screenX: Float, screenY: Float): Pair<Float, Float> = (screenX - x) / zoom to (screenY - y) / zoom

    fun moved(dx: Float, dy: Float) = copy(x = x + dx, y = y + dy)

    /** [by] times as large, within the limits, while the place under the fingers stays under them. */
    fun zoomed(by: Float, atX: Float, atY: Float): MapSight {
        if (by.isNaN() || by.isInfinite() || by <= 0f) return this
        // A long loop may open smaller than the least there is, and is not made to jump by the first touch.
        val z = (zoom * by).coerceIn(minOf(LEAST, zoom), MOST)
        return MapSight(z, atX - (atX - x) * z / zoom, atY - (atY - y) * z / zoom)
    }

    /** Never so far to one side that nothing of the loop is left to see: [some] of it stays within [width] by [height]. */
    fun within(area: MapArea, width: Float, height: Float, some: Float): MapSight = copy(
        x = keep(x, area.left * zoom, area.right * zoom, width, some), y = keep(y, area.top * zoom, area.bottom * zoom, height, some),
    )

    private fun keep(at: Float, from: Float, to: Float, room: Float, some: Float): Float {
        val least = some - to; val most = room - some - from
        return if (least > most) at else at.coerceIn(least, most)
    }

    /** How far around a point a finger may land for it to count, on the map: the same on screen at any size, but never more than [most]. */
    fun reach(onScreen: Float, most: Float): Float = minOf(onScreen / zoom, maxOf(most, onScreen))

    fun isAt(other: MapSight): Boolean = abs(zoom - other.zoom) < 0.005f && abs(x - other.x) < 1f && abs(y - other.y) < 1f

    companion object {
        const val LEAST = 0.25f
        const val MOST = 2f
        val PLAIN = MapSight(1f, 0f, 0f)

        /** All of [area] in the middle of [width] by [height] with [edge] around it. Nothing is made larger than it is. */
        fun fit(area: MapArea?, width: Float, height: Float, edge: Float): MapSight {
            if (area == null || width <= 0f || height <= 0f) return PLAIN
            val wide = (area.right - area.left).coerceAtLeast(1f); val high = (area.bottom - area.top).coerceAtLeast(1f)
            val zoom = minOf((width - 2 * edge).coerceAtLeast(1f) / wide, (height - 2 * edge).coerceAtLeast(1f) / high, 1f)
            return MapSight(zoom, (width - wide * zoom) / 2 - area.left * zoom, (height - high * zoom) / 2 - area.top * zoom)
        }

        /** What steps at [places], each with its own width and height, take up together. */
        fun area(places: List<Pair<Pair<Float, Float>, Pair<Float, Float>>>): MapArea? = if (places.isEmpty()) null else MapArea(
            places.minOf { it.first.first }, places.minOf { it.first.second },
            places.maxOf { it.first.first + it.second.first }, places.maxOf { it.first.second + it.second.second },
        )
    }
}
