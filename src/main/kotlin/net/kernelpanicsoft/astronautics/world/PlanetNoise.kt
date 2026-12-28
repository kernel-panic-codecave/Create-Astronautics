package net.kernelpanicsoft.astronautics.world

import net.kernelpanicsoft.astronautics.physics.toDegrees
import java.util.IdentityHashMap
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.PI
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import com.mojang.serialization.Codec
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceLocation
import net.minecraft.tags.TagKey
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.world.level.biome.Climate
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.DensityFunctions
import net.minecraft.util.RandomSource
import net.minecraft.world.level.levelgen.NoiseRouter
import net.minecraft.world.level.levelgen.Noises
import net.minecraft.world.level.levelgen.PositionalRandomFactory
import net.minecraft.world.level.levelgen.blending.Blender
import net.minecraft.world.level.levelgen.structure.BoundingBox
import net.minecraft.world.level.levelgen.synth.BlendedNoise
import net.minecraft.world.level.levelgen.synth.ImprovedNoise
import net.minecraft.world.level.levelgen.synth.NormalNoise
import kotlin.math.sqrt

/**
 * A planet's terrain, from whatever generates the overworld (vanilla's density functions, or a pack's: Terralith,
 * Tectonic), made to suit a planet's level (docs/space.md): never its settings or its functions replaced, only what's
 * sampled of them redirected where it's sampled. A planet's noise state ([router], [sampler]) has the pack's own
 * functions, its noises, and what it interpolates, tagged with the planet (PlanetTagged); what computes them (mixins in
 * mixin.world) asks here. (Craters alone are put in: a planetoid's own.)
 *
 * - **Seamless**: the level is a square that wraps both ways (StitchedSquare.WRAP), and each noise with it, a whole number
 *   of its cells round the planet ([Shape.whole], WholeNoise). On a planet made before they did: across a [Shape.band] at the
 *   square's far edges, things are blended with themselves one side's width back: at the edge they're exactly what
 *   they are at the opposite edge, so they meet. Everywhere else they're untouched (the level never reaches past its
 *   square: the chunk caches keep working).
 *   - The terrain (whatever's interpolated: the final density, noodle caves) as a whole, its density blended linearly,
 *     at the generator's cell corners: one landscape morphs into the other across the band, as vanilla blends new
 *     chunks into old. (Blending its noises one by one instead makes a third landscape in the band, belonging to
 *     neither side, that snaps to the far one in its last few blocks: terrain isn't linear in its noises.)
 *   - Everything else (climate for the biomes, aquifers', veins' noises) noise leaf by leaf, whatever tree a pack
 *     builds round them, keeping each noise's spread.
 * - **Continents to the planet's size** ([Shape.climateScale]), sea between them ([Shape.split], [Sampled.continents]): a
 *   noise that is a pack's continents is one in the noise tag `astronautics:continents`. Its landforms (erosion and ridges:
 *   `astronautics:landforms`) to it too, on a [Shape.whole] planet: ranges and plains as wide as its lands, with the same
 *   noise at its own scale in them ([Sampled.landform]), so there are hills, valleys and rivers of the size they are
 *   anywhere. The rest of the climate (temperature, humidity) is at its own scale ([Shape.biomeScale]: a planet too small
 *   for it, faster), so biomes are.
 * - **Latitudes** ([temperature], [humidity]): in the climate sampler itself, a level's and each chunk's alike.
 */
