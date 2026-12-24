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

/**
 * How the voxel LOD's blocks look, Voxy's way (its design, our own code): each block state drawn once, on the CPU, from
 * its model's own quads and sprites, from each of its six sides at 16 × 16 (looking straight at the block, the nearest
 * thing over each texel kept); from each face's picture, what it is: whether there's anything (none: the face isn't
 * drawn), the bounds of what's there, how far in it's set (slabs, carpets, paths), whether it needs its gaps cut out,
 * whether it's tinted (all, or some: only its grey texels then). Its faces into an atlas (a texture array, a block a
 * 48 × 32 cell, four mips); its data into [table] (a block four ivec4s: its six faces' words, flags, tint); a block
 * tinted by biome its colour a biome in [lut] (from the game's own colour providers, asked of a world of one biome).
 *
 * Fluids are drawn from their still sprite, their top set in as a source block's. Leaves' gaps
 * are cut out near (level 0, fancy: LodMesher.Kind.LEAVES), and darker than they are further off, as what's in them is.
 * A block not drawn yet keeps its map colour (the shader's fallback).
 */
class LodModels(private val workers: ExecutorService) : AutoCloseable {
	/** A block drawn: its faces' pictures (ABGR, null where there's nothing), words, flags, tint. */
	private class Baked(val id: Int, val faces: Array<IntArray?>, val words: IntArray, val flags: Int, val tint: Int, val tintedByBiome: Boolean,
		val state: BlockState, val tintIndex: Int)

	val table = GpuTable(16, GL30.GL_RGBA32I)
	val lut = GpuTable(1, GL11.GL_RGBA8)
	var atlas = 0
		private set
	private var layers = 0
	private val pictures = HashMap<Int, Array<IntArray?>>()
	private val asked = ConcurrentHashMap.newKeySet<Int>()
	private val baked = ConcurrentLinkedQueue<Baked>()
	/** Blocks tinted by biome: their table's start, how many biomes it's filled for. */
	private val tintedByBiome = HashMap<Int, IntArray>()
	private var lutUsed = 0

	/**
	 * [block]'s colour in [biome] if it's tinted by biome (RGB; -1 if it isn't, or that biome's colour isn't known
	 * yet), for blending (any thread: read as it stands).
	 */
	fun tintOf(block: Int, biome: Int): Int {
		val t = table.data
		if (block * 16 + 7 >= t.size || (t[block * 16 + 6] and BIOME_TINT) == 0) return -1
		val at = t[block * 16 + 7] + biome
		val l = lut.data
		if (at !in l.indices || l[at] == 0) return -1
		val c = l[at]
		// (Its table's ABGR as RGB.)
		return ((c and 0xFF) shl 16) or (c and 0xFF00) or ((c shr 16) and 0xFF)
	}

	/** How many blocks are drawn (for tests). */
	var count = 0
		private set

	/**
	 * Those of [states] (by id, 1 up to [blocks]) not drawn yet asked to be (off the thread); those drawn since onto
	 * the GPU; tinted blocks' colours filled for every biome [biomeName] names (0 up to [biomes]).
	 */
	fun update(blocks: Int, states: (Int) -> BlockState, biomes: Int, biomeName: (Int) -> String?) {
		for (id in 1 until blocks) if (asked.add(id)) { val s = states(id); workers.execute { bake(id, s)?.let { baked += it } } }
		var n = 0
		while (n++ < BAKED_A_FRAME) {
			val b = baked.poll() ?: break
			place(b, biomes, biomeName)
		}
		for ((id, entry) in tintedByBiome) if (entry[1] < biomes) fill(id, entry, biomes, biomeName)
		table.flush(); lut.flush()
	}

	/** [b] onto the GPU: its pictures into the atlas, its data into the table. */
	private fun place(b: Baked, biomes: Int, biomeName: (Int) -> String?) {
		val id = b.id
		pictures[id] = b.faces
		if (id / PER_LAYER >= layers) grow(id / PER_LAYER + 1) else upload(id, b.faces)
		for (f in 0 until 6) table[id, f] = b.words[f]
		var flags = b.flags or BAKED
		if (b.tintedByBiome) {
			val entry = intArrayOf(lutUsed, 0)
			lutUsed += 512
			tintedByBiome[id] = entry
			table[id, 7] = entry[0]
			flags = flags or BIOME_TINT
			fill(id, entry, biomes, biomeName)
		} else if (b.tint != NO_TINT) {
			table[id, 7] = b.tint
			flags = flags or CONSTANT_TINT
		}
		table[id, 6] = flags
		count++
		if (b.state.block is LeavesBlock || b.state.block is LiquidBlock)
			CreateAstronautics.LOGGER.info("Voxel LOD: {} drawn: faces {}, flags {}, tint {} (by biome {}: {})", b.state, b.words.joinToString { Integer.toHexString(it) },
				flags, Integer.toHexString(b.tint), b.tintedByBiome, tintedByBiome[id]?.let { e -> (0 until minOf(biomes, 8)).joinToString { bi -> "${biomeName(bi)} ${Integer.toHexString(lut[e[0] + bi, 0])}" } })
	}

