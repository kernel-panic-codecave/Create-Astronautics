package net.kernelpanicsoft.astronautics.client.space

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.Pose3d
import dev.ryanhcode.sable.companion.math.Pose3dc
import dev.ryanhcode.sable.network.client.SubLevelSnapshotInterpolator
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.minecraft.client.Minecraft
import org.joml.Vector3d

/**
 * A frame's things put elsewhere in it at once (LocalFrames.shift), on the client: a ship's drawn a tick or two behind what the
 * server's told of it, so what's still to be drawn of it, and where it was last drawn, are put where they'd be in the
 * frame as it is now. Without it a ship would be seen to swing across the gap, and its crew's view with it.
 */
object FrameShifts {
	fun init() {
		LocalFrames.onShifted = ::apply
	}

	private fun apply(shift: LocalFrames.Shifted) {
		val level = Minecraft.getInstance().level ?: return
		if (level.dimension().location() != shift.level) return
		val about = Vector3d(shift.about[0], shift.about[1], shift.about[2])
		val to = Vector3d(shift.to[0], shift.to[1], shift.to[2])
		fun put(pose: Pose3d) {
			shift.turn.transform(pose.position().sub(about)).add(to)
			pose.orientation().premul(shift.turn).normalize()
		}
		fun put(pose: Pose3dc): Pose3d = Pose3d(pose).also { put(it) }
		FarShipView.shifted(about, to, shift.turn)
		for (ship in SubLevelContainer.getContainer(level)?.allSubLevels.orEmpty()) {
			if (ship !is ClientSubLevel || ship.isRemoved) continue
			val buffer = ship.interpolator.buffer
			synchronized(buffer) {
				buffer.replaceAll { SubLevelSnapshotInterpolator.Snapshot(it.gameTick, put(it.pose)) }
			}
			(ship.interpolator.interpolatedPose as? Pose3d)?.let { put(it) }
			put(ship.logicalPose())
			put(ship.lastPose() as Pose3d)
			ship.forceUpdateBounds()
		}
	}
}
