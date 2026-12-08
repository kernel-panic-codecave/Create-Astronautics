package net.kernelpanicsoft.astronautics.space

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.minecraft.world.level.portal.DimensionTransition
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2

/**
 * `/astronautics space`: into space and round it (until planets lead there): `enter` (home star's cell, just outside its
 * system boundary, facing the star), `where` (the cell you're in, your place in light years, the nearest face), `face` (just inside the nearest
 * face, looking at it: for trying a crossing), `frame` (into a new local frame where you are, in a cell or a system:
 * LocalFrames).
 */
object SpaceCommands {
	/** How far outside home's system boundary `enter` puts you (blocks). */
	private const val OUTSIDE = 32.0

	fun node(): LiteralArgumentBuilder<CommandSourceStack> =
		Commands.literal("space")
			.then(Commands.literal("enter").executes(::enter))
			.then(Commands.literal("where").executes(::where))
			.then(Commands.literal("face").executes(::face))
			.then(Commands.literal("frame").executes(::frame))

	private fun enter(ctx: CommandContext<CommandSourceStack>): Int {
		val player = ctx.source.playerOrException
		val server = ctx.source.server
		val galaxy = GalaxyWorld.of(server)
		val level = SpaceDimensions.level(server, galaxy, galaxy.home.id)
		// (Just outside home's system boundary, facing the star: fly on and you're in the system.)
		val r = SystemDimensions.boundary(galaxy.system(galaxy.home))
		player.changeDimension(DimensionTransition(level, Vec3(r + OUTSIDE, 0.0, 0.0), Vec3.ZERO, 90f, 0f, DimensionTransition.DO_NOTHING))
		ctx.source.sendSuccess({ Component.translatable("commands.create_astronautics.space.entered") }, false)
		return 1
	}

	private fun where(ctx: CommandContext<CommandSourceStack>): Int {
		val level = ctx.source.level
		val id = SpaceDimensions.cellOf(level.dimension())
		if (id == null) {
			ctx.source.sendFailure(Component.translatable("commands.create_astronautics.space.not_in_space"))
			return 0
		}
		val galaxy = GalaxyWorld.of(ctx.source.server)
		val cell = galaxy.spaceCells.cell(id) ?: return 0
		val ly = SpaceDimensions.toLy(galaxy, cell, ctx.source.position)
		val nearest = cell.faces.minOf { f -> abs(f.normal[0] * ly[0] + f.normal[1] * ly[1] + f.normal[2] * ly[2] - f.offset) }
		val what = if (id == StarId.CORE) Component.translatable("commands.create_astronautics.space.core")
			else if (galaxy.spaceCells.isInterstellar(id)) Component.translatable("commands.create_astronautics.space.interstellar")
			else Component.literal(galaxy.fullName(galaxy.star(id)!!))
		ctx.source.sendSuccess({
			Component.translatable("commands.create_astronautics.space.where", what, "%.4f".format(ly[0]), "%.4f".format(ly[1]), "%.4f".format(ly[2]),
				cell.faces.size, "%.4f".format(nearest), "%.0f".format(nearest * SpaceDimensions.blocksPerLy(galaxy)))
		}, false)
		return 1
	}

	private fun face(ctx: CommandContext<CommandSourceStack>): Int {
		val player = ctx.source.playerOrException
		val level = ctx.source.level
		val id = SpaceDimensions.cellOf(level.dimension())
		if (id == null) {
			ctx.source.sendFailure(Component.translatable("commands.create_astronautics.space.not_in_space"))
			return 0
		}
		val galaxy = GalaxyWorld.of(ctx.source.server)
		val cell = galaxy.spaceCells.cell(id) ?: return 0
		val ly = SpaceDimensions.toLy(galaxy, cell, player.position())
		val face = cell.faces.minBy { f -> abs(f.normal[0] * ly[0] + f.normal[1] * ly[1] + f.normal[2] * ly[2] - f.offset) }
		// (Its corners' middle, 100 blocks in, looking out through it.)
		val middle = DoubleArray(3) { k -> face.corners.sumOf { it[k] } / face.corners.size }
		val onFace = SpaceDimensions.toBlocks(galaxy, cell, middle)
		val out = Vec3(face.normal[0], face.normal[1], face.normal[2])
		val at = onFace.subtract(out.scale(100.0))
		player.teleportTo(level, at.x, at.y, at.z, setOf(), yaw(out), pitch(out))
		SpaceDimensions.approach(level, at)
		ctx.source.sendSuccess({ Component.translatable("commands.create_astronautics.space.at_face") }, false)
		return 1
	}

	private fun frame(ctx: CommandContext<CommandSourceStack>): Int {
		val player = ctx.source.playerOrException
		val level = ctx.source.level
		if (SpaceDimensions.cellOf(level.dimension()) == null && SystemDimensions.starOf(level.dimension()) == null) {
			ctx.source.sendFailure(Component.translatable("commands.create_astronautics.space.not_in_space"))
			return 0
		}
		// (Its origin where you are, moving as you are: you at rest at it.)
		val at = player.position()
		val v = player.deltaMovement.scale(20.0)
		val (frame, inside) = LocalFrames.make(ctx.source.server, level.dimension(), doubleArrayOf(at.x, at.y, at.z), doubleArrayOf(v.x, v.y, v.z))
		player.changeDimension(DimensionTransition(inside, Vec3.ZERO, Vec3.ZERO, player.yRot, player.xRot, DimensionTransition.DO_NOTHING))
		ctx.source.sendSuccess({ Component.translatable("commands.create_astronautics.space.framed", frame.id) }, false)
		return 1
	}

	private fun yaw(d: Vec3) = Math.toDegrees(atan2(-d.x, d.z)).toFloat()

	private fun pitch(d: Vec3) = Math.toDegrees(-asin(d.y.coerceIn(-1.0, 1.0))).toFloat()
}