	/** [id]'s colour in each biome from [entry]'s filled to [biomes] (as a tinted texel's multiplied by). */
	private fun fill(id: Int, entry: IntArray, biomes: Int, biomeName: (Int) -> String?) {
		val state = statesById[id] ?: return
		val registry = Minecraft.getInstance().level?.registryAccess()?.registryOrThrow(Registries.BIOME) ?: return
		for (biome in entry[1] until minOf(biomes, 512)) {
			val holder = biomeName(biome)?.let { registry.getHolder(ResourceKey.create(Registries.BIOME, ResourceLocation.parse(it))).orElse(null) }
			val c = if (holder == null) -1 else colourIn(state, holder, tintIndexes[id] ?: 0)
			lut[entry[0] + biome, 0] = abgr(c)
		}
		entry[1] = minOf(biomes, 512)
	}

	private val statesById = ConcurrentHashMap<Int, BlockState>()
	private val tintIndexes = ConcurrentHashMap<Int, Int>()

	/** [state] drawn from its six sides (off the thread); null if it can't be. */
	private fun bake(id: Int, state: BlockState): Baked? = runCatching {
		statesById[id] = state
		val translucent = ItemBlockRenderTypes.getChunkRenderType(state) == RenderType.translucent() ||
			(state.block is LiquidBlock && ItemBlockRenderTypes.getRenderLayer(state.fluidState) == RenderType.translucent())
		val solidLayer = ItemBlockRenderTypes.getChunkRenderType(state) == RenderType.solid() || state.block is LeavesBlock
		val leaves = state.block is LeavesBlock
		val faces = arrayOfNulls<IntArray>(6)
		val words = IntArray(6) { -1 }
		var tintIndex = -1
		var unshaded = false
		val pictures = Array(6) { Picture() }
		if (state.block is LiquidBlock) {
			val fluid = state.fluidState
			val sprite = Minecraft.getInstance().modelManager.getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(IClientFluidTypeExtensions.of(fluid).stillTexture)
			val top = if (fluid.isSource) 8f / 9f else fluid.ownHeight
			for (f in 0 until 6) pictures[f].fill(sprite, if (f == 1) 1f - top else 0f, tinted = true, translucent)
			tintIndex = 0
		} else {
			val model = Minecraft.getInstance().blockRenderer.getBlockModel(state)
			val random = RandomSource.create(42L)
			val quads = (Direction.entries.map { it as Direction? } + null).flatMap { dir ->
				random.setSeed(42L)
				runCatching { model.getQuads(state, dir, random, ModelData.EMPTY, null) }.getOrDefault(emptyList())
			}
			// (Grass, flowers: their model's faces as bright whichever way they look.)
			unshaded = quads.isNotEmpty() && quads.none { it.isShade }
			for (q in quads) {
				if (q.isTinted && tintIndex < 0) tintIndex = q.tintIndex
				val v = q.vertices
				val step = v.size / 4
				val xs = FloatArray(4) { Float.fromBits(v[it * step]) }
				val ys = FloatArray(4) { Float.fromBits(v[it * step + 1]) }
				val zs = FloatArray(4) { Float.fromBits(v[it * step + 2]) }
				val us = FloatArray(4) { Float.fromBits(v[it * step + 4]) }
				val vs = FloatArray(4) { Float.fromBits(v[it * step + 5]) }
				// (Its normal, from its corners.)
				val ax = xs[1] - xs[0]; val ay = ys[1] - ys[0]; val az = zs[1] - zs[0]
				val bx = xs[2] - xs[0]; val by = ys[2] - ys[0]; val bz = zs[2] - zs[0]
				val nx = ay * bz - az * by; val ny = az * bx - ax * bz; val nz = ax * by - ay * bx
				for (f in 0 until 6) {
					val facing = when (f) { 0 -> -ny; 1 -> ny; 2 -> -nz; 3 -> nz; 4 -> -nx; else -> nx }
					if (facing <= 1e-6f) continue
					pictures[f].draw(f, xs, ys, zs, us, vs, q.sprite, q.isTinted, translucent, leaves)
				}
			}
		}
		for (f in 0 until 6) {
			val p = pictures[f]
			if (p.written == 0) continue
			words[f] = p.word(translucent, solidLayer)
			if (!translucent && words[f] and CUT_OUT == 0) p.close()
			faces[f] = p.colour.copyOf()
		}
		if (tintIndex >= 0) tintIndexes[id] = tintIndex
		// (Its tint: by biome if it differs between two, else one colour, else none.)
		var tint = NO_TINT
		var byBiome = false
		if (tintIndex >= 0) {
			val registry = Minecraft.getInstance().level?.registryAccess()?.registryOrThrow(Registries.BIOME)
			val plains = registry?.getHolder(net.minecraft.world.level.biome.Biomes.PLAINS)?.orElse(null)
			val swamp = registry?.getHolder(net.minecraft.world.level.biome.Biomes.SWAMP)?.orElse(null)
			if (plains != null && swamp != null) {
				val a = colourIn(state, plains, tintIndex)
				val b = colourIn(state, swamp, tintIndex)
				if (a != b) byBiome = true else if (a != -1) tint = abgr(a)
			}
		}
		Baked(id, faces, words, (if (translucent) TRANSLUCENT else 0) or (if (state.block is LiquidBlock) FLUID else 0) or (if (leaves) LEAVES else 0) or
			(if (unshaded) UNSHADED else 0), tint, byBiome, state, tintIndex)
	}.onFailure { CreateAstronautics.LOGGER.debug("Voxel LOD: {} not drawn", state, it) }.getOrNull()

