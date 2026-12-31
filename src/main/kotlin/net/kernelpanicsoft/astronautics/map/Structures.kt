package net.kernelpanicsoft.astronautics.map

import kotlinx.serialization.Serializable
import net.kernelpanicsoft.archie.networking.ClientboundPacket
import net.kernelpanicsoft.archie.networking.IPacketContext
import net.kernelpanicsoft.archie.networking.ServerboundPacket
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.Survey
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.Holder
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.levelgen.GenerationStep
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.LegacyRandomSource
import net.minecraft.world.level.levelgen.WorldgenRandom
import net.minecraft.world.level.levelgen.structure.Structure
import net.minecraft.world.level.levelgen.structure.StructureSet
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppingEvent
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.jvm.optionals.getOrNull

/**
 * The structures survey satellites see (docs/space.md: Survey satellites): what stands on a world's ground, not under it nor under water, where its
 * generator would put it, whether its chunk's been made or not. Looked for a [REGION] at a time as a map looks there, on threads of its own, by
 * the generator's own rules up to where each would stand (none of its pieces made). A player's told of those where satellites have seen for them:
 * what each is where it's been seen finely enough ([NAMED]), else only that there's something ([SEEN]).
 */
object Structures {
	/** A region's side: chunks, and blocks. */
	const val CHUNKS = 128
	const val REGION = CHUNKS * 16

	/** The coarsest a place may have been seen ([Survey]) for a structure there to be known for what it is, and to be seen at all. */
	const val NAMED = 7
	const val SEEN = 9

	/** One found: what it is, and where it stands. */
	class Found(val name: String, val x: Int, val y: Int, val z: Int)

	private data class Region(val dimension: String, val x: Int, val z: Int)

