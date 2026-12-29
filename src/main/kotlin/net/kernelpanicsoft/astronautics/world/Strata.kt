package net.kernelpanicsoft.astronautics.world

import com.mojang.serialization.MapCodec
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import net.kernelpanicsoft.astronautics.physics.land.Land
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.BlockTags
import net.minecraft.tags.TagKey
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.levelgen.SurfaceRules
import net.neoforged.neoforge.registries.DeferredRegister
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The Realistic world type's rock ([PlanetLand]) in layers, one over another from any depth to any height, tilted and folded
 * with the land (Land.lie): under the whole surface, some way down (Land.cover), the game's own stone and deepslate beneath, its deep ores in them as ever.
 * Which rocks, how thick and how they lie, its style's ([Geology]), by tag, so packs and mods can add theirs; in what order,
 * by the planet's seed. By climate, if its style says: the same layers through all of them, each of one climate's rock till it's
 * enough the next's ([Bed]), so going from one to another they change one by one, no line where all do.
 */
class Strata(seed: Long, geology: Geology = Geology.EARTH) {
	/** How the rock is at a column: its layers [lie] blocks lower than where they're level, and how [dry], [wet] or [cold] it is, for its rocks (together 1 at most). */
	class Bed(val lie: Double, val dry: Double = 0.0, val wet: Double = 0.0, val cold: Double = 0.0) {
		companion object {
			/** By its climate, as its biomes have it: dry in deserts, badlands and savannas; wet from forests to jungles; cold from taigas on. */
			fun of(lie: Double, warmth: Double, rain: Double): Bed {
				// (Past 0.55 it's all desert and badlands, to the game, however wet; under that, jungle where it is.)
				val dry = max(over(warmth, 0.5, 0.57), over(warmth, 0.1, 0.35) * over(-rain, 0.0, 0.25))
				return Bed(lie, dry, (1.0 - dry) * over(rain, 0.05, 0.35) * over(warmth, -0.15, 0.1), over(-warmth, 0.15, 0.45))
			}

			private fun over(value: Double, from: Double, to: Double): Double = ((value - from) / (to - from)).coerceIn(0.0, 1.0)
		}
	}

	/** Its layers: which is at each height, before it's tilted, over and over, every [DEEP] blocks; how far into its place's climates each still has another's rock. */
	private val beds = Beds(seed xor 0x57A7AL, geology.thick, geology.seams != null)

	/** Each layer's rock, and where it's dry, wet and cold; and what's under the land's base, if that's another rock. */
	private val plain = beds.of(geology.rocks, geology.seams, geology.clear, 0)
	private val dry = geology.dry?.let { beds.of(it, geology.seams, true, 1) } ?: plain
	private val wet = geology.wet?.let { beds.of(it, geology.seams, geology.clear, 2) } ?: plain
	private val cold = geology.cold?.let { beds.of(it, geology.seams, geology.clear, 3) } ?: plain
	private val base = geology.base?.let { beds.of(it, null, geology.clear, 4) }
	private val fire = beds.of(geology.volcanic, null, false, 5)
	private val clear = geology.clear

	private val blocks: Set<Block> = listOfNotNull(plain, dry, wet, cold, base, fire).flatMap { rocks -> rocks.map { it.block } }.toSet()

	/** The rock at block [x], [y], [z], its layers there as [bed] has them. */
	fun at(x: Int, y: Int, z: Int, bed: Bed): BlockState {
		// (One passes into the next over a few blocks, but where they're clear.)
		val ragged = if (clear) 0.0 else RAGGED * (1.0 - bed.dry)
		val off = if (ragged == 0.0) 0.0 else ragged * (2.0 * unit(Hash.mix(Hash.mix(x.toLong() * 31 + y) + z)) - 1.0)
		val layer = beds.at[floor(y + bed.lie + off).toInt().mod(DEEP)]
		if (base != null && y + BASE_LIES * bed.lie < BASE) return base[layer]
		val turn = beds.turn[layer]
		return when {
			turn < bed.dry -> dry
			turn < bed.dry + bed.wet -> wet
			turn < bed.dry + bed.wet + bed.cold -> cold
			else -> plain
		}[layer]
	}