object PlanetNoise {
	/**
	 * A planet level's rectangle ([centreX], [centreZ], [half] east and west, [halfZ] north and south: a planet's twice as
	 * wide as it's high, as its globe's map is, so its ground's in proportion east-west and north-south alike at its
	 * equator; a square's the same either way), the band at its far edges that's blended
	 * across ([band] blocks), how much faster its continents vary ([climateScale]) and the rest of its climate
	 * ([biomeScale]), whether its continents are [split] by seas, which noises are climate, and how far
	 * any of those are moved ([shifts], by noise: its style's, PlanetStyles.Style.shifts; each kept within ±1), its
	 * [craters], if it has them (its style's), whether its noises go round it of themselves, nothing blended ([whole]), how much faster
	 * its climate's broad regions vary, over the biomes in them ([regions], [Sampled.climate]; 0: it has none), and how much
	 * faster its ranges and plains do ([ranges], [Sampled.landform]), its land in them the game's own size (0: it has none,
	 * its land as wide as its biomes, and what moves its noises about not to their scale, [moved]: a world made before them);
	 * and how warm it is for its kind, −1 to 1 ([warmth]: by its star, PlanetClass.warmth; its temperature's, [Latitude]);
	 * and whether its ground's its globe's, folded ([folded]: GuyouMap): what's as wide as the planet is then sampled on
	 * the globe, the rest on the ground, each of its north and south edges meeting itself turned half round; and its ice
	 * caps, if it has them ([cap]: its style's); and how hilly its land is ([relief]: its style's; 1 as the overworld's, 0 one plain, [Sampled.calm]);
	 * and whether it's a moon that keeps its ground's middle to its planet ([faces]), its seas of lava then on that side (Craters);
	 * and what rock it's of, if its style says ([geology]).
	 */
	data class Shape(
		val centreX: Int,
		val centreZ: Int,
		val half: Int,
		val band: Int,
		val climateScale: Double,
		val climateNoises: Set<ResourceLocation> = VANILLA_CLIMATE,
		val shifts: Map<ResourceLocation, Double> = emptyMap(),
		val craters: Craters? = null,
		val halfZ: Int = half,
		val biomeScale: Double = climateScale,
		val split: Boolean = false,
		val whole: Boolean = false,
		val regions: Double = 0.0,
		val ranges: Double = 0.0,
		val warmth: Double = 0.0,
		val folded: Boolean = false,
		val cap: Cap? = null,
		val relief: Double = 1.0,
		val faces: Boolean = false,
		val geology: Geology? = null,
	) {
		/** Its ground as its globe's, if it's [folded]. */
		val globe: GuyouMap? = if (folded) GuyouMap(half.toDouble()) else null

		/** Its width east-west, and north-south. */
		val side: Int get() = 2 * half
		val sideZ: Int get() = 2 * halfZ

		init {
			// (Positional randoms wrap a whole number of aquifer cells (16 blocks) round: its sides must hold them.)
			require(!folded || whole && half == 2 * halfZ && centreX == 0 && centreZ == 0) { "a ground that folds is twice as wide as high, round 0, 0" }
			require(side % 16 == 0 && sideZ % 16 == 0 && (centreX - half) % 16 == 0 && (centreZ - halfZ) % 16 == 0) { "a planet's rectangle must lie on the 16-block grid" }
		}

		/** What takes block ([x], [z]), wherever it is past the edges, to where on the map it really is. */
		fun onto(x: Long, z: Long): MapMove {
			val x0 = (centreX - half).toLong(); val z0 = (centreZ - halfZ).toLong()
			val around = if (folded) 2L * sideZ else sideZ.toLong()
			val mx = (x - x0).floorDiv(side.toLong()) * side; val mz = (z - z0).floorDiv(around) * around
			if (z - mz - z0 < sideZ) return MapMove(false, -mx, -mz)
			// (Past a fold: a map's height on, turned half round. Its x then likewise onto the map.)
			return MapMove(true, x + 1 + (half - 1 - x - x0).mod(side.toLong()) + x0, mz + sideZ)
		}

		/** Of those [turned] or not (only a ground that folds has any), what takes ([x], [z]) the nearest it can to ([toX], [toZ]). */
		fun near(x: Double, z: Double, toX: Double, toZ: Double, turned: Boolean): MapMove {
			val around = if (folded) 2L * sideZ else sideZ.toLong()
			fun whole(d: Double, side: Long) = (d / side).roundToLong() * side
			return if (turned) MapMove(true, half + whole(toX - (half - x), side.toLong()), sideZ + whole(toZ - (sideZ - z), around))
				else MapMove(false, whole(toX - x, side.toLong()), whole(toZ - z, around))
		}

		/** What takes ([x], [z]) the nearest any does to ([toX], [toZ]): the short way round the planet. */
		fun near(x: Double, z: Double, toX: Double, toZ: Double): MapMove {
			val straight = near(x, z, toX, toZ, false)
			if (!folded) return straight
			val turned = near(x, z, toX, toZ, true)
			fun off(m: MapMove): Double { val dx = m.x(x) - toX; val dz = m.z(z) - toZ; return dx * dx + dz * dz }
			return if (off(turned) < off(straight)) turned else straight
		}

		/** Whether all of the [size] blocks each way from ([x], [z]) are on the map; whether any are. */
		fun within(x: Long, z: Long, size: Long): Boolean =
			x >= centreX - half && x + size <= centreX + half && z >= centreZ - halfZ && z + size <= centreZ + halfZ
		fun touches(x: Long, z: Long, size: Long): Boolean =
			x < centreX + half && x + size > centreX - half && z < centreZ + halfZ && z + size > centreZ - halfZ

		/** How far into the far band a block [offset] from the centre is, east-west, smoothed: 0 before it, 1 at the edge. */
		fun weight(offset: Int): Double = smooth(offset, half)

		/** The same north-south. */
		fun weightZ(offset: Int): Double = smooth(offset, halfZ)

		private fun smooth(offset: Int, half: Int): Double {
			if (whole) return 0.0
			val t = ((offset - (half - band)).toDouble() / band).coerceIn(0.0, 1.0)
			return t * t * (3.0 - 2.0 * t)
		}

		/**
		 * A noise of no mean sampled seamlessly at noise coordinates [x], [z], which are [scale] times a block's: blended
		 * as [sampled]'s are (with its value a side's width back, keeping its spread), by [sample] at noise coordinates.
		 */
		fun blend(x: Double, z: Double, scale: Double, sample: (Double, Double) -> Double): Double {
			val wx = weight(floor(x / scale).toInt() - centreX)
			val wz = weightZ(floor(z / scale).toInt() - centreZ)
			if (wx == 0.0 && wz == 0.0) return sample(x, z)
			var sum = 0.0
			var squares = 0.0
			for (a in 0..1) for (b in 0..1) {
				val w = (if (a == 0) 1.0 - wx else wx) * (if (b == 0) 1.0 - wz else wz)
				if (w == 0.0) continue
				sum += w * sample(x - a * scale * side, z - b * scale * sideZ)
				squares += w * w
			}
			return sum / sqrt(squares)
		}

		/** [base] with its x and z wrapped round the rectangle, [cell] blocks a unit: what's past one edge is what's at the other. */
		fun wrapped(base: PositionalRandomFactory, cell: Int): PositionalRandomFactory =
			if (folded) FoldedRandom(base, half / cell) else WrappedRandom(base, (centreX - half).floorDiv(cell), (centreZ - halfZ).floorDiv(cell), side / cell, sideZ / cell)

		/** Whether [box] (inclusive) lies inside the rectangle with [margin] blocks to spare on every side. */
		fun holds(box: BoundingBox, margin: Int): Boolean =
			box.minX() - margin >= centreX - half && box.maxX() + margin < centreX + half &&
				box.minZ() - margin >= centreZ - halfZ && box.maxZ() + margin < centreZ + halfZ
	}

	/** Vanilla's climate noises (Terralith uses them too). */
	val VANILLA_CLIMATE: Set<ResourceLocation> = setOf("temperature", "vegetation", "continentalness", "erosion", "ridge")
		.map { ResourceLocation.withDefaultNamespace(it) }.toSet()

	/** The noises that are continents, a pack's too (data/astronautics/tags/worldgen/noise/continents.json). */
	val CONTINENTS: TagKey<NormalNoise.NoiseParameters> = TagKey.create(Registries.NOISE, CreateAstronautics.id("continents"))

	/** The rest of the climate's noises, a pack's too (climate.json there), beside a shape's [Shape.climateNoises]. */
	val CLIMATE: TagKey<NormalNoise.NoiseParameters> = TagKey.create(Registries.NOISE, CreateAstronautics.id("climate"))

