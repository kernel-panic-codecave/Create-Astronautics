package net.kernelpanicsoft.astronautics.spacetime

import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Rift
import net.kernelpanicsoft.astronautics.portal.WormholePortal
import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import org.joml.Vector3d
import org.joml.Vector3dc

/** A tear in space ([rift]: its shape and how it stands) with its middle at [center]: what crosses it is at its other end at once (space/Rifts). */
data class RiftSource(val center: Vector3dc, val rift: Rift) {
	companion object {
		/** [portal]'s in [level]; null on a client that's not been told its galaxy yet. */
		fun of(level: Level, portal: WormholePortal): FieldSource<RiftSource>? {
			val galaxy = (if (level is ServerLevel) GalaxyWorld.of(level.server) else GalaxyWorld.client) ?: return null
			return RiftKind.of(RiftSource(Vector3d(portal.originPos.x, portal.originPos.y, portal.originPos.z), galaxy.wormholes.endRift))
		}
	}
}

/** Tears ([RiftSource]): a source to be drawn (the lens's), that bends nothing and pulls nothing. */
object RiftKind : SourceKind<RiftSource> {
	override val name = "rift"
	override fun instances(data: RiftSource, frame: SourceFrame) = emptyList<SourceInstance>()
	override fun strengthAt(data: RiftSource, position: Vector3dc) = 0.0
	override fun centre(data: RiftSource) = data.center
	override fun contains(data: RiftSource, position: Vector3dc) = false
	override fun region(data: RiftSource): AABB = box(data.center, data.rift.reach)
	override fun outline(data: RiftSource) = listOf(SourceOutline.Sphere(data.center, data.rift.reach, 0xb070ff))
}