	/**
	 * The rock at block [x], [y], [z] of a volcano, its ground there [height] high: in flows that lie as its sides do, one on another; what's run
	 * down it last, [bare] still, dark, and by its lava ([lava]'s top) glassy and hot yet.
	 */
	fun volcanic(x: Int, y: Int, z: Int, height: Double, lava: Double, bare: Boolean): BlockState {
		val any = unit(Hash.mix(Hash.mix(x.toLong() * 31 + y) + z + 77))
		if (lava != Land.NONE && y < lava + 2 && y > height - 4) return (if (any < 0.35) Blocks.MAGMA_BLOCK else if (any < 0.6) Blocks.OBSIDIAN else Blocks.BLACKSTONE).defaultBlockState()
		if (bare && y > height - 4) return (if (any < 0.45) Blocks.BASALT else if (any < 0.8) Blocks.BLACKSTONE else if (any < 0.97) Blocks.SMOOTH_BASALT else Blocks.OBSIDIAN).defaultBlockState()
		return fire[beds.at[floor(y - 0.8 * height + RAGGED * (2.0 * any - 1.0)).toInt().mod(DEEP)]]
	}

	/** Whether [state] is a rock of its layers. */
	operator fun contains(state: BlockState): Boolean = state.block in blocks

	/** Layers from a [seed], [scale] times as thick as Earth's, some of them [seamed]: thin. */
	private class Beds(private val seed: Long, scale: Double, seamed: Boolean) {
		/** Which layer's at each height. */
		val at = IntArray(DEEP)
		private val thin = ArrayList<Boolean>()
		private val tall = ArrayList<Int>()

		init {
			var y = 0
			while (y < DEEP) {
				val seam = seamed && unit(0, tall.size) < SEAMED
				val much = unit(1, tall.size).let { if (seam) 1 + (2 * it).toInt() else ((3 + (13 * it * it).toInt()) * scale).roundToInt().coerceAtLeast(1) }
				for (i in y until minOf(y + much, DEEP)) at[i] = tall.size
				thin += seam; tall += much
				y += much
			}
		}

		/** How much of a climate it takes for each layer to be of its rock. */
		val turn = DoubleArray(tall.size) { unit(2, it) }

		private fun unit(what: Int, n: Int): Double = unit(Hash.mix(Hash.mix(seed + what) + n))

		/** Each layer's rock, of [rocks] and [seams]: [clear], any after any; else thick beds mostly of one, the rest those most like it, and few seams. [which] of the planet's these are. */
		fun of(rocks: TagKey<Block>, seams: TagKey<Block>?, clear: Boolean, which: Int): Array<BlockState> {
			val from = blocks(rocks).ifEmpty { listOf(Blocks.STONE) }
			val few = seams?.let(::blocks).orEmpty()
			val own = 8 * (which + 1)
			var last: Block? = null
			var main = from[0]; var like = listOf(main); var left = 0
			return Array(tall.size) { n ->
				if (left <= 0) {
					left = BED + (BED * unit(own, n)).toInt()
					main = (from - main).ifEmpty { from }.let { it[(unit(own + 1, n) * it.size).toInt()] }
					like = (from - main).sortedBy { apart(it, main) }.take(2).ifEmpty { listOf(main) }
				}
				left -= tall[n]
				val pick = unit(own + 2, n); val other = unit(own + 3, n)
				val block = when {
					thin[n] && few.isNotEmpty() && (clear || pick < FEW) -> few[(other * few.size).toInt()]
					clear -> (from - setOfNotNull(last)).ifEmpty { from }.let { it[(other * it.size).toInt()] }
					pick < MAIN -> main
					else -> like[(other * like.size).toInt()]
				}
				last = block
				block.defaultBlockState()
			}
		}
	}

	/** [under]'s blocks, and where it has bare stone, or leaves it, the land's layers. */
	class Rule(val under: SurfaceRules.RuleSource) : SurfaceRules.RuleSource {
		override fun codec(): KeyDispatchDataCodec<out SurfaceRules.RuleSource> = KeyDispatchDataCodec.of(CODEC)

