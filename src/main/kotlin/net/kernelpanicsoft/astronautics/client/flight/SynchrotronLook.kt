package net.kernelpanicsoft.astronautics.client.flight

import com.mojang.blaze3d.vertex.PoseStack
import com.simibubi.create.AllPartialModels
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer
import net.createmod.catnip.outliner.Outliner
import net.createmod.catnip.render.CachedBuffers
import net.createmod.catnip.render.SuperByteBuffer
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.synchrotron.Synchrotron
import net.kernelpanicsoft.astronautics.content.synchrotron.SynchrotronCavityBlockEntity
import net.kernelpanicsoft.astronautics.content.synchrotron.SynchrotronChamberBlockEntity
import net.kernelpanicsoft.astronautics.content.synchrotron.SynchrotronMagnetItem
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * A synchrotron's look, all of it drawn by its chamber: that, and round the ring from it a magnet a piece, or a cavity where there's one, the pipe
 * between and a collar with a window midway. Light runs round behind the windows, faster and brighter as the beam comes up; the bead grows in the chamber as it's pressed. Its meshes are
 * src/main/models/flare/synch_obj.py's: about the beam, along Z, the ring's middle to +X.
 */
object SynchrotronLook : FlightLook<SynchrotronChamberBlockEntity>() {
	override fun effect(entity: SynchrotronChamberBlockEntity) = SynchrotronEffect(entity)

	/** How many pieces apart the bunches of light going round are, about. */
	private const val APART = 12

	/** How high the bead's middle is over the foot of its mesh (its pivot). */
	private const val BEAD = 2.1f / 16f

	private fun shining(phase: Float, base: Float = 0f): (FlareEffect<*>) -> Vector3f = { e ->
		val beam = e.getValue("beam")
		Shine.BLUE.at(0.1f + base * beam + 0.35f * beam + 0.55f * beam * Shine.crest(e.getValue("beat") - phase))
	}

	private fun parts(radius: Int, cavities: Int): List<SolidPart> {
		val out = ArrayList<SolidPart>()
		out += DriveParts.solid("synch_chamber")
		out += DriveParts.lit("synch_chamber", "glow", lit = shining(0f, 0.2f))
		val bead = DriveParts.lit("synch_chamber", "bead") { e -> Shine.BLUE.at(0.45f + 0.55f * e.getValue("beam")) }
		out += SolidPart(bead.mesh, bead.tint, texture = bead.texture, glow = true, lit = bead.lit) { e, m -> m.translate(0f, BEAD, 0f).scale(e.getValue("bead")).translate(0f, -BEAD, 0f) }
		if (radius > 0) {
			val pieces = Synchrotron.pieces(radius)
			val waves = (pieces / APART).coerceAtLeast(1)
			val step = 2f * PI.toFloat() / pieces
			/** The chamber's block taken [turns] of a piece round the ring, and [inward] to its middle. */
			fun round(turns: Float, inward: Float = 0f): Matrix4f = Matrix4f().translate(radius + 0.5f, 0f, 0.5f).rotateY(step * turns).translate(inward - radius - 0.5f, 0f, -0.5f)
			val inward = radius * (1f - cos(step / 2f))
			val long = 2f * radius * sin(step / 2f)
			for (piece in 0 until pieces) {
				val phase = waves * piece / pieces.toFloat()
				val quarter = piece / (pieces / 4)
				if (piece > 0) {
					val here = round(piece.toFloat())
					if (piece % (pieces / 4) == 0 && cavities and (1 shl (quarter - 1)) != 0) {
						out += DriveParts.solid("synch_cavity", here)
						out += DriveParts.lit("synch_cavity", "glow", here, shining(phase, 0.25f))
					} else out += DriveParts.solid("synch_magnet", here)
				}
				val between = round(piece + 0.5f, inward)
				out += DriveParts.solid("synch_pipe", Matrix4f(between).translate(0f, 0f, 0.5f).scale(1f, 1f, long).translate(0f, 0f, -0.5f))
				out += DriveParts.solid("synch_joint", between)
				out += DriveParts.lit("synch_joint", "glow", between, shining(phase + 0.5f * waves / pieces))
			}
		}
		return out.filter { it.mesh in FlightMeshes.meshes }
	}

	override fun parts(entity: SynchrotronChamberBlockEntity): List<SolidPart> {
		val now = Triple(FlightMeshes.meshes, entity.radius, entity.fitted)
		kept?.takeIf { it.first.first === now.first && it.first.second == now.second && it.first.third == now.third }?.let { return it.second }
		return parts(entity.radius, entity.fitted).also { kept = now to it }
	}

	/** The last worked out, for its renderer: it asks each frame. */
	private var kept: Pair<Triple<Map<ResourceLocation, SolidMesh>, Int, Int>, List<SolidPart>>? = null

