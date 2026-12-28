package net.kernelpanicsoft.astronautics.world

import com.mojang.serialization.MapCodec
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.TagKey
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.levelgen.SurfaceRules
import net.neoforged.neoforge.registries.DeferredRegister
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The Realistic world type's rock ([PlanetLand]) in layers, one over another from any depth to any height, tilted and folded
 * with the land (Land.lie): under the whole surface, some way down (Land.cover), the game's own stone and deepslate beneath, its deep ores in them as ever.
 * Which rocks, how thick and how they lie, its style's ([Geology]), by tag, so packs and mods can add theirs; in what order,
 * by the planet's seed.
 */
class Strata(seed: Long, geology: Geology = Geology.EARTH) {
	/** What's at each height, before it's tilted: over and over, every [DEEP] blocks. */
	private val layers = layers(seed xor 0x57A7AL, geology.rocks, geology.seams, geology.thick)

	/** And what's under the land's base, if that's another rock. */
	private val base = geology.base?.let { layers(seed xor 0xBA5EL, it, null, geology.thick) }

	private val blocks: Set<Block> = (layers.asSequence() + base.orEmpty().asSequence()).map { it.block }.toSet()

	/** The rock [y] up in layers that lie [lie] blocks lower here than where they're level. */
	fun at(y: Int, lie: Double): BlockState = (if (base != null && y + BASE_LIES * lie < BASE) base else layers)[floor(y + lie).toInt().mod(DEEP)]

	/** Whether [state] is a rock of its layers. */
	operator fun contains(state: BlockState): Boolean = state.block in blocks

	/** [under]'s blocks, and where it has bare stone, or leaves it, the land's layers. */
	class Rule(val under: SurfaceRules.RuleSource) : SurfaceRules.RuleSource {
		override fun codec(): KeyDispatchDataCodec<out SurfaceRules.RuleSource> = KeyDispatchDataCodec.of(CODEC)

		override fun apply(context: SurfaceRules.Context): SurfaceRules.SurfaceRule {
			val rule = under.apply(context)
			val land = PlanetSurfaces.land(context.randomState) ?: return rule
			// (Asked down a column, block after block: how its layers lie worked out once for it.)
			var x = Int.MIN_VALUE; var z = Int.MIN_VALUE; var lie = 0.0; var least = 0.0
			return SurfaceRules.SurfaceRule { bx, by, bz ->
				val block = rule.tryApply(bx, by, bz)
				if (block != null && block !== STONE) return@SurfaceRule block
				if (bx != x || bz != z) { x = bx; z = bz; lie = land.lie(bx, bz); least = land.plain(bx, bz) }
				if (by < least) block else land.strata.at(by, lie)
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

		/** [DEEP] blocks of [rocks]' layers, [seams] among them, [scale] times as thick as Earth's. */
		private fun layers(seed: Long, rocks: TagKey<Block>, seams: TagKey<Block>?, scale: Double): Array<BlockState> {
			val thick = blocks(rocks).ifEmpty { listOf(Blocks.STONE) }
			val thin = seams?.let(::blocks).orEmpty()
			fun unit(n: Int) = (Hash.mix(Hash.mix(seed) + n) ushr 11) * (1.0 / (1L shl 53))
			var n = 0
			val all = ArrayList<BlockState>()
			var last: Block? = null
			while (all.size < DEEP) {
				val seam = thin.isNotEmpty() && unit(n++) < SEAMED
				val from = if (seam) thin else thick
				var block = from[(unit(n++) * from.size).toInt()]
				if (block == last && from.size > 1) block = from[(from.indexOf(block) + 1 + (unit(n) * (from.size - 1)).toInt()) % from.size]
				n++
				val blocks = unit(n++).let { if (seam) 1 + (2 * it).toInt() else 3 + (13 * it * it).toInt() }
				repeat(if (seam) blocks else (blocks * scale).roundToInt().coerceAtLeast(1)) { all += block.defaultBlockState() }
				last = block
			}
			return Array(DEEP) { all[it] }
		}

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
