package org.pyfold.yolobuds

import org.junit.Assert.assertEquals
import org.junit.Test

class ProtoTest {
    /** Expected values come from running the Java of Gadgetbridge. */
    @Test fun answersLikeGadgetbridge() {
        fun of(s: Int) = Auth.answer(ByteArray(16) { (s * (it * 37 + 11)).toByte() }).hex()
        assertEquals("BC A5 90 5B C8 49 39 2E 7B F9 FD CD C5 70 EF 77", of(0))
        assertEquals("25 BC 09 C4 DE 0B F7 DA E5 B5 EB F6 89 C1 15 09", of(1))
        assertEquals("C5 91 BF 3E E7 FF 67 10 C0 76 29 C9 87 4C A4 27", of(255))
    }

    @Test fun cutsStream() {
        assertEquals("FE DC BA C4 08 00 04 07 02 04 01 EF", Frame(0xC4, 0x08, 7, bytes(2, 4, 1)).encode().hex())
        val all = Frame(0xC7, 0x0E, 1, bytes(4, 0, 0x50, 0xCF, 0xFF)).encode() + bytes(1, 2) + Frame(4, 0xF3, 9, bytes(3, 0, 7, 5)).encode()
        for (size in 1..all.size) {
            val c = Cutter()
            val got = all.toList().chunked(size).flatMap { c.feed(it.toByteArray()) }
            assertEquals(listOf(0x0E, 0xF3), got.map { it.op })
            assertEquals("03 00 07 05", got[1].body.hex())
            assertEquals(9, got[1].number)
        }
    }

    @Test fun readsSettings() {
        val r = Proto.report(Buds(), bytes(4, 0, 0x50, 0xCF, 0xFF))
        assertEquals(Cell(80, false), r.left)
        assertEquals(Cell(79, true), r.right)
        assertEquals(null, r.case)
        val s = Proto.config(Buds(), bytes(11, 0, 2, 1, 1, 1, 2, 2, 3, 3, 6, 6) + bytes(3, 0, 7, 5), false)
        assertEquals(6 to 6, s.taps[Touch.Hold])
        val n = Proto.config(Buds(), bytes(4, 0, 0x0B, 1, 2), true)
        assertEquals(Mode.Anc, n.mode)
        assertEquals(Depth.Deep, n.depth)
        val curve = listOf(-6, 6, 0, 1, -1, 2, 3, 4, 5, -5)
        val sent = Proto.curve(curve)
        assertEquals(0x24, sent.at(0)) // as Gadgetbridge sends it
        val levels = curve.flatMap { listOf(0, 0, Proto.level(it)) }
        val reply = bytes(0, 0, 0x37, 0, 0, 0, 0, 0, 0, 0, *levels.toIntArray()).also { it[0] = (it.size - 1).toByte() }
        assertEquals(curve, Proto.config(Buds(), reply, false).curve)
    }
}
