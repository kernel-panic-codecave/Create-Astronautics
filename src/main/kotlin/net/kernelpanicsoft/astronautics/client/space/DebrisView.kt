package net.kernelpanicsoft.astronautics.client.space

import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.RingRocks
import net.kernelpanicsoft.astronautics.space.Debris
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.kernelpanicsoft.astronautics.space.Rails
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.level.Level
import org.joml.Vector3d
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * Rocks round wormholes' mouths, in belts' fields and in giants' rings (space.Debris) that aren't ships now, drawn from voxels (ShipLods)
 * where their rails have them: their blocks from their seed, as they'd be if they were. In a frame a mouth's seen from (through the
 * wormhole) there are no ships, so there they're all drawn.
 */
object DebrisView {
	private data class Key(val by: LocalFrames.Beside, val index: Long)

	/** A rock's middle block's place in its voxels: a small one's all in one section of them. */
	private const val MIDDLE = 16

	/** How far off a rings' rock's drawn, in its radii, and at the most (blocks); and how far you go before they're looked for again. */
	private const val SMALLEST = 250.0
	private const val FARTHEST = 2500.0
	private const val AGAIN = 60.0

	/** How long they're gone by at the most (seconds): their lanes slide past each other. */
	private const val STALE = 5.0

	/** The rings' rocks round where you were ([at], from their giant's middle), at [t]. */
	private class Found(val by: LocalFrames.Rings, val at: Vector3d, val t: Double, val rocks: List<RingRocks.Placed>)

	private var found: Found? = null
	private var finding: CompletableFuture<Found>? = null

	fun init() { ShipLods.sources += ::rocks }

	/** How many rocks were last drawn in [level] (for tests). */
	fun drawn(level: Level): Int = ShipLods.seen(level).keys.count { it is Key }

	private fun rocks(level: ClientLevel, eye: Vector3d): List<ShipLods.Ship> {
		val galaxy = GalaxyWorld.client ?: return emptyList()
		val seen = Debris.client[level.dimension().location().toString()] ?: return emptyList()
		val by = seen.by
		val partial = Minecraft.getInstance().timer.getGameTimeDeltaPartialTick(false)
		val rails: Rails
		val all = if (by is LocalFrames.Rings) {
			val there = Rails.ofRings(galaxy, LocalFrames.clientFrame(level.dimension()) ?: return emptyList(), SpaceClock.seconds(level, partial))?.takeIf { it.first == by }?.second ?: return emptyList()
			rails = there
			ofRings(by, there, eye)
		} else {
			val middle = NaturalWormholes.middle(galaxy, level.dimension())
			val there = Rails.OfField(Debris.of(galaxy, by) ?: return emptyList(), Vector3d(middle.x, middle.y, middle.z), level.gameTime + partial.toDouble())
			rails = there
			there.all
		}
		val hidden = HashSet(seen.away)
		// (Those whose ships are here and ready to be drawn: one or the other, never neither, nor both.)
		for ((index, id) in seen.live) if (ShipLods.itself(level, UUID.fromString(id))) hidden += index
		val about = Vector3d(MIDDLE + 0.5)
		return all.filter { it.rock.index !in hidden }.map { rail ->
			ShipLods.Ship(Key(by, rail.rock.index), by, rail.at(0.0), rail.facing(0.0), about) { each ->
				rail.rock.blocks { x, y, z, material -> each(x + MIDDLE, y + MIDDLE, z + MIDDLE, Debris.block(material, by, rails.icy, rail.rock)) }
			}
		}
	}

	/** Those of [rails], [by]'s, near enough [eye] to be seen, big enough for how far off they are. */
	private fun ofRings(by: LocalFrames.Rings, rails: Rails.OfRings, eye: Vector3d): List<Rails.Rail> {
		finding?.takeIf { it.isDone }?.let { found = it.join(); finding = null }
		val at = rails.out(eye)
		val now = found?.takeIf { it.by == by }
		if (finding == null && (now == null || rails.carried(now.at, now.t).distance(at) > AGAIN || rails.t - now.t !in 0.0..STALE)) {
			finding = CompletableFuture.supplyAsync({ Found(by, at, rails.t, rails.placed(eye, FARTHEST)) }, Util.backgroundExecutor())
		}
		return now?.rocks.orEmpty().map(rails::rail).filter { rail -> rail.at(0.0).distance(eye) < minOf(FARTHEST, SMALLEST * rail.rock.radius) }
	}
}
