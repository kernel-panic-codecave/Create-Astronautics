package net.kernelpanicsoft.astronautics.world

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import dev.nyon.klf.MOD_BUS
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.land.Land
import net.minecraft.core.registries.Registries
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.util.StringRepresentable
import net.minecraft.world.level.biome.Biomes
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.levelgen.SurfaceRules
import net.minecraft.world.level.levelgen.synth.NormalNoise
import net.neoforged.neoforge.registries.DeferredRegister
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow

/**
 * What wear has left on the Realistic world type's ground ([PlanetLand]), as a surface rule asks: bare rock where it's too
 * steep for soil, scree under that, silt by rivers. By how steep the ground is there: near, from its own columns; in far terrain
 * and on globes as they're told it ([Sloped]), so the rules are the same ones and the ground looks the same.
 */
class Wear(val left: Left) : SurfaceRules.ConditionSource {
	enum class Left(private val id: String) : StringRepresentable {
		NOTHING("nothing"), ROCK("rock"), SCREE("scree"), SILT("silt");

		override fun getSerializedName(): String = id
	}

	/** Ground that's told how steep it is (a stand-in chunk's): blocks a block east and south, as seen over [span] blocks. */
	interface Sloped {
		val slopeX: Double
		val slopeZ: Double
		val span: Double
	}

	override fun codec(): KeyDispatchDataCodec<out SurfaceRules.ConditionSource> = KeyDispatchDataCodec.of(CODEC)

	override fun apply(context: SurfaceRules.Context): SurfaceRules.Condition {
		val land = PlanetSurfaces.land(context.randomState) ?: return SurfaceRules.Condition { false }
		val noise = context.randomState.getOrCreateNoise(PlanetStyles.GROUND)
		val told = context.chunk as? Sloped
		val last = last.get()
		return SurfaceRules.Condition { last.of(land, noise, context.blockX, context.blockZ, told) == left }
	}

	/** What a thread last found left, and where: asked for each kind of it, block after block down the same column, it's worked out once. */
	private class Last {
		private var land: PlanetLand? = null
		private var x = 0
		private var z = 0
		private var slopeX = 0.0
		private var slopeZ = 0.0
		private var span = 0.0
		private var left = Left.NOTHING

		fun of(land: PlanetLand, noise: NormalNoise, x: Int, z: Int, told: Sloped?): Left {
			// (Not told: as no span is.)
			val slopeX = told?.slopeX ?: 0.0; val slopeZ = told?.slopeZ ?: 0.0; val span = told?.span ?: -1.0
			if (this.land !== land || this.x != x || this.z != z || this.slopeX != slopeX || this.slopeZ != slopeZ || this.span != span) {
				left = Companion.of(land, noise, x, z, told)
				this.land = land; this.x = x; this.z = z; this.slopeX = slopeX; this.slopeZ = slopeZ; this.span = span
			}
			return left
		}
	}

