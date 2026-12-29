package com.violakrd.workspace.core

import kotlin.math.abs

/**
 * A QR code with the strongest correction, so that it still reads with a logo in the middle. It takes up to 220
 * bytes, far more than an address of a bio page.
 */
public class QrCode internal constructor(text: String, wanted: Int?) {
    public constructor(text: String) : this(text, null)

    public val count: Int
    private val dark: Array<BooleanArray>
    private val fixed: Array<BooleanArray>
    public fun isDark(x: Int, y: Int): Boolean = x in 0 until count && y in 0 until count && dark[y][x]

    init {
        val bytes = text.encodeToByteArray()
        val version = (1..15).firstOrNull { bytes.size * 8 + 4 + (if (it < 10) 8 else 16) <= dataBytes(it) * 8 } ?: throw IllegalArgumentException("This address is too long for a QR code.")
        count = version * 4 + 17
        dark = Array(count) { BooleanArray(count) }
        fixed = Array(count) { BooleanArray(count) }
        frame(version)
        fill(withCorrection(version, data(version, bytes)))
        val mask = wanted ?: (0..7).minBy { mask -> flip(mask); format(mask); penalty().also { flip(mask) } }
        flip(mask)
        format(mask)
    }

    private fun data(version: Int, bytes: ByteArray): IntArray {
        val room = dataBytes(version)
        val bits = ArrayList<Boolean>(room * 8)
        fun add(value: Int, size: Int) { for (bit in size - 1 downTo 0) bits += value shr bit and 1 == 1 }
        add(4, 4)
        add(bytes.size, if (version < 10) 8 else 16)
        for (byte in bytes) add(byte.toInt() and 255, 8)
        add(0, minOf(4, room * 8 - bits.size))
        add(0, (8 - bits.size % 8) % 8)
        var isFirst = true
        while (bits.size < room * 8) { add(if (isFirst) 0xEC else 0x11, 8); isFirst = !isFirst }
        return IntArray(room) { place -> (0..7).fold(0) { sum, bit -> sum * 2 + if (bits[place * 8 + bit]) 1 else 0 } }
    }

    private fun withCorrection(version: Int, data: IntArray): IntArray {
        val blocks = BLOCKS[version - 1]
        val extra = CORRECTION[version - 1]
        val all = allBytes(version)
        val short = all / blocks - extra
        val shorter = blocks - all % blocks
        val generator = generator(extra)
        var from = 0
        val parts = List(blocks) { place -> val size = short + if (place < shorter) 0 else 1; data.copyOfRange(from, from + size).also { from += size } }
        val sums = parts.map { rest(it, generator) }
        return buildList {
            for (place in 0..short) for (part in parts) if (place < part.size) add(part[place])
            for (place in 0 until extra) for (sum in sums) add(sum[place])
        }.toIntArray()
    }

    private fun set(x: Int, y: Int, isDark: Boolean) { dark[y][x] = isDark; fixed[y][x] = true }

    private fun frame(version: Int) {
        for (place in 0 until count) { set(6, place, place % 2 == 0); set(place, 6, place % 2 == 0) }
        for ((middleX, middleY) in listOf(3 to 3, count - 4 to 3, 3 to count - 4)) for (y in -4..4) for (x in -4..4) {
            val ring = maxOf(abs(x), abs(y))
            if (middleX + x in 0 until count && middleY + y in 0 until count) set(middleX + x, middleY + y, ring != 2 && ring != 4)
        }
        val marks = marks(version)
        for (y in marks) for (x in marks) {
            if (x == 6 && y == 6 || x == 6 && y == count - 7 || x == count - 7 && y == 6) continue
            for (down in -2..2) for (right in -2..2) set(x + right, y + down, maxOf(abs(right), abs(down)) != 1)
        }
        format(0)
        if (version >= 7) {
            var sum = version
            repeat(12) { sum = sum shl 1 xor (sum ushr 11) * 0x1F25 }
            val bits = version shl 12 or sum
            for (place in 0..17) { val isDark = bits ushr place and 1 == 1; val far = count - 11 + place % 3; set(far, place / 3, isDark); set(place / 3, far, isDark) }
        }
    }