	private val found = object : LinkedHashMap<Region, CompletableFuture<List<Found>>>(64, 0.75f, true) {
		override fun removeEldestEntry(eldest: Map.Entry<Region, CompletableFuture<List<Found>>>) = size > KEPT
	}
	private const val KEPT = 4096
	private val THREADS = Executors.newFixedThreadPool(2) { Thread(it, "Astronautics structures from orbit").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

	fun init() { NeoForge.EVENT_BUS.addListener<ServerStoppingEvent> { found.values.forEach { it.cancel(false) }; found.clear() } }

	/** What's in region ([x], [z]) of [level] (the server's thread). */
	fun region(level: ServerLevel, x: Int, z: Int): CompletableFuture<List<Found>> = found.getOrPut(Region(level.dimension().location().toString(), x, z)) {
		if (!level.structureManager().shouldGenerateStructures()) CompletableFuture.completedFuture(emptyList())
		else CompletableFuture.supplyAsync({ look(level, x, z) }, THREADS).exceptionally { CreateAstronautics.LOGGER.warn("Structures from orbit: couldn't look at {}, {} of {}", x, z, level.dimension().location(), it); emptyList() }
	}

	private fun look(level: ServerLevel, rx: Int, rz: Int): List<Found> {
		val state = level.chunkSource.generatorState
		val shape = PlanetGravity.of(level)?.shape?.takeIf { PlanetSurfaces.wraps(level) }
		// (Rings are strongholds': under the ground, and long to work out.)
		val sets = state.possibleStructureSets().map { it.value() }.filter { set -> set.placement() !is ConcentricRingsStructurePlacement && set.structures().any { shows(it.structure()) } }
		val out = ArrayList<Found>()
		for (cz in rz * CHUNKS until (rz + 1) * CHUNKS) for (cx in rx * CHUNKS until (rx + 1) * CHUNKS) {
			if (shape != null && !inside(shape, cx, cz)) continue
			for (set in sets) if (set.placement().isStructureChunk(state, cx, cz)) picked(level, set, ChunkPos(cx, cz))?.let { out += it }
		}
		return out
	}

	/** (One by its edge isn't made: PlanetSurfaces.fits, that it's whole on the map; how big it'd be isn't known here.) */
	private fun inside(shape: PlanetNoise.Shape, cx: Int, cz: Int) =
		cx * 16 >= EDGE - shape.half && cx * 16 + 16 <= shape.half - EDGE && cz * 16 >= EDGE - shape.halfZ && cz * 16 + 16 <= shape.halfZ - EDGE
	private const val EDGE = 96

	/** Whether [structure]'s one that stands on the ground. */
	private fun shows(structure: Holder<Structure>) = structure.value().step() == GenerationStep.Decoration.SURFACE_STRUCTURES

	/** Which of [set]'s the generator puts at [at], as it picks it (ChunkGenerator.createStructures): the first that may be there, tried in an order by their weights. */
	private fun picked(level: ServerLevel, set: StructureSet, at: ChunkPos): Found? {
		val state = level.chunkSource.generatorState
		val generator = level.chunkSource.generator
		val left = set.structures().toMutableList()
		val random = WorldgenRandom(LegacyRandomSource(0L)).also { it.setLargeFeatureSeed(state.levelSeed, at.x, at.z) }
		var weight = left.sumOf { it.weight() }
		while (left.isNotEmpty()) {
			var n = 0
			if (left.size > 1) { var roll = random.nextInt(weight); for (entry in left) { roll -= entry.weight(); if (roll < 0) break; n++ } }
			val entry = left[n]
			val structure = entry.structure().value()
			val stands = structure.findValidGenerationPoint(Structure.GenerationContext(level.registryAccess(), generator, generator.biomeSource, state.randomState(),
				level.server.structureManager, state.levelSeed, at, level, structure.biomes()::contains)).getOrNull()
			if (stands != null) {
				if (!shows(entry.structure())) return null
				val place = stands.position()
				// (Under water, it's not seen.)
				if (generator.getFirstFreeHeight(place.x, place.z, Heightmap.Types.OCEAN_FLOOR_WG, level, state.randomState()) < generator.seaLevel) return null
				return Found(entry.structure().unwrapKey().getOrNull()?.location()?.toString() ?: return null, place.x, place.y, place.z)
			}
			left.removeAt(n)
			weight -= entry.weight()
		}
		return null
	}

	/** To the server: what's been seen in region ([x], [z]) of the ground the player's on? */
	@Serializable
	data class Ask(val x: Int, val z: Int) : ServerboundPacket {
		override fun handleOnServer(context: IPacketContext) {
			val player = context.player as? ServerPlayer ?: return
			val level = player.serverLevel()
			val planet = PlanetGravity.of(level) ?: return
			val shape = planet.shape
			if (!shape.touches(x.toLong() * REGION, z.toLong() * REGION, REGION.toLong())) return
			val key = Satellites.Planet(planet.star, planet.body.path)
			// (Nothing of theirs seen anywhere in it: not looked for.)
			val seen = Satellites.seen(player, key)
			if (seen.isEmpty()) return
			val dimension = level.dimension().location().toString()
			region(level, x, z).thenAccept { all -> player.server.execute {
				if (player.hasDisconnected()) return@execute
				val names = ArrayList<String>(); val out = ArrayList<Int>()
				for (each in all) {
					val u = (each.x + shape.half) / shape.side.toDouble(); val v = (each.z + shape.halfZ) / shape.sideZ.toDouble()
					val how = seen.mapNotNull { it.level(u, v) }.minOrNull() ?: continue
					if (how > SEEN) continue
					out += if (how > NAMED) -1 else names.indexOf(each.name).let { if (it >= 0) it else { names += each.name; names.size - 1 } }
					out += each.x; out += each.y; out += each.z
				}
				AstronauticsNetwork.toPlayer(player, Told(dimension, x, z, names, out))
			} }
		}
	}

	/** To a player: what's been seen in a region: of each its place in [names] (-1: not known what) and its x, y and z. */
	@Serializable
	data class Told(val dimension: String, val x: Int, val z: Int, val names: List<String>, val all: List<Int>) : ClientboundPacket {
		override fun handleOnClient(context: IPacketContext) {
			here[Region(dimension, x, z)] = all.chunked(4).map { (n, x, y, z) -> Found(names.getOrElse(n) { "" }, x, y, z) }
		}
	}

	// --- The client's ---

	private val here = ConcurrentHashMap<Region, List<Found>>()
	private val asked = HashMap<Region, Survey>()

	/** On the client: what's been seen in region ([x], [z]) of the ground of [dimension], the player's level (none's name: it isn't known what it is); asked for once, and again as there's more in [survey]. */
	fun client(dimension: String, x: Int, z: Int, survey: Survey): List<Found> {
		val key = Region(dimension, x, z)
		if (asked[key] !== survey) { asked[key] = survey; AstronauticsNetwork.toServer(Ask(x, z)) }
		return here[key] ?: emptyList()
	}

	/** On the client: how many regions asked for are still to come (tests). */
	val coming: Int get() = asked.keys.count { !here.containsKey(it) }

	/** On the client: forgets it all (a world left). */
	fun forgetClient() { here.clear(); asked.clear() }
}
