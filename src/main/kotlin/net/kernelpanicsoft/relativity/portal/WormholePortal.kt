package net.kernelpanicsoft.relativity.portal

import net.minecraft.nbt.CompoundTag
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import qouteall.imm_ptl.core.portal.Portal
import java.util.UUID
import java.util.WeakHashMap
import net.kernelpanicsoft.relativity.physics.wormhole.Throat
import net.kernelpanicsoft.relativity.spacetime.WormholeMouth

/**
 * A wormhole mouth as an Immersive Portals portal (spacetime/Wormholes): a sphere ([SpherePortalShape]) round the mouth,
 * the size of its throat, showing what's round the twin; one each way. It carries players through Immersive Portals' own
 * teleport (seamless, predicted on the client), but judged by the player's centre ([WormholeCrossing.eyeOffset]: Immersive Portals
 * follows eyes, and a centre comes to a stop at the throat, where an eye above it may never get in) and to the
 * wormhole's own exit ([crossing], [WormholeCrossing.exit]): out of the twin's opposite side, going on the same way, so things that go in
 * at different places round the mouth come out at different places and their paths never meet. Anything else is
 * carried to the same exit by the wormhole itself (Wormholes.pass, in its own tick: Immersive Portals' server would take
 * it a tick late, stalled at the throat). Its view keeps Immersive Portals' plain shift (TeleportCrossingMixin and
 * ServerTeleportCrossingMixin swap these in only where a player's carried). It's no wall. Seen from outside while the
 * stylized lens is on, the lens draws its mouth instead (LensCaptures; [isVisible]).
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

	/** The wormhole it's a mouth of (its twin has the same). */
	var wormhole: UUID = UUID.randomUUID()

	/** Its throat's radius b₀ (blocks). */
	var throat: Double = 1.0

	/** Its throat's tunnel's length T (blocks: proper distance, between the flares). */
	var tunnel: Double = 0.0

	/** Its pull (blocks: as a mass's, and its clocks' slowing). */
	var redshift: Double = 0.0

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
	 * Whether Immersive Portals draws it: not while the stylized lens shows it from outside ([drawnByLens], client:
	 * LensCaptures). Then the frame holds what's behind it, which the lens reads for light turned back by the throat.
	 */
	override fun isVisible(): Boolean = super.isVisible() && !(level().isClientSide && drawnByLens(this))

	override fun addAdditionalSaveData(tag: CompoundTag) {
		super.addAdditionalSaveData(tag)
		tag.put(TAG, CompoundTag().apply {
			putUUID("wormhole", wormhole)
			putDouble("throat", throat)
			putDouble("tunnel", tunnel)
			putDouble("redshift", redshift)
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
	}

	/** Where an entity's centre at [centre], just inside this mouth, comes out ([WormholeCrossing.exit]). */
	fun crossingCentre(centre: Vec3): Vec3 = WormholeCrossing.exit(originPos, destPos, width / 2.0, centre)

	/**
	 * Where an eye at [eye], [WormholeCrossing.eyeOffset] above its entity's centre, comes out: carried with the centre ([crossingCentre]),
	 * the entity staying upright.
	 */
	fun crossing(eye: Vec3, eyeOffset: Double): Vec3 = crossingCentre(eye.subtract(0.0, eyeOffset, 0.0)).add(0.0, eyeOffset, 0.0)

	/**
	 * Players only (anything else: Wormholes.pass), and not one that's just come out of a wormhole (it can't be sent
	 * straight back while it's leaving the far mouth).
	 */
	override fun canTeleportEntity(entity: Entity): Boolean {
		if (entity !is Player || !super.canTeleportEntity(entity)) return false
		val arrived = synchronized(arrivals) { arrivals[entity] } ?: return true
		return entity.level().gameTime - arrived > ARRIVAL_TICKS
	}

	/**
	 * Its velocity through ([WormholeCrossing.exitVelocity]; [eye] its eye where it went in). Called on whichever side carries it, as it's
	 * carried: its arrival noted.
	 */
	override fun transformVelocityRelativeToPortal(velocity: Vec3, entity: Entity, eye: Vec3): Vec3 {
		arrived(entity)
		return WormholeCrossing.exitVelocity(originPos, width / 2.0, eye.subtract(0.0, WormholeCrossing.eyeOffset(entity), 0.0), velocity)
	}

	override fun onEntityTeleportedOnServer(entity: Entity) {
		arrived(entity)
		super.onEntityTeleportedOnServer(entity)
	}

	companion object {
		/** Whether the client's lens is drawing [portal]'s view this frame (set by the client: LensCaptures). */
		@JvmStatic
		var drawnByLens: (WormholePortal) -> Boolean = { false }

		/** A mouth's radius, in its throat's. */
		const val MOUTH = 2.5

		/** Its own part of its saved data. */
		private const val TAG = "create_relativity:wormhole"

		/** How long something that's come out of a mouth can't go back in (ticks). */
		private const val ARRIVAL_TICKS = 10L

		/**
		 * When each entity last came out of a wormhole (its level's game time). Client and server entities are different
		 * objects, so each side keeps its own.
		 */
		private val arrivals = WeakHashMap<Entity, Long>()

		private fun arrived(entity: Entity) {
			synchronized(arrivals) { arrivals[entity] = entity.level().gameTime }
		}
	}
}
