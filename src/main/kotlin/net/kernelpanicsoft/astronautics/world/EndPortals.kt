package net.kernelpanicsoft.astronautics.world

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig.EndPortalMode
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import net.kernelpanicsoft.astronautics.physics.galaxy.SeededRandom
import net.kernelpanicsoft.astronautics.physics.galaxy.Star
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.portal.DimensionTransition
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where strongholds' End portals lead (the config's [EndPortalMode]): not to the End, which is reached by the home system's
 * wormhole (galaxy.Wormholes.toTheEnd), but onto a world of some star's, anywhere in the galaxy. Which is by the portal, so
 * those who go in together come out together, and one that's been through is known. One way: there's no portal there. The
 * End's own, home from it, is the game's.
 */
object EndPortals {
	/** How many stars are looked at for one with ground to stand on. */
	private const val TRIES = 200

	/** Each portal's place already found, by its level and corner. */
	private val found = HashMap<Pair<ResourceKey<Level>, BlockPos>, Pair<ServerLevel, BlockPos>>()

	fun init() {
		NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { found.clear() }
	}

	private val mode: EndPortalMode get() = AstronauticsConfig.Server.End.portals

	/** Whether the portal at [pos] in [level] leads where the game has it lead. */
	@JvmStatic
	fun vanilla(level: ServerLevel): Boolean = mode == EndPortalMode.END || level.dimension() == Level.END

	/** Where the portal at [pos] in [level] takes [entity]; null for nowhere. */
	@JvmStatic
	fun destination(level: ServerLevel, entity: Entity, pos: BlockPos): DimensionTransition? {
		if (mode == EndPortalMode.OFF) return null
		val (there, at) = place(level, corner(level, pos)) ?: return null
		return DimensionTransition(there, Vec3.atBottomCenterOf(at), Vec3.ZERO, entity.yRot, entity.xRot) { arrived ->
			if (arrived is ServerPlayer) {
				PlayerOrientation.reset(arrived, there.dimension())
				PlanetSurfaces.bodyOf(level.server, there.dimension())?.let { (star, body) ->
					val galaxy = GalaxyWorld.of(level.server)
					galaxy.star(star)?.let { arrived.displayClientMessage(Component.translatable("message.astronautics.end_portal.arrived", body.name, galaxy.fullName(it)), true) }
				}
			}
		}
	}

	/** An End portal's frame just filled, the portal's middle [middle]: its blocks the game's own (Immersive Portals would open its view of the End), or none. */
	@JvmStatic
	fun completed(level: ServerLevel, middle: Vec3) {
		val state = (if (mode == EndPortalMode.OFF) Blocks.AIR else Blocks.END_PORTAL).defaultBlockState()
		val centre = BlockPos.containing(middle)
		for (x in -1..1) for (z in -1..1) level.setBlock(centre.offset(x, 0, z), state, 2)
	}

	/** The portal's own corner: the same from any of its blocks. */
	private fun corner(level: ServerLevel, pos: BlockPos): BlockPos {
		val at = pos.mutable()
		// (As far as a frame's across, for one laid out wider by hand.)
		fun back(dx: Int, dz: Int) { for (k in 0 until 16) { if (!level.getBlockState(at.offset(dx, 0, dz)).`is`(Blocks.END_PORTAL)) break; at.move(dx, 0, dz) } }
		back(-1, 0)
		back(0, -1)
		return at.immutable()
	}

	private fun place(level: ServerLevel, corner: BlockPos): Pair<ServerLevel, BlockPos>? = found[level.dimension() to corner] ?: run {
		val server = level.server
		val (star, body) = world(server, Hash.of(level.dimension().location().toString().hashCode().toLong(), corner.asLong())) ?: return null
		val there = PlanetSurfaces.surface(server, star.id, body) ?: return null
		val shape = PlanetSurfaces.plan(server, star.id, body)?.shape ?: return null
		val land = PlanetSpawn.onLand(there, BlockPos(shape.centreX, there.seaLevel, shape.centreZ))
		CreateAstronautics.LOGGER.info("End portal at {} in {}: to {}, class {}, of {}", corner.toShortString(), level.dimension().location(), body.name, body.planetClass.letter, StarId.format(star.id))
		(there to PlanetSpawn.dryNear(there, land.x, land.z)).also { found[level.dimension() to corner] = it }
	}

	/** The star [key] picks, anywhere in the galaxy's disk, and a world of it with ground: one that can be lived on, if it has any. */
	fun world(server: MinecraftServer, key: Long): Pair<Star, Body>? {
		val galaxy = GalaxyWorld.of(server)
		val random = SeededRandom(Hash.of(galaxy.seed, 0xE9DL, key))
		repeat(TRIES) {
			val out = galaxy.radius * sqrt(random.nextDouble())
			val way = random.range(0.0, 2.0 * PI)
			val star = galaxy.nearest(out * cos(way), 0.0, out * sin(way)) ?: return@repeat
			if (star.id == StarId.HOME || star.id == StarId.CORE) return@repeat
			val worlds = galaxy.system(star).planets.flatMap { listOf(it) + it.moons }.filter { PlanetSurfaces.plan(server, star.id, it) != null }
			if (worlds.isEmpty()) return@repeat
			return star to worlds.filter { it.planetClass.habitable }.ifEmpty { worlds }.let { it[random.nextInt(it.size)] }
		}
		return null
	}
}