	companion object {
		private val CODEC: MapCodec<Wear> = (StringRepresentable.fromEnum(Left::values) as Codec<Left>).fieldOf("left").xmap(::Wear, Wear::left)
		private val last = ThreadLocal.withInitial { Last() }
		private val REGISTER = DeferredRegister.create(Registries.MATERIAL_CONDITION, CreateAstronautics.MOD_ID)

		init {
			REGISTER.register("wear") { -> CODEC }
		}

		fun register() {
			REGISTER.register(MOD_BUS)
		}

		/** How steep (blocks a block) ground is bare, and how steep scree lies; how steep, at most, silt does. */
		const val BARE = 0.85
		const val LOOSE = 0.6
		private const val FLAT = 0.45

		/** How ragged their edges are: how much the ground's patches add to a slope. */
		private const val RAGGED = 0.12

		/** How far up a slope its scree comes from (blocks), how far from a river its silt lies, and how far its bank goes, whose slope's down into the water. */
		private const val FALL = 9.0
		private const val BANKS = 3.5
		private const val BANK = 3.0

		/** Seen over more than this (blocks), a slope says nothing: as much is bare as is, on the whole, of mountains and of tableland. */
		private const val BLIND = 100.0
		private const val BARE_RANGE = 0.19
		private const val BARE_TABLE = 0.045

		/** How much gentler ground looks, measured over [span] blocks, than it is (Land's, as many of its places as steep). */
		fun gentler(span: Double): Double = if (span <= 2.0) 1.0 else 1.0 / (1.0 + (span / 32.0).pow(0.85))

		/** What's left at block [x], [z] of [land], as steep as it's [told]; else as its columns are. */
		fun of(land: PlanetLand, noise: NormalNoise, x: Int, z: Int, told: Sloped?): Left {
			val column = land.column(x, z)
			if (column.water != Land.NONE || column.height < SEA || column.sand > 0.0 || column.ice != null) return Left.NOTHING
			// (Patches, some −2 to 2.)
			val patch = PlanetSurfaces.surfaceNoise(noise, x.toDouble(), 0.0, z.toDouble(), 1.0) { nx, nz -> noise.getValue(nx, 0.0, nz) } / PlanetStyles.Mix.SPREAD
			if (told != null && told.span > BLIND) {
				val bare = BARE_RANGE * column.range + BARE_TABLE * column.table
				return if (bare > 0.001 && patch < PlanetStyles.Mix.normal(bare)) Left.ROCK else Left.NOTHING
			}
			// (Right by a river it falls away into its bed: that's no face of rock.)
			val silty = column.shore < BANKS + 1.5 * patch
			if (column.shore < BANK) return if (silty) Left.SILT else Left.NOTHING
			val east = told?.slopeX ?: land.slopeX(x, z)
			val south = told?.slopeZ ?: land.slopeZ(x, z)
			val steep = hypot(east, south)
			val slope = steep / gentler(told?.span ?: 1.0) + RAGGED * patch.coerceIn(-2.0, 2.0)
			if (slope > BARE) return Left.ROCK
			if (slope > LOOSE) {
				// (Fallen from bare rock up the slope; from far off, that's not looked for: half of it is.)
				if (told != null) return if (patch > 0.0) Left.SCREE else Left.NOTHING
				val ux = x + floor(east / steep * FALL).toInt(); val uz = z + floor(south / steep * FALL).toInt()
				return if (hypot(land.slopeX(ux, uz), land.slopeZ(ux, uz)) > BARE) Left.SCREE else Left.NOTHING
			}
			if (silty && slope < FLAT) return Left.SILT
			return Left.NOTHING
		}

		/** Under this the ground's the sea's. */
		private const val SEA = 62.0

		/** [style]'s ground bare where it's too steep for any other, with scree under that; not where it's banded already. */
		fun bare(style: PlanetStyles.Style): SurfaceRules.RuleSource {
			val stone = SurfaceRules.ifTrue(SurfaceRules.UNDER_FLOOR, SurfaceRules.state(Blocks.STONE.defaultBlockState()))
			val scree = SurfaceRules.sequence(SurfaceRules.ifTrue(SurfaceRules.ON_FLOOR, PlanetStyles.Mix(listOf(Blocks.STONE to 0.3, Blocks.GRAVEL to 0.7)).rule()), stone)
			val bare = SurfaceRules.sequence(SurfaceRules.ifTrue(Wear(Left.ROCK), stone), SurfaceRules.ifTrue(Wear(Left.SCREE), scree))
			val banded = style.layers.filterValues { it.under === PlanetStyles.STRATA || it.deep === PlanetStyles.STRATA }.keys.toTypedArray()
			return SurfaceRules.ifTrue(SurfaceRules.abovePreliminarySurface(), if (banded.isEmpty()) bare else SurfaceRules.ifTrue(SurfaceRules.not(SurfaceRules.isBiome(*banded)), bare))
		}

		/** The ground's top blocks as wear's left them, before the game's own: none where a biome's ground is its own rock, ice or bands. */
		fun rule(): SurfaceRules.RuleSource {
			fun block(block: Block) = SurfaceRules.state(block.defaultBlockState())
			fun left(left: Left, vararg rules: SurfaceRules.RuleSource) = SurfaceRules.ifTrue(Wear(left), SurfaceRules.sequence(*rules))
			val floor = SurfaceRules.ON_FLOOR; val under = SurfaceRules.UNDER_FLOOR
			val sandy = SurfaceRules.isBiome(Biomes.DESERT, Biomes.BEACH, Biomes.SNOWY_BEACH)
			val own = SurfaceRules.isBiome(Biomes.BADLANDS, Biomes.ERODED_BADLANDS, Biomes.WOODED_BADLANDS, Biomes.FROZEN_PEAKS, Biomes.JAGGED_PEAKS,
				Biomes.STONY_PEAKS, Biomes.SNOWY_SLOPES, Biomes.STONY_SHORE, Biomes.MUSHROOM_FIELDS, Biomes.SWAMP, Biomes.MANGROVE_SWAMP)
			fun mix(vararg blocks: Pair<Block, Double>) = PlanetStyles.Mix(blocks.toList()).rule()
			return SurfaceRules.ifTrue(SurfaceRules.abovePreliminarySurface(), SurfaceRules.ifTrue(SurfaceRules.not(own), SurfaceRules.sequence(
				SurfaceRules.ifTrue(sandy, left(Left.ROCK, SurfaceRules.ifTrue(under, block(Blocks.SANDSTONE)))),
				SurfaceRules.ifTrue(SurfaceRules.not(sandy), SurfaceRules.sequence(
					left(Left.ROCK, SurfaceRules.ifTrue(under, block(Blocks.STONE))),
					left(Left.SCREE, SurfaceRules.ifTrue(floor, mix(Blocks.STONE to 0.2, Blocks.GRAVEL to 0.5, Blocks.COARSE_DIRT to 0.3)), SurfaceRules.ifTrue(under, block(Blocks.STONE))),
					left(Left.SILT, SurfaceRules.ifTrue(floor, mix(Blocks.MUD to 0.25, Blocks.GRAVEL to 0.3, Blocks.SAND to 0.25, Blocks.COARSE_DIRT to 0.2))),
				)),
			)))
		}
	}
}
