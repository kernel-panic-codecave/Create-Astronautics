package net.kernelpanicsoft.astronautics.client.space

import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.Debris
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.level.Level
import org.joml.Quaterniond
import org.joml.Vector3d
import java.util.UUID

/**
 * Rocks round wormholes' mouths and in belts' fields (space.Debris) that aren't ships now, drawn from voxels (ShipLods) where their rails have them:
 * their blocks from their seed, as they'd be if they were. In a frame a mouth's seen from (through the wormhole) there are no
 * ships, so there they're all drawn.
 */
object DebrisView {
	private data class Key(val mouth: LocalFrames.Beside, val index: Int)

	/** A rock's middle block's place in its voxels: a small one's all in one section of them. */
	private const val MIDDLE = 16

	fun init() { ShipLods.sources += ::rocks }

	/** How many rocks were last drawn in [level] (for tests). */
	fun drawn(level: Level): Int = ShipLods.seen(level).keys.count { it is Key }

	private fun rocks(level: ClientLevel, eye: Vector3d): List<ShipLods.Ship> {
		if (Debris.client.isEmpty()) return emptyList()
		val seen = Debris.client[level.dimension().location().toString()] ?: return emptyList()
		val galaxy = GalaxyWorld.client ?: return emptyList()
		val mouth = seen.by
		val field = Debris.of(galaxy, mouth) ?: return emptyList()
		val middle = NaturalWormholes.middle(galaxy, level.dimension()).let { Vector3d(it.x, it.y, it.z) }
		val hidden = HashSet(seen.away)
		// (Those whose ships are here and ready to be drawn: one or the other, never neither, nor both.)
		for ((index, id) in seen.live) if (ShipLods.itself(level, UUID.fromString(id))) hidden += index
		val ticks = level.gameTime + Minecraft.getInstance().timer.getGameTimeDeltaPartialTick(false).toDouble()
		val turned = Debris.turned(field, ticks)
		val about = Vector3d(MIDDLE + 0.5)
		return field.rocks.filter { it.index !in hidden }.map { rock ->
			ShipLods.Ship(Key(mouth, rock.index), field, turned.transform(Vector3d(rock.at[0], rock.at[1], rock.at[2])).add(middle),
				Quaterniond(turned).mul(Quaterniond(rock.turn[0], rock.turn[1], rock.turn[2], rock.turn[3])), about) { each ->
				rock.blocks { x, y, z, material -> each(x + MIDDLE, y + MIDDLE, z + MIDDLE, Debris.block(material, mouth, field, rock)) }
			}
		}
	}
}