		override fun apply(context: SurfaceRules.Context): SurfaceRules.SurfaceRule {
			val rule = under.apply(context)
			val land = PlanetSurfaces.land(context.randomState) ?: return rule
			// (Asked down a column, block after block: how its layers lie worked out once for it.)
			var x = Int.MIN_VALUE; var z = Int.MIN_VALUE; var bed = Bed(0.0); var least = 0.0
			var fire: Land.Fire? = null; var height = 0.0; var bare = false; var ice: Land.Sheet? = null; var sand = 0.0; var dune: BlockState? = null
			return SurfaceRules.SurfaceRule { bx, by, bz ->
				val block = rule.tryApply(bx, by, bz)
				val other = block != null && block !== STONE
				if (bx != x || bz != z) {
					x = bx; z = bz; bed = land.bed(bx, bz); least = land.plain(bx, bz)
					val column = land.column(bx, bz)
					fire = column.fire; height = column.height; ice = column.ice; sand = column.sand; dune = null
					// (Its edges ragged.)
					bare = fire.let { it != null && it.bare > 0.3 + 0.4 * unit(Hash.mix(Hash.mix(bx.toLong() * 31 + 5) + bz)) }
				}
				ice?.let { if (by >= it.from - 0.5 && by >= it.ground) return@SurfaceRule iced(bx, by, bz, height, it) }
				// (Dunes: the biome's own sand, all the way down them.)
				if (sand > 0.0 && by >= height - sand - 0.5) {
					if (dune == null) dune = if (other && (land.dry || block!!.`is`(Blocks.SAND) || block.`is`(Blocks.RED_SAND))) block else (if (other && block!!.`is`(BlockTags.TERRACOTTA)) Blocks.RED_SAND else Blocks.SAND).defaultBlockState()
					return@SurfaceRule dune
				}
				fire?.spring?.let { spring -> sprung(bx, by, bz, height, spring)?.let { return@SurfaceRule it } }
				fire?.let { if (by >= it.from && by >= LEAST && (!other || bare || block!!.`is`(Blocks.CALCITE))) return@SurfaceRule land.strata.volcanic(bx, by, bz, height, it.lava, bare) }
				if (other) return@SurfaceRule block
				if (by < least) block else land.strata.at(bx, by, bz, bed)
			}
		}
	}

