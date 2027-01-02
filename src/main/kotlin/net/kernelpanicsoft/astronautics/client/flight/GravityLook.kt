package net.kernelpanicsoft.astronautics.client.flight

import com.simibubi.create.AllItems
import com.simibubi.create.content.equipment.goggles.GogglesItem
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer
import net.createmod.catnip.outliner.Outliner
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.gravity.GravityGeneratorBlockEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min

/**
 * A gravity generator's look: a heavy black ball in two rings turned every way about it with its shaft, and the light about its middle and under it up as
 * its field is, by how strong that's set. Its meshes are src/main/models/flare/gravity_obj.py's: along Y, up from its shaft's end.
 */
object GravityLook : FlightLook<GravityGeneratorBlockEntity>() {
	override fun effect(entity: GravityGeneratorBlockEntity) = GravityEffect(entity)

	/** The ball's middle, in its block. */
	private val MIDDLE: Matrix4f = Matrix4f().translate(0.5f, 9.3f / 16f, 0.5f)
	private val BALL = Vector3f(0.34f, 0.31f, 0.33f)

	private val shine: (FlareEffect<*>) -> Vector3f = { e -> Shine.AMBER.at(0.08f + 0.92f * e.getValue("field")) }

	// (Whole turns of the shaft's each: its angle's only known to one.)
	private val outer: (FlareEffect<*>, Matrix4f) -> Unit = { e, m -> m.rotateZ(0.5f).rotateX(e.getValue("turn") + 1.2f) }
	private val inner: (FlareEffect<*>, Matrix4f) -> Unit = { e, m -> outer(e, m); m.rotateZ(0.9f - 2f * e.getValue("turn")) }
	private val ball: (FlareEffect<*>, Matrix4f) -> Unit = { e, m -> m.rotateY(e.getValue("turn")) }

	private fun turned(model: String, by: (FlareEffect<*>, Matrix4f) -> Unit): List<SolidPart> =
		DriveParts.solid(model, MIDDLE).map { SolidPart(it.mesh, it.tint, place = MIDDLE, texture = it.texture, move = by) }

	override fun parts(entity: GravityGeneratorBlockEntity): List<SolidPart> {
		val out = ArrayList<SolidPart>()
		out += DriveParts.solid("gravity_frame", styleable = true)
		out += DriveParts.lit("gravity_frame", "glow", lit = shine)
		for ((part, texture) in SHAFT) out += SolidPart(CreateAstronautics.id("gravity_frame/$part"), Vector3f(1f), texture = texture, move = ball)
		out += turned("gravity_outer", outer)
		out += turned("gravity_inner", inner)
		out += SolidPart(CreateAstronautics.id("gravity_ball/ball"), BALL, place = MIDDLE, texture = ResourceLocation.withDefaultNamespace("block/netherite_block"), move = ball)
		out += DriveParts.lit("gravity_ball", "glow", MIDDLE, shine)
		return out.filter { it.mesh in FlightMeshes.meshes }
	}

	private val SHAFT = listOf(
		"shaft" to ResourceLocation.fromNamespaceAndPath("create", "block/axis"),
		"shaft_end" to ResourceLocation.fromNamespaceAndPath("create", "block/axis_top"),
	)

	override fun key(entity: GravityGeneratorBlockEntity): Any? = entity.blockState

	override fun orient(entity: GravityGeneratorBlockEntity, matrix: Matrix4f) {
		matrix.rotate(entity.up.rotation)
	}
}

/** A gravity generator's values: `turn` (how far round its shaft is, radians) and `field` (0..1: how strong its field is, as it comes up). */
class GravityEffect(entity: GravityGeneratorBlockEntity) : FlareEffect<GravityGeneratorBlockEntity>(entity) {
	private var turn = 0f
	private var field = 0f

	override fun advance(dt: Float, partialTick: Float) {
		turn = KineticBlockEntityRenderer.getAngleForBe(entity, entity.blockPos, entity.up.axis) * entity.up.axisDirection.step
		val now = if (entity.running) LEAST + (1f - LEAST) * min(1f, entity.strength.toFloat()) else 0f
		field += (now - field) * (1f - exp(-dt / EASES))
	}

	override fun value(name: String): Float = when (name) {
		"turn" -> turn % (2f * PI.toFloat())
		"field" -> field
		else -> 0f
	}

	private companion object {
		const val EASES = 0.5f

		/** As bright as it is with any field at all. */
		const val LEAST = 0.45f
	}
}

/** A gravity generator drawn: its look ([GravityLook]); it has no other effects. */
class GravityRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : FlareBlockRenderer<GravityGeneratorBlockEntity>(GravityLook) {
	override fun template(entity: GravityGeneratorBlockEntity): ResourceLocation? = null
}

/** The box a generator's field fills (or would), shown to whoever looks at it with a wrench in hand or goggles on. */
object GravityFieldShown {
	private const val HELD = 0xFFB040
	private const val NOT = 0x8A8A90

	fun tick() {
		val minecraft = Minecraft.getInstance()
		val player = minecraft.player ?: return
		val hit = (minecraft.hitResult as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK } ?: return
		if (!AllItems.WRENCH.isIn(player.mainHandItem) && !GogglesItem.isWearingGoggles(player)) return
		val entity = minecraft.level?.getBlockEntity(hit.blockPos) as? GravityGeneratorBlockEntity ?: return
		Outliner.getInstance().showAABB(this, entity.box()).colored(if (entity.field() != null) HELD else NOT).lineWidth(1f / 16f)
	}
}
