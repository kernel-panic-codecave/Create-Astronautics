package net.kernelpanicsoft.astronautics.client.lod

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.mixin.client.SpriteContentsAccessor
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.ItemBlockRenderTypes
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Holder
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.RandomSource
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.level.BlockAndTintGetter
import net.minecraft.world.level.ColorResolver
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.lighting.LevelLightEngine
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions
import net.neoforged.neoforge.client.model.data.ModelData
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL30
import org.lwjgl.system.MemoryUtil
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorService

/** Blocks' colours from afar: their pictures' means, tinted by biome as the game tints them. The voxels' (LodModels) and the painted globes' (Globes). */
object BlockColours {
	private val MEANS = ConcurrentHashMap<ResourceLocation, Int>()

	/** [sprite]'s mean colour over its texels that aren't clear (opaque ABGR). */
	fun meanOf(sprite: TextureAtlasSprite): Int = MEANS.computeIfAbsent(sprite.contents().name()) {
		val image = (sprite.contents() as SpriteContentsAccessor).`astronautics$image`()
		var r = 0L; var g = 0L; var b = 0L; var n = 0
		for (y in 0 until sprite.contents().height()) for (x in 0 until sprite.contents().width()) {
			val c = image.getPixelRGBA(x, y)
			if ((c ushr 24) < 26) continue
			r += c and 0xFF; g += (c shr 8) and 0xFF; b += (c shr 16) and 0xFF; n++
		}
		if (n == 0) 0xFF000000.toInt() else (0xFF shl 24) or ((b / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (r / n).toInt()
	}

	/** [state]'s colour (tint [index]) in [biome] (ARGB; -1 none). */
	fun colourIn(state: BlockState, biome: Holder<Biome>, index: Int): Int {
		val world = OneBiome(biome)
		return if (state.block is LiquidBlock) IClientFluidTypeExtensions.of(state.fluidState).getTintColor(state.fluidState, world, BlockPos.ZERO)
		else Minecraft.getInstance().blockColors.getColor(state, world, BlockPos.ZERO, index)
	}

	/** A world of nothing but [biome], for colour providers to ask its colours of. */
	private class OneBiome(private val biome: Holder<Biome>) : BlockAndTintGetter {
		override fun getShade(direction: Direction, shade: Boolean) = 1f
		override fun getLightEngine(): LevelLightEngine = Minecraft.getInstance().level!!.lightEngine
		override fun getBlockTint(pos: BlockPos, resolver: ColorResolver) = resolver.getColor(biome.value(), pos.x.toDouble(), pos.z.toDouble())
		override fun getBlockEntity(pos: BlockPos) = null
		override fun getBlockState(pos: BlockPos): BlockState = Blocks.AIR.defaultBlockState()
		override fun getFluidState(pos: BlockPos): FluidState = Fluids.EMPTY.defaultFluidState()
		override fun getHeight() = 384
		override fun getMinBuildHeight() = -64
	}

	/** What [state] looks like from above in [biome], from too far to see its picture (RGB): the mean of its top's, tinted. */
	fun above(state: BlockState, biome: Holder<Biome>): Int {
		val fluid = state.block is LiquidBlock
		val game = Minecraft.getInstance()
		val quad = if (fluid) null else game.blockRenderer.getBlockModel(state).getQuads(state, Direction.UP, RandomSource.create(0L)).firstOrNull()
		val sprite = if (fluid) game.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(IClientFluidTypeExtensions.of(state.fluidState).stillTexture)
			else quad?.sprite ?: game.blockRenderer.getBlockModel(state).particleIcon
		val mean = meanOf(sprite)
		val tint = if (fluid) colourIn(state, biome, 0) else if (quad?.isTinted == true) colourIn(state, biome, quad.tintIndex) else -1
		fun part(at: Int, of: Int) = (((mean shr at) and 0xFF) * ((tint shr of) and 0xFF) / 255) shl of
		return part(0, 16) or part(8, 8) or part(16, 0)
	}
}
