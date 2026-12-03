package net.kernelpanicsoft.astronautics.physics.galaxy

/**
 * Names that are numbers: words built by a small grammar, a value's digits (mixed radix) picking each syllable, so each
 * value of a given length has its own word and each word gives its value back ([decode]). (Callers scramble values
 * first with a keyed [Permutation], so neighbouring values look nothing alike.)
 *
 * A word is an opening syllable (a consonant cluster, or none, and a vowel), middle syllables (a plain consonant or a
 * soft cluster, and a vowel), and a closing one (the same, and a final consonant or none): "Ve·la·ris", "Kan·dor". Only
 * the end may close on a consonant, so the consonants between two vowels are always one syllable's opening and every
 * word splits into syllables one way only.
 */
object Names {
	private val openings = listOf("", "b", "c", "d", "f", "g", "h", "j", "k", "l", "m", "n", "p", "r", "s", "t", "v", "z",
		"br", "dr", "kr", "tr", "th", "st", "vr", "gr", "sh", "ch", "cl", "fl", "pl", "sk")
	private val middles = listOf("b", "d", "g", "k", "l", "m", "n", "p", "r", "s", "t", "v", "z", "th", "nd", "rn", "ld", "st",
		"ss", "ll", "rr", "nt", "sh", "dr", "tr", "br", "x", "f", "rd", "lv", "ph", "c")
	private val vowels = listOf("a", "e", "i", "o", "u", "ae", "ia", "y")
	private val finals = listOf("", "n", "r", "s", "l", "x", "th", "m")

	private val opening = openings.flatMap { o -> vowels.map { v -> o + v } }
	private val middle = middles.flatMap { m -> vowels.map { v -> m + v } }
	private val closing = middles.flatMap { m -> vowels.flatMap { v -> finals.map { f -> m + v + f } } }
	private val openingIndex = opening.withIndex().associate { it.value to it.index }
	private val middleIndex = middle.withIndex().associate { it.value to it.index }
	private val closingIndex = closing.withIndex().associate { it.value to it.index }

	init {
		for (list in listOf(opening, middle, closing)) require(list.size == list.toSet().size)
	}

	/** How many words of [syllables] syllables there are (at least two: an opening and a closing). */
	fun capacity(syllables: Int): Long {
		var n = opening.size.toLong() * closing.size
		repeat(syllables - 2) { n *= middle.size }
		return n
	}

	/** The fewest syllables (two or more) whose words number at least [count]. */
	fun syllablesFor(count: Long): Int {
		var k = 2
		while (capacity(k) < count) k++
		return k
	}

	/** Value [value] (under [capacity] of [syllables]) as a word, capitalised. */
	fun encode(value: Long, syllables: Int): String {
		var v = value
		val parts = ArrayList<String>()
		parts += closing[(v % closing.size).toInt()]
		v /= closing.size
		repeat(syllables - 2) {
			parts += middle[(v % middle.size).toInt()]
			v /= middle.size
		}
		parts += opening[(v % opening.size).toInt()]
		return parts.asReversed().joinToString("").replaceFirstChar(Char::uppercaseChar)
	}

	/** The value word [text] spells in [syllables] syllables (case ignored), or null. */
	fun decode(text: String, syllables: Int): Long? {
		val word = text.trim().lowercase()
		// (Split at the vowels: each run of vowels a syllable's, the consonants before it its opening.)
		val pieces = ArrayList<String>()
		var at = 0
		while (at < word.length) {
			var end = at
			while (end < word.length && word[end] !in VOWELS) end++
			while (end < word.length && word[end] in VOWELS) end++
			pieces += word.substring(at, end)
			at = end
		}
		if (pieces.isEmpty()) return null
		// (Trailing consonants: the closing syllable's final.)
		if (pieces.last().none { it in VOWELS }) {
			val tail = pieces.removeAt(pieces.size - 1)
			if (pieces.isEmpty()) return null
			pieces[pieces.size - 1] = pieces.last() + tail
		}
		if (pieces.size != syllables) return null
		var v = (openingIndex[pieces.first()] ?: return null).toLong()
		for (piece in pieces.subList(1, pieces.size - 1)) v = v * middle.size + (middleIndex[piece] ?: return null)
		return v * closing.size + (closingIndex[pieces.last()] ?: return null)
	}

	private val VOWELS = "aeiouy".toSet()
}

/**
 * A keyed permutation of the numbers 0 until [size]: a four-round Feistel network on the next even power of two, walked
 * round its cycle till it lands under [size] (each step a permutation of the larger range, so the walk is one of the
 * smaller).
 */
class Permutation(private val key: Long, private val size: Long) {
	private val half: Int = run {
		var bits = 2
		while ((1L shl bits) < size) bits++
		(bits + 1) / 2
	}
	private val halfMask = (1L shl half) - 1L

	fun forward(value: Long): Long {
		var v = value
		do v = round(v, true) while (v >= size)
		return v
	}

	/** The value [code] came from, or null if [code] is out of range. */
	fun backward(code: Long): Long? {
		if (code < 0 || code >= size) return null
		var v = code
		do v = round(v, false) while (v >= size)
		return v
	}

	private fun round(value: Long, forward: Boolean): Long {
		var left = (value ushr half) and halfMask
		var right = value and halfMask
		if (forward) for (r in 0 until 4) {
			val next = left xor (Hash.of(key, r.toLong(), right) and halfMask)
			left = right
			right = next
		} else for (r in 3 downTo 0) {
			val previous = right xor (Hash.of(key, r.toLong(), left) and halfMask)
			right = left
			left = previous
		}
		return (left shl half) or right
	}
}
