package net.kernelpanicsoft.relativity.physics.galaxy

import kotlin.math.ceil
import kotlin.math.ln

/**
 * A star's catalogue designation in a galaxy: its id ([StarId]) written exactly and reversibly, so it's unique, and so
 * a star's full name (its generated name plus this) is too. Packed to the galaxy's size: each sector coordinate in
 * [axisBits] bits (enough for twice the radius each way), the index in 8 (a sector holds at most 255 stars), in
 * Crockford base 32 (no I, L, O, U), grouped in fours: 7 characters for ten thousand stars, 12 for a Milky Way. The
 * packed number is first put through a permutation keyed by the galaxy's seed, so neighbours' designations differ.
 * Sectors outside that range (none hold stars in practice) are written in full, after a U (a letter base 32 leaves out).
 */
class Designation(galaxy: Galaxy) {
	private val key = Hash.of(galaxy.seed, 0xDE5L)
	private val range: Int = ceil(2.0 * galaxy.radius / galaxy.sectorSize).toInt().coerceIn(1, 32767)
	val axisBits: Int = ceil(ln(2.0 * range + 1.0) / ln(2.0)).toInt()
	private val bits = 3 * axisBits + INDEX_BITS
	private val characters = (bits + 4) / 5

	/** Star [id]'s designation ("HOME" for home). */
	fun of(id: Long): String {
		if (id == StarId.HOME) return "HOME"
		val coordinates = intArrayOf(StarId.sectorX(id), StarId.sectorY(id), StarId.sectorZ(id))
		val index = StarId.index(id)
		if (coordinates.any { it < -range || it > range } || index > MOST_INDEX) return "U" + group(encode(id.toULong(), 13))
		var packed = 0UL
		for (c in coordinates) packed = (packed shl axisBits) or (c + range).toULong()
		packed = (packed shl INDEX_BITS) or index.toULong()
		return group(encode(scramble(packed, true), characters))
	}

	/** The id [text] designates, or null if it isn't one (dashes and case ignored). */
	fun parse(text: String): Long? {
		val plain = text.uppercase().replace("-", "").replace(" ", "")
		if (plain == "HOME") return StarId.HOME
		if (plain.startsWith("U")) return decode(plain.substring(1), 13)?.toLong()
		val coded = decode(plain, characters) ?: return null
		if (coded shr bits != 0UL) return null
		val packed = scramble(coded, false)
		val index = (packed and ((1UL shl INDEX_BITS) - 1UL)).toInt()
		var rest = packed shr INDEX_BITS
		val c = IntArray(3)
		for (k in 2 downTo 0) {
			c[k] = (rest and ((1UL shl axisBits) - 1UL)).toInt() - range
			rest = rest shr axisBits
		}
		if (rest != 0UL || c.any { it < -range || it > range }) return null
		return StarId.of(c[0], c[1], c[2], index)
	}

	// A keyed permutation of [bits]-bit numbers (so neighbouring stars' designations look nothing alike): a four-round
	// Feistel network on the next even width, walked round its cycle till it lands back under 2^bits (each step a
	// permutation, so the walk is one too).
	private val half = (bits + 1) / 2
	private val halfMask = (1UL shl half) - 1UL

	private fun scramble(value: ULong, forward: Boolean): ULong {
		var v = value
		do v = feistel(v, forward) while (v shr bits != 0UL)
		return v
	}

	private fun feistel(value: ULong, forward: Boolean): ULong {
		var left = (value shr half) and halfMask
		var right = value and halfMask
		if (forward) for (round in 0 until 4) {
			val next = left xor (Hash.of(key, round.toLong(), right.toLong()).toULong() and halfMask)
			left = right
			right = next
		} else for (round in 3 downTo 0) {
			val previous = right xor (Hash.of(key, round.toLong(), left.toLong()).toULong() and halfMask)
			right = left
			left = previous
		}
		return (left shl half) or right
	}

	private fun encode(value: ULong, length: Int): String {
		val out = CharArray(length)
		var v = value
		for (i in length - 1 downTo 0) {
			out[i] = ALPHABET[(v and 31UL).toInt()]
			v = v shr 5
		}
		return String(out)
	}

	private fun decode(text: String, length: Int): ULong? {
		if (text.length != length) return null
		var v = 0UL
		for (ch in text) {
			val d = ALPHABET.indexOf(ch)
			if (d < 0) return null
			v = (v shl 5) or d.toULong()
		}
		return v
	}

	private fun group(text: String): String = text.chunked(4).joinToString("-")

	companion object {
		const val INDEX_BITS = 8
		/** The most stars a sector holds (indices 0 until this). */
		const val MOST_INDEX = (1 shl INDEX_BITS) - 1
		private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
	}
}