	/** The noises that shape the land, a pack's too (landforms.json there): how worn it is, and its ridges. */
	val LANDFORMS: TagKey<NormalNoise.NoiseParameters> = TagKey.create(Registries.NOISE, CreateAstronautics.id("landforms"))

	/** Vanilla's own, whether or not the tags are in yet. */
	private val VANILLA_CONTINENTS = setOf("continentalness", "continentalness_large").map { ResourceLocation.withDefaultNamespace(it) }.toSet()

	private val VANILLA_LANDFORMS = setOf("erosion", "erosion_large", "ridge").map { ResourceLocation.withDefaultNamespace(it) }.toSet()

	/** [router] (wired: its noises made) for a planet of [shape]: its own functions, tagged; [craters] put in, if it has them, and its [land], if its ground's that. */
	fun router(router: NoiseRouter, shape: Shape, craters: Craters.Field? = null, land: PlanetLand? = null): NoiseRouter {
		val r = router.mapAll(Tagger(shape, craters, mirrors(router.continents()), land))
		if (craters == null) return r
		return NoiseRouter(r.barrierNoise(), r.fluidLevelFloodednessNoise(), r.fluidLevelSpreadNoise(), r.lavaNoise(), r.temperature(), r.vegetation(),
			r.continents(), r.erosion(), Craters.Depth(r.depth(), craters), r.ridges(), r.initialDensityWithoutJaggedness(), r.finalDensity(),
			r.veinToggle(), r.veinRidged(), r.veinGap())
	}

	/** [sampler] (the biome source's climate) for a planet of [shape]: its own functions, tagged, and it by latitude; [craters] put in, if it has them, and its [land], if its ground's that. */
	fun sampler(sampler: Climate.Sampler, shape: Shape, craters: Craters.Field? = null, land: PlanetLand? = null): Climate.Sampler {
		val tag = Tagger(shape, craters, mirrors(sampler.continentalness()), land)
		return Climate.Sampler(
			sampler.temperature().mapAll(tag), sampler.humidity().mapAll(tag), sampler.continentalness().mapAll(tag),
			sampler.erosion().mapAll(tag), sampler.depth().mapAll(tag).let { if (craters != null) Craters.Depth(it, craters) else it }, sampler.weirdness().mapAll(tag), sampler.spawnTarget(),
		).also { tag(it, shape) }
	}

	/** How far inland a planet of [shape] is, by [router]'s continents. */
	fun continents(router: NoiseRouter, shape: Shape): DensityFunction = router.continents().let { it.mapAll(Tagger(shape, null, mirrors(it), null)) }

	/** How much rain falls on one, by [router]'s humidity. */
	fun rain(router: NoiseRouter, shape: Shape): DensityFunction = router.vegetation().mapAll(Tagger(shape, null, false, null))

	private fun tag(what: Any, planet: Any) = (what as PlanetTagged).`astronautics$setPlanet`(planet)

	/** Whether [holder]'s noise is a pack's continents. */
	private fun isContinents(holder: DensityFunction.NoiseHolder): Boolean =
		holder.noiseData().unwrapKey().map { it.location() in VANILLA_CONTINENTS }.orElse(false) || holder.noiseData().`is`(CONTINENTS)

	/**
	 * Whether a pack mirrors its continents' noise itself (Tectonic: sea along where it's zero, as [Sampled.continents]
	 * has it), so they're its own to split. Told by what [continents] makes of it, not how: with the noise held at a value
	 * and at its negative, the same, if not at every value. (What shapes them otherwise, Terralith, is given ours to shape:
	 * they're as far to either side as vanilla's.)
	 */
	private fun mirrors(continents: DensityFunction): Boolean {
		fun held(at: Double): List<Double> {
			val function = continents.mapAll {
				val noise = when (it) {
					is DensityFunctions.ShiftedNoise -> it.noise()
					is DensityFunctions.Noise -> it.noise()
					is PlanetNoiseLeaf -> it.`astronautics$noise`()
					else -> null
				}
				if (noise != null && isContinents(noise)) DensityFunctions.constant(at) else it
			}
			return (0 until 8).map { function.compute(DensityFunction.SinglePointContext(it * 3001, 0, it * -5003)) }
		}
		val values = listOf(0.1, 0.3, 0.6)
		val over = values.map { held(it) }
		return over.distinct().size > 1 && over == values.map { held(-it) }
	}

