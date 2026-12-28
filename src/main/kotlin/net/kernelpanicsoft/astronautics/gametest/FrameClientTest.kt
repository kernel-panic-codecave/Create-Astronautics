package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.SpaceSky
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge
import kotlin.math.sqrt

/**
 * Local frames from aboard (LocalFrames): into one where you are in home's cell (`/astronautics space frame`), the client
 * puts you at the same place in the galaxy as before (its sky the same); then, a platform beside you moving in the frame,
 * the frame recentred on it on the server (at [RECENTRE] blocks, lowered for the test): once settled, the client has you
 * where the server does relative to the platform, and the platform stays put (no drift left by the shift).
 */
@Suppress("unused")
class FrameClientTest {
	@ClientGameTest
	fun ClientGameTestContext.frameFromAboard() {
		if (!ClientTestInput.selected("frameFromAboard")) return
		withTestWorld {
			command("gamemode spectator @a")
			command("execute as @p at @p run astronautics space enter")
			// (Some ticks at a time: making a dimension's levels can hold the client up for over the second a wait for one is given.)
			for (i in 0 until 20) {
				if (computeOnClient { it.level?.dimension()?.let(SpaceDimensions::cellOf) != null }) break
				waitTicks(5)
			}
			for (i in 0 until 120) {
				if (computeOnClient { SpaceSky.ready }) break
				waitTicks(5)
			}
			waitTicks(10)
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			val k = SpaceDimensions.blocksPerLy(galaxy)
			fun ly() = computeOnClient { SpaceDimensions.lyAt(galaxy, it.level!!, it.player!!.position()) }
			val before = ly() ?: error("no place in the cell")
			takeScreenshot("frame_before")
			command("execute as @p at @p run astronautics space frame")
			for (i in 0 until 20) {
				if (computeOnClient { it.level?.dimension()?.let { d -> LocalFrames.clientFrame(d) } != null }) break
				waitTicks(5)
			}
			val inFrame = computeOnClient { it.level!!.dimension() }
			check(LocalFrames.idOf(inFrame) != null) { "not in a frame: ${inFrame.location()}" }
			for (i in 0 until 120) {
				if (computeOnClient { SpaceSky.ready }) break
				waitTicks(5)
			}
			waitTicks(10)
			val after = ly() ?: error("the client doesn't know where the frame is")
			val moved = sqrt((0..2).sumOf { (after[it] - before[it]) * (after[it] - before[it]) }) * k
			CreateAstronautics.LOGGER.info("Frame from aboard: into {}, {} blocks from where it was in the galaxy", inFrame.location(), moved)
			takeScreenshot("frame_after")
			check(moved < 2.0) { "the frame put you $moved blocks from where you were" }

			// (A platform 3 blocks below you; once Sable's placed it, set moving along +x at SHIP_SPEED in the frame.)
			val before2 = LocalFrames.recentreDistance
			fun shipOn(server: MinecraftServer) =
				SubLevelContainer.getContainer(server.getLevel(inFrame)!!)!!.allSubLevels.single { !it.isRemoved } as ServerSubLevel
			try {
				onServer { server ->
					val level = server.getLevel(inFrame)!!
					for (x in -2..2) for (z in -2..2) level.setChunkForced(x, z, true)
					val blocks = ArrayList<BlockPos>()
					for (dx in -1..1) for (dz in -1..1) BlockPos(dx, -3, dz).also { level.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), 3); blocks += it }
					SubLevelAssemblyHelper.assembleBlocks(level, BlockPos(0, -3, 0), blocks, BoundingBox3i(blocks.first(), blocks.last()))
				}
				waitTicks(20)
				val recentres = LocalFrames.recentres
				LocalFrames.recentreDistance = RECENTRE
				onServer { server -> RigidBodyHandle.of(shipOn(server))!!.addLinearAndAngularVelocity(Vector3d(SHIP_SPEED, 0.0, 0.0), Vector3d()) }
				// (Till the server recentres the frame on it: the platform 8 blocks off at 10 blocks/s, under a second.)
				for (i in 0 until 400) {
					if (LocalFrames.recentres > recentres) break
					waitTick()
				}
				check(LocalFrames.recentres > recentres) { "the frame wasn't recentred on the platform" }
				LocalFrames.recentreDistance = before2
				takeScreenshot("frame_recentred")
				// (Settled: you and the platform where the server has you, relative to each other, and the platform still.)
				waitTicks(60)
				// (You were at rest as it flew off, so it leaves you behind at its speed: the server's asked before the client and after, and the client's is between.)
				var shipThen = Vec3.ZERO
				fun offset(): Vec3 {
					var offset = Vec3.ZERO
					onServer { server ->
						shipThen = IPSableBridge.worldAabb(shipOn(server)).center
						offset = server.playerList.players.first().position().subtract(shipThen)
					}
					return offset
				}
				val serverBefore = offset()
				val clientOffset = computeOnClient { mc ->
					val ship = SubLevelContainer.getContainer(mc.level!!)!!.allSubLevels.first { !it.isRemoved }
					mc.player!!.position().subtract(IPSableBridge.worldAabb(ship).center)
				}
				val serverAfter = offset()
				val went = serverAfter.subtract(serverBefore)
				val share = if (went.lengthSqr() > 0.0) (clientOffset.subtract(serverBefore).dot(went) / went.lengthSqr()).coerceIn(0.0, 1.0) else 0.0
				val apart = clientOffset.distanceTo(serverBefore.add(went.scale(share)))
				waitTicks(40)
				var shipLater = Vec3.ZERO
				onServer { server -> shipLater = IPSableBridge.worldAabb(shipOn(server)).center }
				val drift = shipLater.distanceTo(shipThen)
				CreateAstronautics.LOGGER.info("Frame from aboard: after recentring, you relative to the platform {} on the client, {} then {} on the server; the platform drifted {} in 2 s",
					clientOffset, serverBefore, serverAfter, drift)
				check(apart < 1.0) { "the client has you $apart blocks from where the server does, relative to the platform" }
				check(drift < 0.1) { "the platform drifted $drift blocks in 2 s after the recentring" }
			} finally {
				LocalFrames.recentreDistance = before2
			}
			command("execute in minecraft:overworld run tp @a 0 100 0")
			waitTicks(20)
			onServer { server -> LocalFrames.idOf(inFrame)?.let { LocalFrames.remove(server, it) } }
		}
	}

	private companion object {
		const val RECENTRE = 8.0
		const val SHIP_SPEED = 10.0
	}
}