	/** A face's picture as it's drawn: colour (ABGR), depth in from the face, and which texels are tinted. */
	private class Picture {
		companion object {
			/** How bright what's seen in leaves' gaps is, against them. */
			private const val GAPS = 0.55
			private val MEANS = ConcurrentHashMap<ResourceLocation, Int>()
		}

		val colour = IntArray(256)
		val depth = FloatArray(256) { 2f }
		val tinted = BooleanArray(256)
		var written = 0

		/** All of it [sprite], [inset] in (a fluid's). */
		fun fill(sprite: TextureAtlasSprite, inset: Float, tinted: Boolean, translucent: Boolean) {
			val image = (sprite.contents() as SpriteContentsAccessor).`astronautics$image`()
			val w = sprite.contents().width(); val h = sprite.contents().height()
			for (t in 0 until 16) for (s in 0 until 16) {
				val c = image.getPixelRGBA(s * w / 16, (15 - t) * h / 16)
				put(t * 16 + s, if (translucent) c else c or (0xFF shl 24), inset, tinted)
			}
		}

		/** A quad's triangles drawn onto face [f]'s picture, nearer than what's there. */
		fun draw(f: Int, xs: FloatArray, ys: FloatArray, zs: FloatArray, us: FloatArray, vs: FloatArray, sprite: TextureAtlasSprite,
				tinted: Boolean, translucent: Boolean, leaves: Boolean) {
			// (Each corner across the face (s, t in texels: as the mesher's a and b) and in from it.)
			val s = FloatArray(4); val t = FloatArray(4); val d = FloatArray(4)
			for (i in 0 until 4) {
				when (f / 2) {
					0 -> { s[i] = xs[i]; t[i] = zs[i]; d[i] = if (f == 1) 1 - ys[i] else ys[i] }
					1 -> { s[i] = xs[i]; t[i] = ys[i]; d[i] = if (f == 3) 1 - zs[i] else zs[i] }
					else -> { s[i] = zs[i]; t[i] = ys[i]; d[i] = if (f == 5) 1 - xs[i] else xs[i] }
				}
				s[i] *= 16f; t[i] *= 16f
			}
			val image = (sprite.contents() as SpriteContentsAccessor).`astronautics$image`()
			val w = sprite.contents().width(); val h = sprite.contents().height()
			for ((a, b, c) in arrayOf(intArrayOf(0, 1, 2), intArrayOf(0, 2, 3))) {
				val area = (s[b] - s[a]) * (t[c] - t[a]) - (s[c] - s[a]) * (t[b] - t[a])
				if (kotlin.math.abs(area) < 1e-6f) continue
				val x0 = maxOf(0, kotlin.math.floor(minOf(s[a], s[b], s[c])).toInt()); val x1 = minOf(15, kotlin.math.ceil(maxOf(s[a], s[b], s[c])).toInt())
				val y0 = maxOf(0, kotlin.math.floor(minOf(t[a], t[b], t[c])).toInt()); val y1 = minOf(15, kotlin.math.ceil(maxOf(t[a], t[b], t[c])).toInt())
				for (py in y0..y1) for (px in x0..x1) {
					val cx = px + 0.5f; val cy = py + 0.5f
					val wa = ((s[b] - cx) * (t[c] - cy) - (s[c] - cx) * (t[b] - cy)) / area
					val wb = ((s[c] - cx) * (t[a] - cy) - (s[a] - cx) * (t[c] - cy)) / area
					val wc = 1f - wa - wb
					if (wa < -1e-4f || wb < -1e-4f || wc < -1e-4f) continue
					val depthHere = wa * d[a] + wb * d[b] + wc * d[c]
					val i = py * 16 + px
					if (depthHere >= depth[i]) continue
					val u = wa * us[a] + wb * us[b] + wc * us[c]
					val v = wa * vs[a] + wb * vs[b] + wc * vs[c]
					val sx = ((u - sprite.u0) / (sprite.u1 - sprite.u0) * w).toInt().coerceIn(0, w - 1)
					val sy = ((v - sprite.v0) / (sprite.v1 - sprite.v0) * h).toInt().coerceIn(0, h - 1)
					var colour = image.getPixelRGBA(sx, sy)
					val alpha = colour ushr 24
					// (Leaves' clear texels nearly clear, so they can be cut out, and their sprite's mean colour (theirs as they are is black), darker.)
					if (leaves) colour = if (alpha < 26) gapOf(meanOf(sprite)) else colour or (0xFF shl 24)
					else if (!translucent && alpha < 26) continue
					put(i, colour, depthHere, tinted)
				}
			}
		}