	/** How a planet of [shape] has a noise sampled: [scale] times faster across, moved by [shift], and, [split], as continents; [bare], not blended itself: what it's part of is, as a whole;
	 * [mirrored], a pack's continents that it mirrors ([mirrors]): moved from zero or to it, either side, not up or down. */
	class Sampled(val shape: Shape, val scale: Double, val shift: Double, val split: Boolean, val bare: Boolean = false, val mirrored: Boolean = false,
			val landform: Boolean = false, val region: Boolean = false, val detail: Double = 1.0, val ridge: Boolean = false) {
		/** Whether it's as wide as the planet: on one whose ground folds, sampled on its globe. */
		val wide: Boolean get() = split || mirrored || landform || region || shape.folded && scale < WIDEST

		/** The same, [bare]. */
		fun bared(): Sampled = Sampled(shape, scale, shift, split, bare = true, mirrored, landform, region, detail, ridge)

		/**
		 * Continents apart, of a continents noise of no mean: how far [value] is from zero, either way, is how far inland,
		 * so along where it's zero there's sea, whatever's on either side (an idea of Tectonic's: MIT); [detail], the same
		 * noise at its own scale, for coasts, bays and islands of the size they are anywhere.
		 */
		fun continents(value: Double, detail: Double): Double {
			val inland = abs(value)
			var i = 1
			while (i < INLAND.size - 1 && inland > INLAND[i]) i++
			val t = ((inland - INLAND[i - 1]) / (INLAND[i] - INLAND[i - 1])).coerceAtMost(1.0)
			return (CONTINENTALNESS[i - 1] + (CONTINENTALNESS[i] - CONTINENTALNESS[i - 1]) * t + DETAIL * detail).coerceIn(-1.0, 1.0)
		}

		/**
		 * A landform's noise: [value] as wide as the planet's lands, [range], the same noise some ten times the game's size,
		 * its mountains gathered and its plains between ([Shape.ranges]), and [detail], the game's own, in them: near, the
		 * game's hills, valleys and rivers, and as high.
		 */
		fun landform(value: Double, range: Double, detail: Double): Double = LAND * value + RANGE * range + HILLS * detail

		/** A landform's noise [value], no farther from a worn plain's than its planet's land is hilly ([Shape.relief]): its ridges' between a river's valley (0) and a crest, its erosion's well worn. */
		fun calm(value: Double): Double = if (!landform || shape.relief == 1.0) value else (1.0 - shape.relief) * (if (ridge) PLAIN else WORN) + shape.relief * value.let { if (ridge) it else it.coerceAtMost(MOST_WORN) }

		/** A landform's noise of a planet without ranges: [value] as wide as its lands, and [detail], the same noise at its own scale (as wide as its biomes, where they're wider), in it; spread as far as either. */
		fun landform(value: Double, detail: Double): Double = WIDE * value + LOCAL * detail

		/**
		 * A climate noise in two scales: [value] a broad region's, seen from space, and [detail], the same noise as wide as its
		 * biomes ([Shape.biomeScale]), in it; spread as far as either, so there's as much of each climate as anywhere.
		 */
		fun climate(value: Double, detail: Double): Double = REGION * value + BIOME * detail

		private companion object {
			/** A noise sampled this much slower than the game's is as wide as the planet. */
			const val WIDEST = 0.05

			/** How much of a climate is its region's and how much its place's (their squares sum to 1). */
			const val REGION = 0.8
			const val BIOME = 0.6

			/** How much of a landform is the planet's and how much the place's (their squares sum to 1). */
			const val WIDE = 0.8
			const val LOCAL = 0.6

			/**
			 * A worn plain's ridges and erosion: where the overworld's ground is at its gentlest (TerrainProvider's factor), short of
			 * the crests, and of its broken, windswept hills (erosion 0.45 to 0.55; [MOST_WORN] keeps out of them).
			 */
			const val PLAIN = 0.36
			const val WORN = 0.25
			const val MOST_WORN = 0.4

			/** How much of one is the planet's, its ranges' and its hills', where it has ranges. */
			const val LAND = 0.4
			const val RANGE = 0.9
			const val HILLS = 0.8

			/** How far from zero, and vanilla's continentalness there: deep ocean, ocean, the coast, inland, far inland. */
			val INLAND = doubleArrayOf(0.0, 0.18, 0.35, 0.5, 0.9)
			val CONTINENTALNESS = doubleArrayOf(-0.9, -0.5, -0.15, 0.2, 0.7)
			const val DETAIL = 0.25
		}
	}

	/** How much wider a planet's biomes are than the game's, and the hills and valleys that part them: seen from space, still crossed on foot. */
	private const val BIOMES = 0.33

	/** How much faster a planet's broad climates vary than the game's: some 200 000 blocks across (its temperature's widest waves, 4 096 at the game's). */
	private const val REGIONS = 0.02

	/** How many times as fast as its continents they vary at least, on a planet too small for them. */
	private const val REGIONS_LEAST = 5.0

	/** How much faster a planet's ranges and plains vary than the game's hills: ten to twenty thousand blocks across. */
	private const val RANGES = 0.1

	/** How many times as fast as its continents they vary at least, on a planet too small for them (never faster than its hills). */
	private const val RANGES_LEAST = 3.0

	/** A planet [side] blocks round's [Shape.ranges]. */
	fun ranges(side: Int): Double = maxOf(RANGES, RANGES_LEAST * 8192.0 / side).coerceAtMost(1.0)

	/** A planet [side] blocks round's [Shape.biomeScale] and [Shape.regions]: the game's biomes wider, in broad climates; faster on one too small to hold them. */
	fun biomes(side: Int): Pair<Double, Double> {
		val biomes = maxOf(BIOMES, 8192.0 / side)
		val regions = maxOf(REGIONS, REGIONS_LEAST * 8192.0 / side)
		return biomes to if (regions < 0.5 * biomes) regions else 0.0
	}

	/** How much faster a split planet's continents noise varies than one that isn't: about six continents round it. */
	private const val SPLIT_SCALE = 0.75

	/** How far off (noise units) [Sampled.continents]' detail is taken: from elsewhere in the noise than its continents are. */
	private const val DETAIL_FROM = 4096.0

	/** [WholeNoise.folded]'s salt for a noise's own like, elsewhere in it. */
	private const val SALT = 89

	/** Tags what's a planet's with it; puts its craters and its [land] in, if it has them; the rest as it was. */
	private class Tagger(val shape: Shape, private val craters: Craters.Field?, val mirrored: Boolean, private val land: PlanetLand?) : DensityFunction.Visitor {
		private val bare = Barer()

		override fun visitNoise(holder: DensityFunction.NoiseHolder): DensityFunction.NoiseHolder {
			val noise = holder.noise() ?: return holder
			val id = holder.noiseData().unwrapKey().map { it.location() }.orElse(null)
			val continents = isContinents(holder)
			val apart = continents && shape.split && !mirrored
			val landform = shape.whole && !continents && (id in VANILLA_LANDFORMS || holder.noiseData().`is`(LANDFORMS))
			val climate = !continents && !landform && (id in shape.climateNoises || holder.noiseData().`is`(CLIMATE))
			val region = climate && shape.whole && shape.regions > 0.0
			val scale = when {
				region -> shape.regions
				apart -> shape.climateScale * SPLIT_SCALE
				continents || landform -> shape.climateScale
				climate -> shape.biomeScale
				else -> 1.0
			}
			// (A style's shift for vanilla's continents is for a pack's own, whatever it calls them.)
			val shift = shape.shifts[id] ?: (if (continents) shape.shifts[Noises.CONTINENTALNESS.location()] else null) ?: 0.0
			tag(noise, Sampled(shape, scale, shift, apart, mirrored = continents && mirrored, landform = landform, region = region,
				detail = if (region) shape.biomeScale else if (landform && shape.regions > 0.0 && shape.ranges == 0.0) shape.biomeScale else 1.0, ridge = landform && id != null && "ridge" in id.path))
			return holder
		}

