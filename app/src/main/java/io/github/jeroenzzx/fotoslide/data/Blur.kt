package io.github.jeroenzzx.fotoslide.data

import java.io.File
import java.io.IOException
import kotlin.math.abs

/**
 * Tells how blurred a picture is, by how wide its clearest edges are. A plain sky or a blurred background says nothing: only
 * the sharpest parts count, so a portrait with one sharp face is sharp. Free of Android, so it can be unit-tested.
 */
object Blur {
    /** From this width on, in a preview of 256 pixels, it is worth taking a closer look. */
    const val SUSPECT = 1.6f
    /** From this width on, in one of 1024 pixels, a photo is blurred. Sharp ones stay under 3. */
    const val BLURRED = 4f

    private const val TILE = 16
    /** Out of 255. Less difference than this within a tile is no edge. */
    private const val EDGE = 32
    /** With fewer edges than this there is nothing to judge by. */
    private const val MIN_TILES = 6
    /** The sharpest one in this many tiles stands for the picture. */
    private const val SHARPEST = 16

    /**
     * The width of the edges in ARGB [pixels], as if someone had smeared them out over that many pixels, or null when there
     * are too few to tell. Going across and going down are measured apart, because a moved camera blurs in one direction.
     */
    fun width(pixels: IntArray, width: Int, height: Int): Float? {
        val light = IntArray(width * height) {
            val pixel = pixels[it]
            (299 * (pixel shr 16 and 0xFF) + 587 * (pixel shr 8 and 0xFF) + 114 * (pixel and 0xFF)) / 1000
        }
        return listOfNotNull(widthAlong(light, width, height, 1, width), widthAlong(light, height, width, width, 1)).maxOrNull()
    }

    /** [step] goes along a line of [length] pixels, and [next] to the next one of [lines]. */
    private fun widthAlong(light: IntArray, length: Int, lines: Int, step: Int, next: Int): Float? {
        val widths = ArrayList<Float>()
        for (top in 0..lines - TILE step TILE) for (left in 0..length - TILE step TILE) {
            var steepest = 0
            var edge = 0
            var start = 0
            // The steepest step in this tile is in the middle of its clearest edge.
            for (line in top until top + TILE step 2) for (along in left until minOf(left + TILE, length - 1)) {
                val at = line * next + along * step
                val rise = abs(light[at + step] - light[at])
                if (rise > steepest) {
                    steepest = rise
                    edge = along
                    start = line * next
                }
            }
            if (steepest == 0) continue
            // Followed both ways as far as it goes on, also out of the tile.
            val up = light[start + (edge + 1) * step] > light[start + edge * step]
            fun goesOn(from: Int) = light[start + (from + 1) * step].compareTo(light[start + from * step]).let { if (up) it > 0 else it < 0 }
            var first = edge
            while (first > 0 && goesOn(first - 1)) first--
            var last = edge + 1
            while (last < length - 1 && goesOn(last)) last++
            val contrast = abs(light[start + last * step] - light[start + first * step])
            if (contrast >= EDGE) widths += contrast.toFloat() / steepest
        }
        if (widths.size < MIN_TILES) return null
        widths.sort()
        return widths[widths.size / SHARPEST]
    }
}

/** Remembers how blurred photos are, so each has to be looked at only once. */
class BlurCache(private val file: File) {
    fun load(): Map<String, Float> = try {
        file.readLines().associate { line -> line.split(' ').let { (key, width) -> key to width.toFloat() } }
    } catch (_: Exception) {
        emptyMap() // Missing or damaged: the photos are just looked at again.
    }

    fun save(widths: Map<String, Float>) {
        try {
            val temporary = File(file.path + ".new")
            temporary.writeText(widths.entries.joinToString("\n") { (key, width) -> "$key $width" })
            temporary.renameTo(file)
        } catch (_: IOException) {
            // Only a shortcut for next time.
        }
    }

    fun clear() {
        file.delete()
    }
}