    private fun format(mask: Int) {
        val value = 2 shl 3 or mask
        var sum = value
        repeat(10) { sum = sum shl 1 xor (sum ushr 9) * 0x537 }
        val bits = value shl 10 or sum xor 0x5412
        fun bit(place: Int) = bits ushr place and 1 == 1
        for (place in 0..5) set(8, place, bit(place))
        set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8))
        for (place in 9..14) set(14 - place, 8, bit(place))
        for (place in 0..7) set(count - 1 - place, 8, bit(place))
        for (place in 8..14) set(8, count - 15 + place, bit(place))
        set(8, count - 8, true)
    }

    private fun fill(bytes: IntArray) {
        var place = 0
        var right = count - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (step in 0 until count) for (column in 0..1) {
                val x = right - column
                val y = if (right + 1 and 2 == 0) count - 1 - step else step
                if (!fixed[y][x] && place < bytes.size * 8) { dark[y][x] = bytes[place shr 3] ushr (7 - (place and 7)) and 1 == 1; place++ }
            }
            right -= 2
        }
    }

    private fun flip(mask: Int) {
        for (y in 0 until count) for (x in 0 until count) {
            val isFlipped = when (mask) {
                0 -> (x + y) % 2 == 0
                1 -> y % 2 == 0
                2 -> x % 3 == 0
                3 -> (x + y) % 3 == 0
                4 -> (x / 3 + y / 2) % 2 == 0
                5 -> x * y % 2 + x * y % 3 == 0
                6 -> (x * y % 2 + x * y % 3) % 2 == 0
                else -> ((x + y) % 2 + x * y % 3) % 2 == 0
            }
            if (isFlipped && !fixed[y][x]) dark[y][x] = !dark[y][x]
        }
    }

    /** How hard a pattern is to read: long lines, blocks, false corners and too much of one shade. */
    private fun penalty(): Int {
        var sum = 0
        for (isRow in listOf(true, false)) for (line in 0 until count) {
            fun at(place: Int) = if (isRow) dark[line][place] else dark[place][line]
            var run = 1
            for (place in 1..count) if (place < count && at(place) == at(place - 1)) run++ else { if (run >= 5) sum += run - 2; run = 1 }
            for (place in 0..count - 11) if (CORNERS.any { corner -> corner.indices.all { at(place + it) == corner[it] } }) sum += 40
        }
        for (y in 0 until count - 1) for (x in 0 until count - 1) if (dark[y][x] == dark[y][x + 1] && dark[y][x] == dark[y + 1][x] && dark[y][x] == dark[y + 1][x + 1]) sum += 3
        return sum + abs(dark.sumOf { row -> row.count { it } } * 20 - count * count * 10) / (count * count) * 10
    }

    private companion object {
        val CORRECTION = intArrayOf(17, 28, 22, 16, 22, 28, 26, 26, 24, 28, 24, 28, 22, 24, 24)
        val BLOCKS = intArrayOf(1, 1, 2, 4, 4, 4, 5, 6, 8, 8, 11, 11, 16, 16, 18)
        val CORNERS = listOf("10111010000", "00001011101").map { line -> line.map { it == '1' } }

        fun allBytes(version: Int): Int {
            var bits = (16 * version + 128) * version + 64
            if (version >= 2) { val marks = version / 7 + 2; bits -= (25 * marks - 10) * marks - 55; if (version >= 7) bits -= 36 }
            return bits / 8
        }
        fun dataBytes(version: Int): Int = allBytes(version) - CORRECTION[version - 1] * BLOCKS[version - 1]
        fun marks(version: Int): List<Int> {
            if (version == 1) return emptyList()
            val size = version / 7 + 2
            val step = (version * 8 + size * 3 + 5) / (size * 4 - 4) * 2
            return listOf(6) + List(size - 1) { version * 4 + 10 - (size - 2 - it) * step }
        }

        fun times(a: Int, b: Int): Int { var product = 0; for (bit in 7 downTo 0) { product = product shl 1 xor (product ushr 7) * 0x11D; product = product xor (b ushr bit and 1) * a }; return product }
        fun generator(degree: Int): IntArray {
            val result = IntArray(degree).also { it[degree - 1] = 1 }
            var root = 1
            repeat(degree) {
                for (place in result.indices) { result[place] = times(result[place], root); if (place + 1 < degree) result[place] = result[place] xor result[place + 1] }
                root = times(root, 2)
            }
            return result
        }
        fun rest(data: IntArray, generator: IntArray): IntArray {
            val result = IntArray(generator.size)
            for (byte in data) {
                val factor = byte xor result[0]
                result.copyInto(result, 0, 1)
                result[result.size - 1] = 0
                for (place in result.indices) result[place] = result[place] xor times(generator[place], factor)
            }
            return result
        }
    }
}