		override fun apply(function: DensityFunction): DensityFunction {
			when (function) {
				// (Its heights, raised by its craters: the terrain's and the climate's depth alike, so a crater's floor is
				// still the surface to its biomes.)
				is DensityFunctions.YClampedGradient -> return craters?.let { Craters.Gradient(function, it) } ?: function
				// (Blended as a whole: its noises, tagged by now, not one by one too.)
				is DensityFunctions.Marker -> if (function.type() == DensityFunctions.Marker.Type.Interpolated)
					return DensityFunctions.interpolated(function.wrapped().mapAll(bare)).also { tag(it, shape) }
				is BlendedNoise -> tag(function, Sampled(shape, 1.0, 0.0, false))
				is PlanetLand.Function -> return if (land != null) PlanetLand.Function(function.part, land) else function
			}
			return function
		}
	}

	/**
	 * Tagged functions, of noises of their own tagged [Sampled.bare]: the same noises (sharing all they're made of), but
	 * other objects, so a chunk's caches of them aren't those of the ones that are blended.
	 */
	private class Barer : DensityFunction.Visitor {
		private val bared = IdentityHashMap<Any, Any>()

		override fun visitNoise(holder: DensityFunction.NoiseHolder): DensityFunction.NoiseHolder =
			holder.noise()?.let { DensityFunction.NoiseHolder(holder.noiseData(), bare(it) as NormalNoise) } ?: holder

		override fun apply(function: DensityFunction): DensityFunction = if (function is BlendedNoise) bare(function) as DensityFunction else function

		private fun bare(noise: Any): Any {
			val planet = (noise as PlanetTagged).`astronautics$planet`() as Sampled? ?: return noise
			return if (planet.bare) noise else bared.getOrPut(noise) { noise.`astronautics$another`().also { tag(it, planet.bared()) } }
		}
	}

	private fun of(holder: DensityFunction.NoiseHolder): Sampled? = holder.noise()?.let { (it as PlanetTagged).`astronautics$planet`() as Sampled? }

	/** How much faster across than its own scale [holder]'s noise is sampled: 1 but for a planet's climate. */
	@JvmStatic
	fun scale(holder: DensityFunction.NoiseHolder): Double = of(holder)?.scale ?: 1.0

	/**
	 * How far [holder]'s noise is moved where the game would move it by [shift] (its own coordinates): as many blocks as the
	 * game's is, so by as much less as it's sampled slower. (Moved by all of it, one hundreds of times as wide was thrown
	 * hundreds of times as many blocks, back and forth every few: the ground and coasts rough all over.)
	 */
	@JvmStatic
	fun moved(holder: DensityFunction.NoiseHolder, shift: Double): Double = of(holder)?.let { if (it.shape.ranges > 0.0) shift * it.scale else shift } ?: shift

	/** Whether [planet] (what a noise is tagged with, or a noise's holder) goes round of itself. */
	@JvmStatic
	fun whole(planet: Any?): Boolean = (planet as? Sampled)?.shape?.whole == true

	@JvmStatic
	fun whole(holder: DensityFunction.NoiseHolder): Boolean = of(holder)?.shape?.whole == true

	/**
	 * [holder]'s noise at [x], [y], [z] ([xzScale] times a block's across), going round its planet. [flat]: the same at every
	 * height (what lays out the land and its climate, all that's seen from orbit): over a ground that folds, sampled on its globe, so
	 * there's no edge or corner in it. What differs with height (caves, overhangs) keeps to the ground, up being up.
	 */
	@JvmStatic
	fun value(holder: DensityFunction.NoiseHolder, x: Double, y: Double, z: Double, xzScale: Double, flat: Boolean): Double {
		val planet = of(holder)!!
		val shape = planet.shape
		if (shape.globe != null) return if (flat || planet.wide) onGlobe(shape, holder.noise()!!, x, y, z, xzScale) else WholeNoise.folded(holder.noise()!!, x, y, z, shape.side * xzScale, 0, false)
		return WholeNoise.value(holder.noise()!!, x, y, z, shape.side * xzScale, 0.0, shape.sideZ * xzScale)
	}

	/** [noise] on the globe [shape]'s ground is of, over [x], [z] on the ground ([xzScale] times a block's), its waves as wide there as on a ground of its width. */
	fun onGlobe(shape: Shape, noise: NormalNoise, x: Double, y: Double, z: Double, xzScale: Double, salt: Int = 0): Double {
		val at = DoubleArray(3)
		shape.globe!!.toGlobe(x / xzScale, z / xzScale, at)
		val radius = shape.side * xzScale / (2.0 * PI)
		return noise.getValue(at[0] * radius + salt * WholeNoise.APART, y + at[2] * radius, at[1] * radius)
	}

	/**
	 * How much of a folded planet's inland there is at block ([x], [z]): none by its ground's corners, which are out at sea;
	 * how far off its coasts are goes in and out by [noise] (the continents' own, finer, [xzScale] theirs), so they're no circle.
	 */
	private fun offCorners(shape: Shape, noise: NormalNoise, x: Int, z: Int, xzScale: Double): Double {
		val at = DoubleArray(3)
		(shape.globe ?: return 1.0).toGlobe(x.toDouble(), z.toDouble(), at)
		val off = acos(((abs(at[1]) + abs(at[2])) * sqrt(0.5)).coerceAtMost(1.0))
		if (off > CORNER_COAST + CORNER_BAYS) return 1.0
		val radius = shape.side * xzScale * 4.0 / (2.0 * PI)
		val bays = noise.getValue(at[0] * radius + DETAIL_FROM, at[2] * radius, at[1] * radius).coerceIn(-1.0, 1.0)
		val t = ((off + CORNER_BAYS * bays - CORNER_SEA) / (CORNER_COAST - CORNER_SEA)).coerceIn(0.0, 1.0)
		return t * t * (3.0 - 2.0 * t)
	}

