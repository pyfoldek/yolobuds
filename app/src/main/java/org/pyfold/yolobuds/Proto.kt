package org.pyfold.yolobuds

/** What the bytes mean. Codes after Gadgetbridge (AGPL-3.0), which has them for Redmi Buds 3 Pro, 5 Pro and 6. */
object Proto {
    const val GESTURES = 0x02
    const val ANSWER = 0x03
    const val DUAL = 0x04
    const val PRESET = 0x07
    const val FIND = 0x09
    const val CYCLE = 0x0A
    const val STRENGTH = 0x0B
    const val PLACE = 0x0C
    const val ADAPTIVE = 0x25
    const val SPATIAL = 0x29
    const val CURVE = 0x37
    val asked = listOf(STRENGTH, ADAPTIVE, GESTURES, CYCLE, DUAL, ANSWER, SPATIAL, PRESET, CURVE)
    val bands = listOf(62, 125, 250, 500, 1000, 2016, 4000, 8000, 12000, 16000)

    fun set(config: Int, vararg v: Int) = bytes(v.size + 2, 0, config, *v)
    fun level(v: Int) = if (v < 0) 0x80 or -v else v
    fun unlevel(b: Int) = if (b and 0x80 != 0) -(b and 0x7F) else b

    fun curve(levels: List<Int>) = set(CURVE, 5, 1, 1, bands.size, *bands.zip(levels).flatMap { (hz, l) -> listOf(hz shr 8, hz and 0xFF, level(l)) }.toIntArray())

    private fun cell(b: Int?): Cell? = if (b == null || b == 0xFF || b and 0x7F > 100) null else Cell(b and 0x7F, b and 0x80 != 0)

    /** Lists of [length, key, value...]. */
    private inline fun each(p: ByteArray, use: (key: Int, value: ByteArray) -> Unit) {
        var i = 0
        while (i + 1 < p.size) {
            val length = p.at(i)!!
            if (length == 0) { i++; continue }
            use(p.at(i + 1)!!, p.copyOfRange(i + 2, (i + 1 + length).coerceIn(i + 2, p.size)))
            i += length + 1
        }
    }

    fun info(s: Buds, p: ByteArray): Buds {
        var r = s
        each(p) { key, v ->
            when (key) {
                0x01 -> if (v.size >= 2) r = r.copy(firmware = v.take(2).joinToString(".") { "${it.toInt() shr 4 and 15}.${it.toInt() and 15}" })
                0x03 -> if (v.size >= 4) r = r.copy(chip = v.toList().chunked(2).take(2).joinToString(" / ") { c -> c.joinToString("") { "%02X".format(it) } })
                0x07 -> r = cells(r, v)
            }
        }
        return r
    }

    private fun cells(s: Buds, v: ByteArray) = if (v.size < 3) s else s.copy(left = cell(v.at(0)), right = cell(v.at(1)), case = cell(v.at(2)) ?: s.case)

    fun run(s: Buds, p: ByteArray): Buds {
        var r = s
        each(p) { key, v ->
            when (key) {
                0x09 -> r = r.copy(mode = coded<Mode>(v.at(0)) ?: r.mode)
                0x0A -> r = r.copy(wear = v.at(0)?.let { it == 0 } ?: r.wear)
            }
        }
        return r
    }

    fun report(s: Buds, p: ByteArray): Buds {
        var r = s
        each(p) { key, v ->
            when (key) {
                0x00 -> r = cells(r, v)
                0x04 -> r = r.copy(mode = coded<Mode>(v.at(0)) ?: r.mode)
            }
        }
        return r
    }

    /** Settings come as [length, 0, setting, value...], in answers and in notices alike. */
    fun config(s: Buds, p: ByteArray, notice: Boolean): Buds {
        var r = s
        each(p) { _, v ->
            val c = v.at(0) ?: return@each
            val a = v.at(1)
            val b = v.at(2)
            if (a == null) return@each
            when (c) {
                GESTURES -> {
                    val m = r.taps.toMutableMap()
                    for (i in 1..v.size - 3 step 3) coded<Touch>(v.at(i))?.let { m[it] = v.at(i + 1)!! to v.at(i + 2)!! }
                    r = r.copy(taps = m)
                }
                ANSWER -> r = r.copy(answer = a == 1)
                DUAL -> r = r.copy(dual = a == 1)
                PRESET -> r = r.copy(sound = coded<Sound>(a))
                CYCLE -> if (b != null) r = r.copy(cycles = a to b)
                STRENGTH -> {
                    if (notice) r = r.copy(mode = coded<Mode>(a) ?: r.mode)
                    if (a == 1) r = r.copy(depth = coded<Depth>(b) ?: r.depth)
                    if (a == 2) r = r.copy(air = coded<Air>(b) ?: r.air)
                }
                ADAPTIVE -> r = r.copy(adaptive = a == 1)
                SPATIAL -> r = r.copy(spatial = a == 1)
                PLACE -> r = r.copy(place = a)
                CURVE -> {
                    // three bytes a band, the level last; the list closes the message
                    val from = 10
                    if (v.size >= from + bands.size * 3 - 2) r = r.copy(curve = List(bands.size) { unlevel(v.at(from + it * 3)!!).coerceIn(-6, 6) })
                }
            }
        }
        return r
    }
}