	override fun key(entity: SynchrotronChamberBlockEntity): Any = Triple(entity.radius, entity.fitted, entity.facing)

	override val still = true

	override fun lit(entity: SynchrotronChamberBlockEntity): Collection<BlockPos> = entity.cells() + entity.blockPos

	override fun orient(entity: SynchrotronChamberBlockEntity, matrix: Matrix4f) {
		matrix.rotateY(-(entity.facing.toYRot() + 90f) * PI.toFloat() / 180f)
	}
}

/**
 * A synchrotron's values: `beam` (0..1: how far it's up), `beat` (0..1 over and over, faster with that: the light going round), `bead` (0..1: how
 * big the one being pressed is; whole while there's one to take out).
 */
class SynchrotronEffect(entity: SynchrotronChamberBlockEntity) : FlareEffect<SynchrotronChamberBlockEntity>(entity) {
	private var beam = 0f
	private var beat = 0f
	private var bead = 0f

	override fun advance(dt: Float, partialTick: Float) {
		beam += (entity.beam - beam) * (1f - exp(-dt / EASES))
		beat = (beat + (IDLE + beam * BEATS) * dt) % 1f
		val size = if (!entity.items.getStackInSlot(SynchrotronChamberBlockEntity.BEADS).isEmpty) 1f else entity.progress.let { if (it > 0f) LEAST + (1f - LEAST) * it else 0f }
		bead += (size - bead) * (1f - exp(-dt / EASES))
	}

	override fun value(name: String): Float = when (name) {
		"beam" -> beam
		"beat" -> beat
		"bead" -> bead
		else -> 0f
	}

	private companion object {
		const val EASES = 0.5f
		const val IDLE = 0.1f
		const val BEATS = 2f
		const val LEAST = 0.25f
	}
}

/** A synchrotron drawn, by its chamber: its look ([SynchrotronLook]); it has no other effects. */
class SynchrotronRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : FlareBlockRenderer<SynchrotronChamberBlockEntity>(SynchrotronLook) {
	override fun template(entity: SynchrotronChamberBlockEntity): ResourceLocation? = null

	override fun getRenderBoundingBox(entity: SynchrotronChamberBlockEntity): AABB =
		AABB(entity.blockPos.relative(entity.facing, entity.radius)).inflate(entity.radius + 1.0, 1.0, entity.radius + 1.0)

	override fun getViewDistance(): Int = 2 * Synchrotron.MOST + 128
}

/** A synchrotron's cavity's shaft, where Flywheel isn't drawing it: the rest of it's its ring's. */
class SynchrotronCavityRenderer(context: BlockEntityRendererProvider.Context) : KineticBlockEntityRenderer<SynchrotronCavityBlockEntity>(context) {
	override fun getRenderType(entity: SynchrotronCavityBlockEntity, state: BlockState): RenderType = RenderType.solid()
	override fun getRotatedModel(entity: SynchrotronCavityBlockEntity, state: BlockState): SuperByteBuffer = CachedBuffers.partialFacing(AllPartialModels.SHAFT_HALF, state, Direction.UP)
}

/** Where a synchrotron's ring would be laid, shown to whoever's laying one, and what's against it. */
object SynchrotronLaying {
	private const val FITS = 0x68C5FF
	private const val NOT = 0xEA5C2B

	fun tick() {
		val minecraft = Minecraft.getInstance()
		val player = minecraft.player ?: return
		val level = minecraft.level ?: return
		if (player.mainHandItem.item !== AstronauticsBlocks.SYNCHROTRON_MAGNET.get()) return
		val chamber = SynchrotronMagnetItem.from(player) ?: return
		val hit = (minecraft.hitResult as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK } ?: return
		if (hit.blockPos == chamber) return
		val (towards, radius) = Synchrotron.reach(chamber, SynchrotronMagnetItem.across(level, hit))
		if (radius !in 1..2 * Synchrotron.MOST) return
		val why = Synchrotron.why(level, player, chamber, towards, radius)
		val cells = Synchrotron.cells(chamber, towards, radius.coerceAtMost(Synchrotron.MOST))
		Outliner.getInstance().showCluster(this, cells).colored(if (why == null) FITS else NOT).lineWidth(1f / 16f)
		val blocked = if (why == null) emptyList() else Synchrotron.blocked(level, cells)
		if (blocked.isNotEmpty()) Outliner.getInstance().showCluster("synchrotron_blocked", blocked).colored(NOT).lineWidth(1f / 8f)
		val (magnets, cavities) = Synchrotron.made(player, radius)
		player.displayClientMessage(why ?: Component.translatable("message.astronautics.synchrotron.lays", 2 * radius, magnets, cavities), true)
	}
}
