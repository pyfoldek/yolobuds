package org.pyfold.yolobuds

/**
 * The answer the earbuds want before they talk: a SAFER+ round over a fixed text, keyed with their challenge.
 * After Gadgetbridge (AGPL-3.0), service/devices/redmibuds/protocol/Authentication.java.
 */
object Auth {
    private const val PATTERN = 0x9999
    private val text = intArrayOf(0x11, 0x22, 0x33, 0x33, 0x22, 0x11, 0x11, 0x22, 0x33, 0x33, 0x22, 0x11, 0x11, 0x22, 0x33, 0x33)
    private val mix = arrayOf(
        intArrayOf(2, 1, 1, 1, 4, 2, 1, 1, 2, 2, 4, 2, 4, 4, 16, 8),
        intArrayOf(2, 1, 1, 1, 4, 2, 1, 1, 1, 1, 2, 1, 2, 2, 8, 4),
        intArrayOf(1, 1, 4, 2, 2, 2, 4, 2, 16, 8, 4, 4, 2, 1, 1, 1),
        intArrayOf(1, 1, 4, 2, 1, 1, 2, 1, 8, 4, 2, 2, 2, 1, 1, 1),
        intArrayOf(16, 8, 2, 2, 4, 2, 4, 4, 1, 1, 4, 2, 1, 1, 2, 1),
        intArrayOf(8, 4, 1, 1, 2, 1, 2, 2, 1, 1, 4, 2, 1, 1, 2, 1),
        intArrayOf(2, 2, 4, 2, 4, 4, 16, 8, 2, 1, 1, 1, 4, 2, 1, 1),
        intArrayOf(1, 1, 2, 1, 2, 2, 8, 4, 2, 1, 1, 1, 4, 2, 1, 1),
        intArrayOf(4, 2, 4, 4, 16, 8, 2, 2, 1, 1, 2, 1, 1, 1, 4, 2),
        intArrayOf(2, 1, 2, 2, 8, 4, 1, 1, 1, 1, 2, 1, 1, 1, 4, 2),
        intArrayOf(4, 4, 16, 8, 1, 1, 2, 1, 4, 2, 1, 1, 4, 2, 2, 2),
        intArrayOf(2, 2, 8, 4, 1, 1, 2, 1, 4, 2, 1, 1, 2, 1, 1, 1),
        intArrayOf(1, 1, 2, 1, 1, 1, 4, 2, 4, 4, 16, 8, 2, 2, 4, 2),
        intArrayOf(1, 1, 2, 1, 1, 1, 4, 2, 2, 2, 8, 4, 1, 1, 2, 1),
        intArrayOf(4, 2, 1, 1, 2, 1, 1, 1, 4, 2, 2, 2, 16, 8, 4, 4),
        intArrayOf(4, 2, 1, 1, 2, 1, 1, 1, 2, 1, 1, 1, 8, 4, 2, 2),
    )

    private fun power(e: Int): Int {
        var r = 1
        repeat(e) { r = r * 45 % 257 }
        return r
    }

    private val exp = IntArray(256) { power(it) and 0xFF }
    private val log = IntArray(256).also { t -> for (i in 0..255) t[exp[i]] = i }
    private val bias = Array(16) { i -> IntArray(16) { j -> power(power(17 * (i + 2) + j + 1)) and 0xFF } }

    private fun xors(i: Int) = PATTERN shr i and 1 == 1

    private fun keys(challenge: ByteArray): Array<IntArray> {
        val first = IntArray(16) { challenge[it].toInt() and 0xFF }
        first[15] = first[15] xor 6
        val register = first + first.reduce { a, b -> a xor b }
        return Array(17) { n ->
            if (n == 0) return@Array first
            for (i in register.indices) register[i] = (register[i] shr 5 or (register[i] shl 3)) and 0xFF
            IntArray(16) { (register[(n + it) % 17] + bias[n - 1][it]) and 0xFF }
        }
    }

    fun answer(challenge: ByteArray): ByteArray {
        val k = keys(challenge)
        var c = text.copyOf()
        for (round in 0 until 8) {
            if (round == 2) for (i in 0..15) c[i] = if (xors(i)) c[i] xor text[i] else c[i] + text[i] and 0xFF
            for (i in 0..15) {
                val a = if (xors(i)) c[i] xor k[round * 2][i] else c[i] + k[round * 2][i] and 0xFF
                c[i] = if (xors(i)) k[round * 2 + 1][i] + exp[a] and 0xFF else k[round * 2 + 1][i] xor log[a]
            }
            val p = c
            c = IntArray(16) { i -> (0..15).sumOf { mix[i][it] * p[it] } and 0xFF }
        }
        return ByteArray(16) { (if (xors(it)) k[16][it] xor c[it] else k[16][it] + c[it]).toByte() }
    }
}