	/** How near one of the corners (radians of the globe) it's sea, and from where it's as it would be; and how much nearer or further bays and capes have it. */
	private const val CORNER_SEA = 17.0 * PI / 180.0
	private const val CORNER_COAST = 24.0 * PI / 180.0
	private const val CORNER_BAYS = 9.0 * PI / 180.0

	/** What [function], one of the game's three that move others' coordinates, is at [context] by [holder]'s noise (a quarter as fine, four times as high), going round its planet. */
	@JvmStatic
	fun shift(function: DensityFunction, holder: DensityFunction.NoiseHolder, context: DensityFunction.FunctionContext): Double {
		val shape = of(holder)!!.shape
		val x = context.blockX() * 0.25; val y = context.blockY() * 0.25; val z = context.blockZ() * 0.25
		val px = shape.side * 0.25; val pz = shape.sideZ * 0.25
		val noise = holder.noise()!!
		// (Which way things are moved turns with the ground: odd.)
		if (shape.folded) return 4.0 * WholeNoise.folded(noise, x, if (function is DensityFunctions.ShiftA || function is DensityFunctions.ShiftB) 0.0 else y, z, px,
			if (function is DensityFunctions.ShiftB) SALT else 0, true)
		return 4.0 * when (function) {
			is DensityFunctions.ShiftA -> WholeNoise.value(noise, x, 0.0, z, px, 0.0, pz)
			// (The game's: the same noise across, turned on its side.)
			is DensityFunctions.ShiftB -> WholeNoise.value(noise, z, x, 0.0, pz, px, 0.0)
			else -> WholeNoise.value(noise, x, y, z, px, 0.0, pz)
		}
	}

	/** One [octave] of the terrain's base noise at [context], [scale] times a block's across, going round its [planet]. */
	@JvmStatic
	fun octave(octave: ImprovedNoise, planet: Any, context: DensityFunction.FunctionContext, scale: Double, y: Double, step: Double, most: Double): Double {
		val shape = (planet as Sampled).shape
		if (shape.folded) return WholeNoise.terrainOctave(octave, context.blockX() * scale, y, context.blockZ() * scale, step, most, shape.side * scale)
		return WholeNoise.octave(octave, context.blockX() * scale, y, context.blockZ() * scale, step, most, shape.side * scale, 0.0, shape.sideZ * scale)
	}

	/**
	 * [function]'s [value] at [context], a sample of [holder]'s noise at [xzScale] times a block's coordinates (before
	 * [scale]): a planet's its continents' ([Sampled.continents]), blended across its edges, and moved by its style's
	 * shift for it, within ±1 (so continents sunk far don't reach vanilla's mushroom islands', under −1.05); else as it is.
	 */
	@JvmStatic
	fun sampled(function: DensityFunction, holder: DensityFunction.NoiseHolder, value: Double, context: DensityFunction.FunctionContext, xzScale: Double): Double {
		val planet = of(holder) ?: return value
		fun detail(at: Double = xzScale, from: Double = DETAIL_FROM): Double {
			if (planet.shape.folded) return onGlobe(planet.shape, holder.noise()!!, context.blockX() * at, 0.0, context.blockZ() * at, at, if (from == DETAIL_FROM) 1 else 2)
			val x = context.blockX() * at + from; val z = context.blockZ() * at + from
			return if (planet.shape.whole) value(holder, x, 0.0, z, at, true) else holder.getValue(x, 0.0, z)
		}
		val own = if (planet.split) planet.continents(value * offCorners(planet.shape, holder.noise()!!, context.blockX(), context.blockZ(), xzScale * planet.scale), detail())
			else if (planet.mirrored) value * offCorners(planet.shape, holder.noise()!!, context.blockX(), context.blockZ(), xzScale * planet.scale)
			else if (planet.landform && planet.shape.ranges > 0.0) planet.landform(value, detail(xzScale * planet.shape.ranges, 2 * DETAIL_FROM), detail(xzScale * planet.detail))
			else if (planet.landform) planet.landform(value, detail(xzScale * planet.detail))
			else if (planet.region) planet.climate(value, detail(xzScale * planet.detail)) else value
		if (context is Across && context.leaf === function) return own
		val met = planet.calm(if (planet.bare) own else blend(function, planet.shape, own, context, planet.split, leaf = function))
		return when {
			planet.shift == 0.0 -> met
			planet.mirrored -> (abs(met) + planet.shift).coerceIn(0.0, 1.0).let { if (met < 0.0) -it else it }
			else -> (met + planet.shift).coerceIn(-1.0, 1.0)
		}
	}

	/** The terrain's base noise [function]'s [value] at [context] (its lumps, overhangs and hollows), blended across the edges of the planet it's tagged with; as much less as its land's less hilly ([Shape.relief]). */
	@JvmStatic
	fun blended(function: DensityFunction, planet: Any, value: Double, context: DensityFunction.FunctionContext): Double =
		(planet as Sampled).let { val own = value * it.shape.relief; if (it.bare || context is Across && context.leaf === function) own else blend(function, it.shape, own, context, linear = false, leaf = function) }

	/** What's interpolated, [function]'s [value] at [context], blended as a whole across the edges of its [planet] (its [Shape]). */
	@JvmStatic
	fun across(function: DensityFunction, planet: Any, value: Double, context: DensityFunction.FunctionContext): Double =
		if (context is Across) value else blend(function, planet as Shape, value, context, linear = true, leaf = null)

	/**
	 * [interpolated], as a chunk of a planet of [shape] samples it at its cells' corners: blended as [across]. (Once: a
	 * chunk wires its final density twice over, the second time from what it made the first.)
	 */
	@JvmStatic
	fun seamless(interpolated: DensityFunction, shape: Shape): DensityFunction = interpolated as? Seamless ?: Seamless(interpolated, shape)