	companion object {
		/** The lowest they go: where the game's deepslate begins. */
		const val LEAST = 8.0

		/** After how many blocks they're the same again: more than the land's tilted, and high, together. */
		private const val DEEP = 1024

		/** How many layers are seams. */
		private const val SEAMED = 0.14

		/** Where they aren't clear: how thick a bed mostly of one rock is, at least (blocks; twice it at most), how much of it's that, and how many of the seams are; and how far (blocks) either side of where they meet one's in the other. */
		private const val BED = 70
		private const val MAIN = 0.7
		private const val FEW = 0.15
		private const val RAGGED = 1.8

		private fun unit(bits: Long): Double = (bits ushr 11) * (1.0 / (1L shl 53))

		/** How unlike two rocks look: by their colours on a map, but for those whose isn't theirs. */
		private fun apart(a: Block, b: Block): Int {
			fun colour(block: Block) = if (block === Blocks.TUFF) TUFF else block.defaultMapColor().col
			val x = colour(a); val y = colour(b)
			return listOf(16, 8, 0).sumOf { abs((x shr it and 255) - (y shr it and 255)) }
		}

		private const val TUFF = 0x6C6D66

		/** The block at [x], [y], [z] of ice [height] high: snow, then packed ice, blue in bands down where it's pressed; at a glacier's edge what it's brought down. */
		private fun iced(x: Int, y: Int, z: Int, height: Double, sheet: Land.Sheet): BlockState {
			val any = unit(Hash.mix(Hash.mix(x.toLong() * 31 + y) + z + 78))
			val deep = height - y
			if (sheet.rubble && deep <= 2.0) return (if (any < 0.45) Blocks.GRAVEL else if (any < 0.7) Blocks.COBBLESTONE else if (any < 0.85) Blocks.STONE else Blocks.PACKED_ICE).defaultBlockState()
			if (deep <= SNOW + any) return Blocks.SNOW_BLOCK.defaultBlockState()
			return (if (deep > BLUE + 4.0 * any && (y + (2.0 * any).toInt()).mod(9) < 5) Blocks.BLUE_ICE else Blocks.PACKED_ICE).defaultBlockState()
		}

		/** The block at [x], [y], [z] of ground [height] high by a [spring]: what its water leaves, coloured by what lives in it, bluest where it's hottest; sulphur where it's sour. None: its own. */
		private fun sprung(x: Int, y: Int, z: Int, height: Double, spring: Land.Spring): BlockState? {
			val deep = height - y
			if (deep > CRUST) return null
			val any = unit(Hash.mix(Hash.mix(x.toLong() * 31 + y) + z + 79))
			val at = spring.at + 0.12 * (any - 0.5)
			val block = when {
				spring.lake -> if (at < -3.0 && any > 0.985 && deep <= 1.0) AstronauticsBlocks.THERMAL_VENT.get() else if (at < -1.0 || any < 0.3) Blocks.CALCITE else if (any < 0.65) Blocks.YELLOW_TERRACOTTA else Blocks.YELLOW_CONCRETE_POWDER
				spring.at >= Land.FAR -> if (deep <= 1.0 && any < 0.12) (if (any < 0.06) Blocks.CALCITE else Blocks.GRAVEL) else return null
				spring.at > 1.25 -> if (any < 0.62) Blocks.CALCITE else if (any < 0.86) Blocks.DIORITE else if (spring.sour) Blocks.YELLOW_CONCRETE_POWDER else Blocks.DRIPSTONE_BLOCK
				// (Boiling up, and steaming.)
				at < 0.55 && any > 0.92 && deep <= 1.0 -> AstronauticsBlocks.THERMAL_VENT.get()
				at < 0.3 && any < 0.05 && deep <= 1.0 -> Blocks.MAGMA_BLOCK
				spring.sour -> if (at < 0.6) Blocks.CALCITE else if (at < 0.85) Blocks.LIME_TERRACOTTA else Blocks.YELLOW_TERRACOTTA
				at < 0.5 -> Blocks.PRISMARINE
				at < 0.7 -> Blocks.LIME_TERRACOTTA
				at < 0.92 -> Blocks.YELLOW_TERRACOTTA
				else -> Blocks.ORANGE_TERRACOTTA
			}
			return block.defaultBlockState()
		}

		/** How deep what springs leave is (blocks). */
		private const val CRUST = 3.0

		/** How deep ice's snow is, and how far down it's blue. */
		private const val SNOW = 1.5
		private const val BLUE = 9.0

		private val STONE = Blocks.STONE.defaultBlockState()
		private val CODEC: MapCodec<Rule> = SurfaceRules.RuleSource.CODEC.fieldOf("under").xmap(::Rule, Rule::under)
		private val REGISTER = DeferredRegister.create(Registries.MATERIAL_RULE, CreateAstronautics.MOD_ID)

		init {
			REGISTER.register("strata") { -> CODEC }
		}

		fun register() {
			REGISTER.register(MOD_BUS)
		}

		/** How high (blocks) the land's base comes, where its layers are level: under the sea's floor and the deepest valleys, mostly; and how much of their tilt it has. */
		private const val BASE = 54.0
		private const val BASE_LIES = 0.25

		/** (By name: a tag's order is its files'.) */
		private fun blocks(tag: TagKey<Block>): List<Block> =
			BuiltInRegistries.BLOCK.getTagOrEmpty(tag).map { it.value() }.sortedBy { BuiltInRegistries.BLOCK.getKey(it).toString() }

		private val ores = ThreadLocal<Strata?>()

		/** Ore put in [level] by [place]: into layers too, if its ground's in them; any other's as the game has it. */
		@JvmStatic
		fun ores(level: ServerLevel, place: () -> Boolean): Boolean {
			val land = PlanetSurfaces.land(level.chunkSource.randomState()) ?: return place()
			ores.set(land.strata)
			try { return place() } finally { ores.remove() }
		}

		/** Whether [state] is a layer's rock of the land that [random]'s for, which caves are cut through. */
		@JvmStatic
		fun carved(random: RandomState, state: BlockState): Boolean = PlanetSurfaces.land(random)?.let { state in it.strata } == true

		/** Whether [state] is a layer's rock that ore's being put in, as it is in stone. */
		@JvmStatic
		fun takesOre(state: BlockState): Boolean = ores.get()?.let { state in it } == true
	}
}
