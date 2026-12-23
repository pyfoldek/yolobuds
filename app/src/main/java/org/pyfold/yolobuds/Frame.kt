package org.pyfold.yolobuds

/** One message of the Xiaomi earbuds protocol: FE DC BA, type, opcode, length, [status], number, payload, EF. */
class Frame(val type: Int, val op: Int, val number: Int, val body: ByteArray, val status: Int = 0) {
    val isRequest get() = type and 0x40 != 0

    fun encode(): ByteArray {
        val extra = if (isRequest) 1 else 2
        val length = body.size + extra
        val head = mutableListOf(0xFE, 0xDC, 0xBA, type, op, length shr 8, length and 0xFF)
        if (!isRequest) head += status
        head += number and 0xFF
        return ByteArray(head.size) { head[it].toByte() } + body + 0xEF.toByte()
    }

    override fun toString() = "%02X %02X #%d%s [%s]".format(type, op, number, if (status != 0) " status=$status" else "", body.hex())

    companion object {
        const val PHONE = 0xC4
        const val REPLY = 0x04
        const val INFO = 0x02
        const val SET_MODE = 0x08
        const val RUN_INFO = 0x09
        const val REPORT = 0x0E
        const val CHALLENGE = 0x50
        const val CONFIRM = 0x51
        const val SET = 0xF2
        const val GET = 0xF3
        const val NOTIFY = 0xF4
    }
}

fun ByteArray.hex() = joinToString(" ") { "%02X".format(it) }
fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
fun ByteArray.at(i: Int): Int? = getOrNull(i)?.let { it.toInt() and 0xFF }

/** Cuts the Bluetooth stream into messages: they arrive glued together or in pieces. */
class Cutter {
    private var rest = ByteArray(0)

    fun feed(part: ByteArray): List<Frame> {
        rest += part
        val out = mutableListOf<Frame>()
        while (true) {
            val start = (0..rest.size - 3).firstOrNull { rest.at(it) == 0xFE && rest.at(it + 1) == 0xDC && rest.at(it + 2) == 0xBA }
            if (start == null) {
                rest = rest.takeLast(2).toByteArray()
                return out
            }
            if (start > 0) rest = rest.copyOfRange(start, rest.size)
            if (rest.size < 8) return out
            val type = rest.at(3)!!
            val length = (rest.at(5)!! shl 8) or rest.at(6)!!
            val extra = if (type and 0x40 != 0) 1 else 2
            val total = 7 + length + 1
            if (length < extra || length > 2048 || (rest.size >= total && rest.at(total - 1) != 0xEF)) {
                rest = rest.copyOfRange(3, rest.size) // a broken message: look for the next one
                continue
            }
            if (rest.size < total) return out
            out += Frame(
                type, rest.at(4)!!, rest.at(6 + extra)!!,
                rest.copyOfRange(7 + extra, total - 1),
                if (extra == 2) rest.at(7)!! else 0,
            )
            rest = rest.copyOfRange(total, rest.size)
        }
    }
}