	/**
	 * [function]'s [here] at [context], blended in [shape]'s far bands with its value a side's width back (and in the far
	 * corner, all four): Σ wᵢ f(xᵢ) / √(Σ wᵢ²), so a noise of no mean keeps its spread through the band ([linear]:
	 * Σ wᵢ f(xᵢ), for what isn't one); smoothstep weights. At the edge only the one over counts, as it does just inside
	 * the opposite edge, where nothing blends: the two meet. [leaf]: [function], if it's one noise ([Across.leaf]).
	 */
	private fun blend(function: DensityFunction, shape: Shape, here: Double, context: DensityFunction.FunctionContext, linear: Boolean, leaf: DensityFunction?): Double {
		val wx = shape.weight(context.blockX() - shape.centreX)
		val wz = shape.weightZ(context.blockZ() - shape.centreZ)
		if (wx == 0.0 && wz == 0.0) return here
		var sum = 0.0
		var squares = 0.0
		for (a in 0..1) for (b in 0..1) {
			val w = (if (a == 0) 1.0 - wx else wx) * (if (b == 0) 1.0 - wz else wz)
			if (w == 0.0) continue
			// (Here, as ever: inside a chunk, its caches answer it as everything else there. A side's width over: outside any
			// chunk being made, so computed straight.)
			sum += w * (if (a == 0 && b == 0) here else function.compute(Across(context, -a * shape.side, -b * shape.sideZ, leaf)))
			squares += w * w
		}
		return if (linear) sum else sum / sqrt(squares)
	}

	/** [value] of temperature at block [x], [z] of [planet] (its [Shape]), by latitude; in its ice caps as cold as can be, and nowhere else ([Cap]). */
	@JvmStatic
	fun temperature(planet: Any, value: Double, x: Int, z: Int): Double {
		val latitude = latitude(planet as Shape, x.toDouble(), z.toDouble())
		val cap = planet.cap
		if (cap != null && cap.covers(latitude, value, planet.warmth)) return Cap.COLD
		val own = Latitude.TEMPERATURE.at(value, latitude) + Latitude.warmed(planet, latitude)
		return if (cap == null) own else own.coerceAtLeast(if (cap.only) Cap.MILD else Cap.COLDEST)
	}

	/** Whether the ground at block [x], [z] is in the ice cap of the planet [sampler]'s for, if that has one. */
	fun capped(sampler: Climate.Sampler, x: Int, z: Int): Boolean {
		val shape = (sampler as PlanetTagged).`astronautics$planet`() as? Shape ?: return false
		val cap = shape.cap ?: return false
		val latitude = latitude(shape, x.toDouble(), z.toDouble())
		return cap.reaches(latitude, shape.warmth) && cap.covers(latitude, sampler.temperature().compute(DensityFunction.SinglePointContext(x, 0, z)), shape.warmth)
	}

	/**
	 * A planet's ice caps: all that's farther from the equator than [latitude] (degrees), their edge wandering with its climate's
	 * noise, nearer the poles on a warm planet and farther out on a cold one. Whether they're the [only] ice it has: elsewhere,
	 * then, it's never cold enough for snow, however its noise falls (a dry world, its frost all at its poles).
	 */
	data class Cap(val latitude: Double, val only: Boolean = false) {
		private fun edge(warmth: Double) = latitude + BY_WARMTH * warmth

		/** Whether they could be at [at] (radians), wherever their edge wanders. */
		fun reaches(at: Double, warmth: Double): Boolean = toDegrees(abs(at)) > edge(warmth) - WANDER

		/** Whether they're at [at] (radians), its temperature's noise [value] there. */
		fun covers(at: Double, value: Double, warmth: Double): Boolean = toDegrees(abs(at)) > edge(warmth) + WANDER * value.coerceIn(-1.0, 1.0)

		companion object {
			/** How far (degrees) their edge goes toward the poles on the warmest planet of its kind, and how far it wanders either way. */
			private const val BY_WARMTH = 12.0
			private const val WANDER = 10.0

			/** The temperature in them; the coldest it is out of them, where there's other snow, and where there isn't (vanilla's snowy biomes are below −0.45). */
			const val COLD = -1.0
			const val COLDEST = -0.9
			const val MILD = -0.4

			val CODEC: Codec<Cap> = RecordCodecBuilder.create { instance ->
				instance.group(
					Codec.doubleRange(0.0, 90.0).fieldOf("latitude").forGetter { it.latitude },
					Codec.BOOL.optionalFieldOf("only", false).forGetter { it.only },
				).apply(instance, ::Cap)
			}
		}
	}

	/** [value] of humidity at block [x], [z] of [planet] (its [Shape]), by latitude; dry in its ice caps, so no forest stands on them. */
	@JvmStatic
	fun humidity(planet: Any, value: Double, x: Int, z: Int): Double {
		val latitude = latitude(planet as Shape, x.toDouble(), z.toDouble())
		val own = Latitude.HUMIDITY.at(value, latitude)
		return if (planet.cap?.covers(latitude, value, planet.warmth) == true) own.coerceAtMost(-0.2) else own
	}

	/** [value] of erosion at block [x], [z] of [planet] (its [Shape]) as its biomes have it: in its ice caps never a windswept hill's (0.45 to 0.55), which has no snow. */
	@JvmStatic
	fun erosion(planet: Any, value: Double, x: Int, z: Int): Double {
		val cap = (planet as Shape).cap
		if (cap == null || value < 0.4 || value > 0.6) return value
		return if (cap.covers(latitude(planet, x.toDouble(), z.toDouble()), 0.0, planet.warmth)) 0.35 else value
	}

	/** Block ([x], [z])'s latitude (radians, north) on a planet of [shape]: its globe's, where its ground's that; else as far as it is north. */
	fun latitude(shape: Shape, x: Double, z: Double): Double {
		val globe = shape.globe ?: return PI / 2 * (shape.centreZ - z) / shape.halfZ
		val at = DoubleArray(3)
		globe.toGlobe(x, z, at)
		return asin(at[2].coerceIn(-1.0, 1.0))
	}

	/** Block ([x], [z])'s longitude (radians, east of the ground's middle) on a planet of [shape]. */
	fun longitude(shape: Shape, x: Double, z: Double): Double {
		val globe = shape.globe ?: return PI * (x - shape.centreX) / shape.half
		val at = DoubleArray(3)
		globe.toGlobe(x, z, at)
		return atan2(at[1], at[0])
	}

