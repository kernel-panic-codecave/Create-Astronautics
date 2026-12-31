package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.world.PlanetSpawn
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.kernelpanicsoft.astronautics.world.Vulkan
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.levelgen.Heightmap
import net.neoforged.fml.ModList

/** In pictures, the nether's surface and that of another star's world made as it is (class Y): hills round a lava sea under the sky, no bedrock ceiling; from near the ground and from high over it. */
@Suppress("unused")
class NetherClientTest {
	@ClientGameTest
	fun ClientGameTestContext.netherWorlds() {
		if (ClientTestInput.selected("netherWorlds")) surfaces("nether", false)
	}

	@ClientGameTest
	fun ClientGameTestContext.netherWorldsPack() {
		if (ClientTestInput.selected("netherWorldsPack") && ModList.get().isLoaded("iris")) surfaces("pack_nether", true)
	}

	private fun ClientGameTestContext.surfaces(prefix: String, pack: Boolean) = withTestWorld(seed = "astronautics", ponderflat = false) {
		command("gamemode spectator @a")
		if (pack) { PackSeen.reload(); waitTicks(60) }
		var other: ServerLevel? = null
		onServer { server ->
			val galaxy = GalaxyWorld.of(server)
			val (star, body) = galaxy.position(galaxy.home, 0.0).let { (x, y, z) -> galaxy.near(x, y, z, 80.0) }.asSequence()
				.flatMap { star -> galaxy.system(star).bodies.filter { it.planetClass == PlanetClass.Y && !it.nether }.map { star.id to it } }.first()
			other = PlanetSurfaces.surface(server, star, body)
		}
		for ((name, found) in listOf<Pair<String, () -> ServerLevel>>("home" to { other!!.server.getLevel(Level.NETHER)!! }, "other_star" to { other!! })) {
			for ((view, up, pitch) in listOf(Triple("ground", 12.0, 8f), Triple("high", 90.0, 30f))) {
				onServer { server ->
					val level = found()
					// (Hills over the lava sea, not too high: the nearest of those looked for all over it.)
					val ground = LodTiles.ground(level); val shape = ground.shape!!
					val looked = (-40..40).flatMap { i -> (-40..40).map { j -> BlockPos((i * shape.half / 42.0).toInt(), 0, (j * shape.halfZ / 42.0).toInt()) } }
						.map { at -> at to ground.sampler.sample(at.x, at.z, intArrayOf(Vulkan.SEA_LEVEL)) }
					CreateAstronautics.LOGGER.info("Nether worlds: {}: {} by {}, ground {} to {}, {} of it dry", name, shape.side, shape.sideZ, looked.minOf { it.second.top }, looked.maxOf { it.second.top }, looked.count { it.second.fluid == null } / looked.size.toDouble())
					val hill = looked.filter { (_, column) -> column.fluid == null && column.top in 150..200 }.minBy { (at, _) -> at.distSqr(BlockPos.ZERO) }.first
					val at = PlanetSpawn.dryNear(level, hill.x, hill.z)
					CreateAstronautics.LOGGER.info("Nether worlds: {} ({}): ground at {}", name, level.dimension().location(), level.getHeight(Heightmap.Types.WORLD_SURFACE, at.x, at.z))
					server.playerList.players.first().teleportTo(level, at.x + 0.5, at.y + up, at.z + 0.5, setOf(), 30f, pitch)
				}
				waitTicks(300)
				if (pack) check(computeOnClient { PackSeen.inUse() }) { "no pack in use" }
				takeScreenshot("${prefix}_${name}_$view")
			}
		}
	}
}
