package net.kernelpanicsoft.astronautics.client.flight

import net.kernelpanicsoft.astronautics.content.warp.WarpCoreBlockEntity
import net.kernelpanicsoft.astronautics.content.warp.WarpDrive
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import kotlin.math.PI
import kotlin.math.exp

/**
 * A warp drive's look, all of it drawn by its core: a lit column through it, and round that, over and under, a ring of coils for each
 * tier it's built of ([WarpDrive]); or the one-block drive. Light runs along the column into the core, faster and brighter
 * the harder it's run; not built, only the core's there, hardly lit. Its meshes are src/main/models/flare/drive_obj.py's: along Y, its front
 * to +Z.
 */
object WarpLook : FlightLook<WarpCoreBlockEntity>() {
	override fun effect(entity: WarpCoreBlockEntity) = WarpEffect(entity)

	/** How many of the column's lit pieces a block's cut in, and how many blocks apart the light running along it is. */
	private const val PIECES = 3
	private const val APART = 3f

	/** What's under the core: what's over it, turned over. */
	private val UNDER = Matrix4f().translate(0.5f, 0.5f, 0.5f).rotateX(PI.toFloat()).translate(-0.5f, -0.5f, -0.5f)

	private fun shining(far: Float, base: Float = 0f): (FlareEffect<*>) -> Vector3f = { e ->
		val power = e.getValue("power")
		Shine.BLUE.at(e.getValue("built") * (0.34f + base + 0.26f * power + (0.2f + 0.3f * power) * Shine.crest(e.getValue("beat") + far / APART)) + 0.12f)
	}

	private fun drive(tiers: Int): List<SolidPart> {
		val out = ArrayList<SolidPart>()
		out += DriveParts.solid("warp_core")
		out += DriveParts.lit("warp_core", "glow", lit = shining(0f, 0.2f))
		if (tiers > 0) out += DriveParts.solid("warp_struts")
		for (side in listOf(Matrix4f(), UNDER)) for (tier in 1..tiers) {
			fun up(by: Float) = Matrix4f(side).translate(0f, tier + by, 0f)
			val here = up(0f)
			out += DriveParts.solid("warp_tier_$tier", here)
			out += DriveParts.lit("warp_tier_$tier", "glow", here, shining(tier.toFloat()))
			for (piece in 0 until PIECES) out += DriveParts.lit("warp_column", "glow", up(piece / PIECES.toFloat()), shining(tier - 0.5f + (piece + 0.5f) / PIECES))
			if (tier == tiers) {
				out += DriveParts.solid("warp_cap", here)
				out += DriveParts.lit("warp_cap", "glow", here, shining(tier + 0.5f))
			}
		}
		return out.filter { it.mesh in FlightMeshes.meshes }
	}

	private fun compact(): List<SolidPart> = (DriveParts.solid("warp_compact") + DriveParts.lit("warp_compact", "glow", lit = shining(0f, 0.15f))).filter { it.mesh in FlightMeshes.meshes }

	override fun parts(entity: WarpCoreBlockEntity): List<SolidPart> = if (entity.compact) compact() else drive(entity.tier)

	override fun key(entity: WarpCoreBlockEntity): Any? = entity.blockState

	override fun reach(entity: WarpCoreBlockEntity): Int = if (entity.tier == 0) 2 else 16

	override fun orient(entity: WarpCoreBlockEntity, matrix: Matrix4f) {
		val up = Direction.get(Direction.AxisDirection.POSITIVE, entity.axis).step()
		val front = entity.blockState.getValue(BlockStateProperties.FACING).step()
		val right = Vector3f(up).cross(front)
		matrix.mul(Matrix4f().setColumn(0, right.x, right.y, right.z).setColumn(1, up.x, up.y, up.z).setColumn(2, front.x, front.y, front.z))
	}

	private fun Matrix4f.setColumn(n: Int, x: Float, y: Float, z: Float): Matrix4f = setColumn(n, Vector4f(x, y, z, 0f))
}

/**
 * A warp drive's values: `built` (0..1: whether it's built, lit up as it's finished), `power` (0..1: how hard it's run, of warp 10),
 * and `beat` (0..1 over and over, faster with that): the light running along its column.
 */
class WarpEffect(entity: WarpCoreBlockEntity) : FlareEffect<WarpCoreBlockEntity>(entity) {
	private var built = 0f
	private var power = 0f
	private var beat = 0f

	override fun advance(dt: Float, partialTick: Float) {
		built += ((if (entity.formed) 1f else 0f) - built) * (1f - exp(-dt / BUILDS))
		val warp = entity.warp.toFloat()
		power += ((if (warp > 0f) RUNS + (1f - RUNS) * warp / WarpDrive.TOP else 0f) - power) * (1f - exp(-dt / SPOOLS))
		beat = (beat + (IDLE + power * BEATS) * dt) % 1f
	}

	override fun value(name: String): Float = when (name) {
		"built" -> built
		"power" -> power
		"beat" -> beat
		else -> 0f
	}

	private companion object {
		const val BUILDS = 0.5f
		const val SPOOLS = 1.5f

		/** How much of its light a drive has as soon as it's run at all. */
		const val RUNS = 0.35f
		const val IDLE = 0.3f
		const val BEATS = 1.9f
	}
}

/** A warp drive drawn: its look ([WarpLook]); it has no other effects. */
class WarpRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : FlareBlockRenderer<WarpCoreBlockEntity>(WarpLook) {
	override fun template(entity: WarpCoreBlockEntity): ResourceLocation? = null

	override val reach = WarpDrive.TIERS + 1.0
}