		/** What's seen in the gaps of leaves of colour [c] (ABGR), all but clear. */
		private fun gapOf(c: Int): Int {
			fun part(shift: Int) = (((c ushr shift) and 0xFF) * GAPS).toInt() shl shift
			return (1 shl 24) or part(16) or part(8) or part(0)
		}

		/** [sprite]'s mean colour over its texels that aren't clear (opaque ABGR). */
		private fun meanOf(sprite: TextureAtlasSprite): Int = MEANS.computeIfAbsent(sprite.contents().name()) {
			val image = (sprite.contents() as SpriteContentsAccessor).`astronautics$image`()
			var r = 0L; var g = 0L; var b = 0L; var n = 0
			for (y in 0 until sprite.contents().height()) for (x in 0 until sprite.contents().width()) {
				val c = image.getPixelRGBA(x, y)
				if ((c ushr 24) < 26) continue
				r += c and 0xFF; g += (c shr 8) and 0xFF; b += (c shr 16) and 0xFF; n++
			}
			if (n == 0) 0xFF000000.toInt() else (0xFF shl 24) or ((b / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (r / n).toInt()
		}

		/** The few texels of it with nothing in them, where they aren't cut out, its others' mean colour (they'd be black). */
		fun close() {
			if (written == 0 || written == 256) return
			var r = 0; var g = 0; var b = 0
			var some = false
			for (i in 0 until 256) if (depth[i] <= 1.5f) { val c = colour[i]; r += c and 0xFF; g += (c shr 8) and 0xFF; b += (c shr 16) and 0xFF; some = some || tinted[i] }
			val mean = (0xFF shl 24) or ((b / written) shl 16) or ((g / written) shl 8) or (r / written)
			for (i in 0 until 256) if (depth[i] > 1.5f) { colour[i] = mean; tinted[i] = some }
		}

		private fun put(i: Int, c: Int, d: Float, t: Boolean) {
			if (depth[i] > 1.5f) written++
			colour[i] = c; depth[i] = d; tinted[i] = t
		}

		/**
		 * The face's word: its bounds (u then v, 4 bits each, least and most), how far it's set in (64ths of a block,
		 * 6 bits: 63 a whole block), whether its gaps are cut out (and whether they are where it's merged), its tint
		 * (0 none, 1 some, 2 all).
		 */
		fun word(translucent: Boolean, solidLayer: Boolean): Int {
			var minU = 15; var maxU = 0; var minV = 15; var maxV = 0
			var depthSum = 0f; var depthMin = 2f; var tintedCount = 0
			for (i in 0 until 256) {
				if (depth[i] > 1.5f) continue
				val u = i % 16; val v = i / 16
				minU = minOf(minU, u); maxU = maxOf(maxU, u); minV = minOf(minV, v); maxV = maxOf(maxV, v)
				depthSum += depth[i]; depthMin = minOf(depthMin, depth[i])
				if (tinted[i]) tintedCount++
			}
			val inset = if (solidLayer) depthSum / written else depthMin
			val sixtyFourths = minOf(63, (inset * 64f).toInt())
			val area = (maxU - minU + 1) * (maxV - minV + 1)
			val full = minU == 0 && maxU == 15 && minV == 0 && maxV == 15
			val cutout = !translucent && (written < 0.9f * area || !solidLayer)
			val cutoutMerged = !translucent && !full
			val tint = when (tintedCount) { 0 -> 0; written -> 2; else -> 1 }
			return minU or (maxU shl 4) or (minV shl 8) or (maxV shl 12) or (sixtyFourths shl 16) or
				((if (cutout) 1 else 0) shl 22) or ((if (cutoutMerged) 1 else 0) shl 23) or (tint shl 24)
		}
	}

	/** [state]'s colour (tint [index]) in [biome] (ARGB; -1 none). */
	private fun colourIn(state: BlockState, biome: Holder<Biome>, index: Int): Int {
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

	/** The atlas made again with room for [n] layers, every block's pictures in it. */
	private fun grow(n: Int) {
		if (atlas != 0) GL11.glDeleteTextures(atlas)
		layers = maxOf(n, layers * 2, 1)
		atlas = GL11.glGenTextures()
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, atlas)
		for (l in 0 until MIPS) GL12.glTexImage3D(GL30.GL_TEXTURE_2D_ARRAY, l, GL11.GL_RGBA8, WIDTH shr l, HEIGHT shr l, layers, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null as java.nio.ByteBuffer?)
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL12.GL_TEXTURE_MAX_LEVEL, MIPS - 1)
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST_MIPMAP_LINEAR)
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0)
		for ((id, faces) in pictures) upload(id, faces)
	}

	/** [id]'s pictures into its cell (each face at its axis's column, its side's row), and their mips. */
	private fun upload(id: Int, faces: Array<IntArray?>) {
		val layer = id / PER_LAYER
		val cell = id % PER_LAYER
		val cx = (cell % COLUMNS) * 48; val cy = (cell / COLUMNS) * 32
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, atlas)
		val buffer = MemoryUtil.memAllocInt(256)
		for (f in 0 until 6) {
			var picture = faces[f] ?: continue
			var size = 16
			for (l in 0 until MIPS) {
				buffer.clear(); buffer.put(picture, 0, size * size).flip()
				GL12.glTexSubImage3D(GL30.GL_TEXTURE_2D_ARRAY, l, (cx + (f / 2) * 16) shr l, (cy + (f % 2) * 16) shr l, layer, size, size, 1,
					GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer)
				picture = half(picture, size)
				size /= 2
			}
		}
		MemoryUtil.memFree(buffer)
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0)
	}

	companion object {
		/** Flags in a block's table row: drawn, tinted by biome, of one tint, see-through, a fluid, leaves, as bright on every side. */
		const val BAKED = 1
		const val BIOME_TINT = 2
		const val CONSTANT_TINT = 4
		const val TRANSLUCENT = 8
		const val FLUID = 16
		const val LEAVES = 32
		const val UNSHADED = 64
		/** (In a face's word: its gaps are cut out.) */
		const val CUT_OUT = 1 shl 22
		private const val NO_TINT = 0

		/** The atlas: 64 × 32 cells of 48 × 32 a layer, four mips (16 to 2 texels a face). */
		const val COLUMNS = 64
		const val ROWS = 32
		const val PER_LAYER = COLUMNS * ROWS
		const val WIDTH = COLUMNS * 48
		const val HEIGHT = ROWS * 32
		const val MIPS = 4

		private const val BAKED_A_FRAME = 256

		/** ARGB as the GPU's RGBA8 reads an int: red the lowest byte. */
		fun abgr(c: Int): Int = (c and 0xFF00FF00.toInt()) or ((c and 0xFF) shl 16) or ((c shr 16) and 0xFF)

		/** A picture [size] a side halved: each texel the mean of its four's colours where they're not clear, its alpha theirs. */
		private fun half(p: IntArray, size: Int): IntArray {
			val n = size / 2
			return IntArray(n * n) { i ->
				val x = (i % n) * 2; val y = (i / n) * 2
				var r = 0; var g = 0; var b = 0; var a = 0; var k = 0
				for ((dx, dy) in arrayOf(0 to 0, 1 to 0, 0 to 1, 1 to 1)) {
					val c = p[(y + dy) * size + x + dx]
					val ca = c ushr 24
					a += ca
					if (ca == 0) continue
					r += c and 0xFF; g += (c shr 8) and 0xFF; b += (c shr 16) and 0xFF; k++
				}
				if (k == 0) 0 else ((a / 4) shl 24) or ((b / k) shl 16) or ((g / k) shl 8) or (r / k)
			}
		}
	}

	override fun close() {
		table.close(); lut.close()
		if (atlas != 0) GL11.glDeleteTextures(atlas)
	}
}
