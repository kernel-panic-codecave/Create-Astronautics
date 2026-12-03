package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.client.pick.BentPick
import net.kernelpanicsoft.astronautics.spacetime.GameFrame
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d

/** Geodesic picking (M9): the crosshair follows the bent light path. */
@Suppress("unused")
class PickGameTest {
	/**
	 * Sight line passing a hole just outside the capture impact parameter (3√3 M): the light bends round it, so a block
	 * on the bent path is picked although the straight line misses it.
	 */
	@GameTest(template = MEDIUM, batch = "relativity_pick", timeoutTicks = 40)
	fun GameTestHelper.pickFollowsBentLight() {
		var tick = 0
		onEachTick {
			if (++tick != 2) return@onEachTick
			val rs = 2.0
			val hole = placeHole(Vec3(12.5, 4.5, 6.5), rs)
			val holeAt = Vec3(hole.x, hole.y, hole.z)
			val eye = holeAt.add(-4.0, 0.0, 5.6) // passes at ≈ 5.6 > 3√3 M ≈ 5.2: bent, not captured
			val zombie = spawnWithNoFreeWill(EntityType.ZOMBIE, relativeVec(eye.subtract(0.0, 1.74, 0.0)))
			zombie.setPos(eye.x, eye.y - zombie.eyeHeight, eye.z)
			zombie.yRot = -90f // looking +x
			zombie.xRot = 0f
			zombie.yHeadRot = -90f
			zombie.yRotO = -90f
			zombie.xRotO = 0f
			val view = zombie.getViewVector(1f)

			// Where the bent ray is after 4 blocks of path (the compiled field's light, from the eye).
			val direction = DoubleArray(3)
			GameFrame.toPhysics(Vector3d(view.x, view.y, view.z), direction)
			val types = net.kernelpanicsoft.astronautics.spacetime.CompiledFieldTypes.all().map { it.second.type }
			val field = net.kernelpanicsoft.astronautics.physics.compile.FieldSet(net.kernelpanicsoft.astronautics.physics.compile.FieldSet.ordered(
				net.kernelpanicsoft.astronautics.spacetime.FieldSourceInstances.inPhysics(listOf(hole.source()), Vector3d(eye.x, eye.y, eye.z)), types),
				net.kernelpanicsoft.astronautics.spacetime.CompiledFieldTypes::of)
			val path = net.kernelpanicsoft.astronautics.physics.integrate.LightPath(field)
				.trace(net.kernelpanicsoft.astronautics.physics.integrate.LightPath.Trace(doubleArrayOf(0.0, 0.0, 0.0), direction, arriving = true), 4.0, maxSegment = 0.05)
			val last = path.point(path.size - 1, DoubleArray(3))
			val end = GameFrame.toGame(last, 0, Vector3d())
			val target = BlockPos.containing(end.x + eye.x, end.y + eye.y, end.z + eye.z)
			val straight = BlockPos.containing(eye.add(view.scale(4.0)))
			assertTrue(target != straight) { "Bent and straight rays end in the same block ($target); bend too weak for the test" }
			level.setBlock(target, Blocks.STONE.defaultBlockState(), 3)

			val vanilla = zombie.pick(5.0, 1f, false)
			assertTrue(!(vanilla is BlockHitResult && vanilla.type == HitResult.Type.BLOCK && vanilla.blockPos == target)) {
				"The straight sight line already hits $target"
			}
			val bent = BentPick.pick(zombie, 5.0, 3.0, 1f)
			assertTrue(bent is BlockHitResult && bent.type == HitResult.Type.BLOCK && bent.blockPos == target) {
				"Bent pick got ${(bent as? BlockHitResult)?.blockPos ?: bent}, expected the block on the bent path, $target (straight path ends at $straight)"
			}
			zombie.discard()
			clearHoles()
			succeed()
		}
	}
}
