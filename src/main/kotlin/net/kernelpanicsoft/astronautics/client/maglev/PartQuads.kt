package net.kernelpanicsoft.astronautics.client.maglev

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.block.model.BakedQuad
import net.minecraft.client.renderer.block.model.ItemOverrides
import net.minecraft.client.renderer.block.model.ItemTransforms
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.client.resources.model.Material
import net.minecraft.core.Direction
import net.minecraft.util.RandomSource
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.client.ChunkRenderTypeSet
import net.neoforged.neoforge.client.event.ModelEvent
import net.neoforged.neoforge.client.model.IDynamicBakedModel
import net.neoforged.neoforge.client.model.data.ModelData
import net.neoforged.neoforge.client.model.pipeline.QuadBakingVertexConsumer
import kotlin.math.floor
import kotlin.math.sqrt

/** What a part of the maglev's track or bogey is made of: a 16 x 16 block texture; [glows]: full bright, unshaded. */
enum class PartSkin(texture: String, val glows: Boolean = false) {
	INCONEL("inconel_block"), STEEL("track/steel"), DARK("track/dark"), COPPER("track/copper"), COPPER_ACROSS("track/copper_across"),
	RED("track/red"), BLUE("track/blue"), VIOLET("track/violet", true), TEAL("track/teal", true), ARESITE("track/aresite");

	private val id = CreateAstronautics.id("block/$texture")
	lateinit var sprite: TextureAtlasSprite
		private set

	companion object {
		/** Takes the textures once models are baked. */
		fun load(event: ModelEvent.ModifyBakingResult) {
			for (skin in entries) skin.sprite = event.textureGetter.apply(Material(InventoryMenu.BLOCK_ATLAS, skin.id))
		}
	}
}

/** Quads of convex faces, their textures tiled each block. */
object PartQuads {
	/** A face's corner: where it is (blocks), and its texture coordinates (pixels). */
	class Corner(val x: Double, val y: Double, val z: Double, val u: Double, val v: Double) {
		fun toward(o: Corner, t: Double) = Corner(x + (o.x - x) * t, y + (o.y - y) * t, z + (o.z - z) * t, u + (o.u - u) * t, v + (o.v - v) * t)
	}

	/** A convex [face] (corners in order, either way round) facing along [normal], cut wherever its texture's tile ends. */
	fun face(face: List<Corner>, normal: DoubleArray, skin: PartSkin, out: MutableList<BakedQuad>) {
		if (face.size < 3) return
		tiles(face) { it.u }.flatMap { strip -> tiles(strip) { it.v } }.forEach { fan(it, normal, skin, out) }
	}

	private const val TILE = 16.0

	/** [face] cut into the pieces its tiles along [axis] are. */
	private fun tiles(face: List<Corner>, axis: (Corner) -> Double): List<List<Corner>> {
		val pieces = ArrayList<List<Corner>>()
		var rest = face
		while (rest.size >= 3) {
			val edge = (floor(rest.minOf(axis) / TILE + 1e-4) + 1) * TILE
			if (rest.maxOf(axis) <= edge + 1e-3) break
			pieces += side(rest) { edge - axis(it) }
			rest = side(rest) { axis(it) - edge }
		}
		pieces += rest
		return pieces.filter { it.size >= 3 }
	}

	/** The part of [face] where [keep] isn't negative. */
	private fun side(face: List<Corner>, keep: (Corner) -> Double): List<Corner> {
		val out = ArrayList<Corner>()
		for (i in face.indices) {
			val p = face[i]
			val q = face[(i + 1) % face.size]
			val a = keep(p)
			val b = keep(q)
			if (a >= 0) out += p
			if ((a > 0 && b < 0) || (a < 0 && b > 0)) out += p.toward(q, a / (a - b))
		}
		return out
	}

	/** One tile's face, as a fan of quads (a triangle: its last corner twice). */
	private fun fan(face: List<Corner>, normal: DoubleArray, skin: PartSkin, out: MutableList<BakedQuad>) {
		val baseU = floor(face.sumOf { it.u } / face.size / TILE) * TILE
		val baseV = floor(face.sumOf { it.v } / face.size / TILE) * TILE
		val a = face[0]
		val b = face[1]
		val c = face[2]
		val gx = (b.y - a.y) * (c.z - a.z) - (b.z - a.z) * (c.y - a.y)
		val gy = (b.z - a.z) * (c.x - a.x) - (b.x - a.x) * (c.z - a.z)
		val gz = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
		val corners = if (gx * normal[0] + gy * normal[1] + gz * normal[2] < 0) face.reversed() else face
		val n = sqrt(normal.sumOf { it * it }).takeIf { it > 0 } ?: 1.0
		val nx = (normal[0] / n).toFloat()
		val ny = (normal[1] / n).toFloat()
		val nz = (normal[2] / n).toFloat()
		var k = 1
		while (k + 1 < corners.size) {
			val last = minOf(k + 2, corners.size - 1)
			val baker = QuadBakingVertexConsumer()
			baker.setSprite(skin.sprite)
			baker.setDirection(Direction.getNearest(nx, ny, nz))
			baker.setShade(!skin.glows)
			baker.setHasAmbientOcclusion(false)
			for (p in listOf(corners[0], corners[k], corners[k + 1], corners[last])) {
				baker.addVertex(p.x.toFloat(), p.y.toFloat(), p.z.toFloat())
				baker.setColor(255, 255, 255, 255)
				baker.setUv(skin.sprite.getU(((p.u - baseU) / TILE).toFloat()), skin.sprite.getV(((p.v - baseV) / TILE).toFloat()))
				baker.setNormal(nx, ny, nz)
				if (skin.glows) baker.setLight(LightTexture.FULL_BRIGHT)
			}
			out += baker.bakeQuad()
			k += 2
		}
	}
}

/** A model of given quads, to make a Flywheel model of. */
class QuadsModel(private val quads: List<BakedQuad>) : IDynamicBakedModel {
	override fun getQuads(state: BlockState?, side: Direction?, rand: RandomSource, data: ModelData, renderType: RenderType?): List<BakedQuad> =
		if (side == null) quads else emptyList()
	override fun useAmbientOcclusion() = false
	override fun isGui3d() = false
	override fun usesBlockLight() = true
	override fun isCustomRenderer() = false
	@Deprecated("Deprecated in Java")
	override fun getParticleIcon(): TextureAtlasSprite = PartSkin.STEEL.sprite
	override fun getTransforms(): ItemTransforms = ItemTransforms.NO_TRANSFORMS
	override fun getOverrides(): ItemOverrides = ItemOverrides.EMPTY
	override fun getRenderTypes(state: BlockState, rand: RandomSource, data: ModelData): ChunkRenderTypeSet = ChunkRenderTypeSet.of(RenderType.solid())
}
