package net.kernelpanicsoft.astronautics.portal

import net.minecraft.nbt.CompoundTag
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.Level
import org.joml.Vector3d
import qouteall.imm_ptl.core.portal.Portal
import java.util.UUID
import net.kernelpanicsoft.astronautics.physics.wormhole.Throat
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.kernelpanicsoft.astronautics.spacetime.WormholeMouth

/**
 * A wormhole mouth as an Immersive Portals portal (spacetime/Wormholes): a sphere ([SpherePortalShape]) round the mouth,
 * the size of its throat, showing what's round the twin; one each way. It carries nothing itself: things go into the
 * throat and out of the twin by the wormhole's own crossing (Throats.cross). Seen from outside while the lens
 * is on, the lens draws its mouth instead (LensCaptures; [isVisible]).
 *
 * It's the wormhole itself, with its twin: the pair share a [wormhole] id, and each carries the throat ([throat] b₀,
 * [tunnel] its length T, [redshift]: physics-core Throat, [throatModel]), saved with it and sent to clients with it
 * (Immersive Portals syncs a portal's saved data). Everything else about wormholes (Wormholes: their field sources,
 * carrying things through, the command) works from these.
 */
class WormholePortal(type: EntityType<*>, level: Level) : Portal(type, level) {
	init {
		portalShape = SpherePortalShape.WORMHOLE
		isTeleportable = true
		isCrossPortalCollisionEnabled = false
		isInteractable = false
	}

	// (A player's frame through it is PlayerOrientation's, any way round: never Immersive Portals' gravity changing,
	// whatever its config's default or what was saved, which wants Gravity API and turns only to the six axes.)
	override fun getTeleportChangesGravity(): Boolean = false

	override fun isTeleportChangesGravity(): Boolean = false

	// (Unscaled, as it is: never Immersive Portals' resizing of what goes through (nor its Pym compat's), whatever was
	// saved.)
	override fun getTeleportChangesScale(): Boolean = false

	override fun isTeleportChangesScale(): Boolean = false

	/** The wormhole it's a mouth of (its twin has the same). */
	var wormhole: UUID = UUID.randomUUID()

	/** Its throat's radius b₀ (blocks). */
	var throat: Double = 1.0

	/** Its throat's tunnel's length T (blocks: proper distance, between the flares). */
	var tunnel: Double = 0.0

	/** Its pull (blocks: as a mass's, and its clocks' slowing). */
	var redshift: Double = 0.0

	/** Which mouth of a natural wormhole's it is (1 A's, 2 B's; 0: none's): what's seen through it is known by it. */
	var side: Int = 0

	/** Whether it's a tear's (galaxy.Rift), not a throat's: the natural one's to the End, at either end. */
	val rift: Boolean get() = side != 0 && (level().dimension() == Level.END || dimensionTo == Level.END)

	/** Its mouth's radius R (blocks): where its throat's flare meets ordinary space, [MOUTH] throats. */
	val mouthRadius: Double get() = MOUTH * throat

	/** Its throat, mouth to mouth. */
	fun throatModel(): Throat = Throat(throat, tunnel, mouthRadius)

	/** It as a field source's mouth: here, its throat and pull, its twin's place (and level, if it's another). */
	fun mouth(): WormholeMouth {
		val there = dimensionTo.takeIf { it != level().dimension() }
		return WormholeMouth(Vector3d(originPos.x, originPos.y, originPos.z), throat, redshift, Vector3d(destPos.x, destPos.y, destPos.z), there)
	}

	/**
	 * Whether Immersive Portals draws it: not while the lens shows it from outside ([drawnByLens], client:
	 * LensCaptures). Then the frame holds what's behind it, which the lens reads for light turned back by the throat. A tear
	 * never is: it's the lens's always.
	 */
	override fun isVisible(): Boolean = super.isVisible() && !(level().isClientSide && (rift || drawnByLens(this))) && !NaturalWormholes.inThroat(level())

	/** Not a natural one's in the End: made again as there's something near it (NaturalWormholes). */
	override fun shouldBeSaved(): Boolean = super.shouldBeSaved() && !(side != 0 && level().dimension() == Level.END)

	override fun addAdditionalSaveData(tag: CompoundTag) {
		super.addAdditionalSaveData(tag)
		tag.put(TAG, CompoundTag().apply {
			putUUID("wormhole", wormhole)
			putDouble("throat", throat)
			putDouble("tunnel", tunnel)
			putDouble("redshift", redshift)
			putInt("side", side)
		})
	}

	override fun readAdditionalSaveData(tag: CompoundTag) {
		super.readAdditionalSaveData(tag)
		val own = tag.getCompound(TAG)
		if (own.hasUUID("wormhole")) wormhole = own.getUUID("wormhole")
		// (Saved before it carried its throat: its sphere's, its size.)
		throat = if (own.contains("throat")) own.getDouble("throat") else width / 2.0
		tunnel = own.getDouble("tunnel")
		redshift = own.getDouble("redshift")
		side = own.getInt("side")
	}

	/** Nothing: things go through by the wormhole's own crossing (Throats.cross), not Immersive Portals' teleport. */
	override fun canTeleportEntity(entity: Entity): Boolean = false

	companion object {
		/** Whether the client's lens is drawing [portal]'s view this frame (set by the client: LensCaptures). */
		@JvmStatic
		var drawnByLens: (WormholePortal) -> Boolean = { false }

		/** A mouth's radius, in its throat's. */
		const val MOUTH = 2.5

		/** Its own part of its saved data. */
		private const val TAG = "astronautics:wormhole"
	}
}