	/** Which way true north is at block ([x], [z]) on a planet of [shape]: radians clockwise from the blocks' (−z). */
	fun north(shape: Shape, x: Double, z: Double): Double = shape.globe?.north(x, z) ?: 0.0

	/**
	 * A sample a side's width over from where one's blended ([blend]). What's blended as a whole isn't again there. A
	 * noise is, as it'd be for anything there: over in x, it may still be in z's band, and must be what's ordinarily there
	 * for the two edges to meet. Only [leaf], the one noise being blended, is its own bare value, before its shift
	 * (not what it reads: its coordinates' shifts are the ordinary ones, whatever's cached of them the same for all).
	 * Never one in place: inside the chunk being made, the chunk's caches would answer it with what they hold for
	 * ordinary lookups there (blended), and ordinary lookups with what they'd cached for it.
	 */
	private class Across(val x: Int, val y: Int, val z: Int, val blend: Blender, val leaf: DensityFunction?) : DensityFunction.FunctionContext {
		constructor(base: DensityFunction.FunctionContext, dx: Int, dz: Int, leaf: DensityFunction?) :
			this(base.blockX() + dx, base.blockY(), base.blockZ() + dz, base.getBlender(), leaf)

		override fun blockX(): Int = x
		override fun blockY(): Int = y
		override fun blockZ(): Int = z
		override fun getBlender(): Blender = blend
	}

	/** What a chunk interpolates ([inner]), blended across its planet's edges ([blend]) where the chunk samples it. */
	private class Seamless(val inner: DensityFunction, val shape: Shape) : DensityFunction {
		override fun compute(context: DensityFunction.FunctionContext): Double {
			val here = inner.compute(context)
			return if (context is Across) here else blend(inner, shape, here, context, linear = true, leaf = null)
		}

		override fun fillArray(array: DoubleArray, provider: DensityFunction.ContextProvider) = provider.fillAllDirectly(array, this)
		override fun mapAll(visitor: DensityFunction.Visitor): DensityFunction = visitor.apply(Seamless(inner.mapAll(visitor), shape))
		override fun minValue(): Double = inner.minValue()
		override fun maxValue(): Double = inner.maxValue()
		override fun codec(): KeyDispatchDataCodec<out DensityFunction> = KeyDispatchDataCodec.of(MapCodec.unit(this))
	}

	/** Positional randoms ([base]) on a ground that folds (GuyouMap), [half] units from its middle to its east edge: what's past an edge is what's there. */
	private class FoldedRandom(val base: PositionalRandomFactory, val half: Int) : PositionalRandomFactory {
		override fun at(x: Int, y: Int, z: Int): RandomSource {
			// (Units, not places: over the edge the first is the first inside it.)
			val v = (z + half / 2).mod(2 * half) - half / 2
			val turned = v >= half / 2
			val u = if (turned) half - 1 - x else x
			return base.at((u + half).mod(2 * half) - half, y, if (turned) half - 1 - v else v)
		}
		override fun fromHashOf(name: String): RandomSource = base.fromHashOf(name)
		override fun fromSeed(seed: Long): RandomSource = base.fromSeed(seed)
		override fun parityConfigString(builder: StringBuilder) = base.parityConfigString(builder)
	}

	/** Positional randoms ([base]) whose x and z wrap round [period] units from [minX], [minZ]. */
	private class WrappedRandom(val base: PositionalRandomFactory, val minX: Int, val minZ: Int, val period: Int, val periodZ: Int) : PositionalRandomFactory {
		override fun at(x: Int, y: Int, z: Int): RandomSource = base.at((x - minX).mod(period) + minX, y, (z - minZ).mod(periodZ) + minZ)
		override fun fromHashOf(name: String): RandomSource = base.fromHashOf(name)
		override fun fromSeed(seed: Long): RandomSource = base.fromSeed(seed)
		override fun parityConfigString(builder: StringBuilder) = base.parityConfigString(builder)
	}

	/**
	 * A climate noise with its planet's latitudes in it: the square's north-south (z) across, from the north pole at its
	 * north edge to the south pole at its south one (as its globe has it): its noise kept in part ([keep]), and its
	 * latitude's share added ([of]): temperature hot at the equator and cold at the poles; humidity wet in the tropics and
	 * between the mid latitudes and the poles, dry where the subtropics' and the poles' air comes down. Both the same at
	 * either pole, so the north and south edges still meet seamlessly.
	 */
	private class Latitude(val keep: Double, val of: (Double) -> Double) {
		fun at(value: Double, latitude: Double): Double = keep * value + of(latitude)

		companion object {
			/**
			 * What a planet's [Shape.warmth] adds to its temperature: a warm one's poles most (at the warmest, too warm for
			 * snow but here and there), its equator hardly (hotter, it'd be all desert); a cold one everywhere alike (at the
			 * coldest, snowy from 35°, only its tropics mild).
			 */
			fun warmed(shape: Shape, latitude: Double): Double {
				if (shape.warmth <= 0.0) return 0.5 * shape.warmth
				val s = sin(latitude)
				return shape.warmth * (0.05 + 0.5 * s * s)
			}

			/**
			 * Two fifths of the noise, and by latitude: warm at the equator (0.45: vanilla's warm biomes, jungles where
			 * it's wet), hottest in a belt round 25° (near 0.6: vanilla's hottest, all desert, where it's dry too), cool
			 * at 45° and cold from 60° (below −0.45: vanilla's snowy biomes) to the poles (−0.75).
			 */
			val TEMPERATURE = Latitude(0.4) { latitude ->
				val belt = (abs(latitude) - SUBTROPICS) / (PI / 18)
				0.45 - 1.2 * sin(latitude).let { s -> s * s } + 0.35 * exp(-belt * belt)
			}

			/** Where the subtropics' hot, dry belt is: 25° from the equator. */
			private const val SUBTROPICS = 25.0 * PI / 180

			/** Most of the noise, and ±0.35 by latitude: wet at the equator and 60°, dry at 30° and the poles. */
			val HUMIDITY = Latitude(0.65) { 0.35 * cos(6 * it) }
		}
	}
}
