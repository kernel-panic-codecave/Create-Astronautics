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

/**
 * The Realistic world type's rock ([PlanetLand]) in layers, one over another from any depth to any height, tilted and folded
 * with the land (Land.lie): under the whole surface, some way down (Land.cover), the game's own stone and deepslate beneath, its deep ores in them as ever.
 * Which rocks, by tag ([ROCKS], and [SEAMS], of which there's only a thin layer here and there), so packs and mods can add
 * theirs; how they lie on one another, by the planet's seed.
 */
class Strata(seed: Long) {
	/** What's at each height, before it's tilted: over and over, every [DEEP] blocks. */
	private val layers: Array<BlockState> = run {
		val rocks = blocks(ROCKS).ifEmpty { listOf(Blocks.STONE) }
		val seams = blocks(SEAMS)
		fun unit(n: Int) = (Hash.mix(Hash.mix(seed xor 0x57A7AL) + n) ushr 11) * (1.0 / (1L shl 53))
		var n = 0
		val all = ArrayList<BlockState>()
		var last: Block? = null
		while (all.size < DEEP) {
			val seam = seams.isNotEmpty() && unit(n++) < SEAMED
			val from = if (seam) seams else rocks
			var block = from[(unit(n++) * from.size).toInt()]
			if (block == last && from.size > 1) block = from[(from.indexOf(block) + 1 + (unit(n) * (from.size - 1)).toInt()) % from.size]
			n++
			val thick = unit(n++).let { if (seam) 1 + (2 * it).toInt() else 3 + (13 * it * it).toInt() }
			repeat(thick) { all += block.defaultBlockState() }
			last = block
		}
		Array(DEEP) { all[it] }
	}

	/** The rock [y] up in layers that lie [lie] blocks lower here than where they're level. */
	fun at(y: Int, lie: Double): BlockState = layers[floor(y + lie).toInt().mod(DEEP)]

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
		val ROCKS: TagKey<Block> = TagKey.create(Registries.BLOCK, CreateAstronautics.id("strata"))
		val SEAMS: TagKey<Block> = TagKey.create(Registries.BLOCK, CreateAstronautics.id("strata_seams"))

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

		/** (By name: a tag's order is its files'.) */
		private fun blocks(tag: TagKey<Block>): List<Block> =
			BuiltInRegistries.BLOCK.getTagOrEmpty(tag).map { it.value() }.sortedBy { BuiltInRegistries.BLOCK.getKey(it).toString() }

		private val ores = ThreadLocal.withInitial { false }

		/** Ore put in [level] by [place]: into layers too, if its ground's in them; any other's as the game has it. */
		@JvmStatic
		fun ores(level: ServerLevel, place: () -> Boolean): Boolean {
			if (PlanetSurfaces.land(level.chunkSource.randomState()) == null) return place()
			ores.set(true)
			try { return place() } finally { ores.set(false) }
		}

		/** Whether [state] is a layer's rock of the land that [random]'s for, which caves are cut through. */
		@JvmStatic
		fun carved(random: RandomState, state: BlockState): Boolean = (state.`is`(ROCKS) || state.`is`(SEAMS)) && PlanetSurfaces.land(random) != null

		/** Whether [state] is a layer's rock that ore's being put in, as it is in stone. */
		@JvmStatic
		fun takesOre(state: BlockState): Boolean = ores.get() && (state.`is`(ROCKS) || state.`is`(SEAMS))
	}
}
