package net.kernelpanicsoft.relativity.client.lens.look

import net.kernelpanicsoft.relativity.spacetime.FieldSource
import net.kernelpanicsoft.relativity.spacetime.SourceKind
import java.util.concurrent.ConcurrentHashMap
import net.kernelpanicsoft.relativity.spacetime.RelativitySourceKinds

/**
 * How a kind of source ([SourceKind]) looks in the stylized lens: what it adds to a frame's [LensScene] for a source
 * of its [D]. Nothing if it's too far or too faint to see.
 */
fun interface SourceLook<D : Any> {
	fun show(data: D, scene: LensScene)
}

/**
 * Each kind's [SourceLook], registered on the client beside its kind (RelativitySourceKinds): a mod that adds a kind
 * registers its look here. A kind with none isn't drawn by the stylized lens.
 */
object SourceLooks {
	private val looks = ConcurrentHashMap<SourceKind<*>, SourceLook<*>>()

	fun <D : Any> register(kind: SourceKind<D>, look: SourceLook<D>) {
		looks[kind] = look
	}

	/** [source]'s look's part of [scene], if its kind has a look. */
	@Suppress("UNCHECKED_CAST")
	fun <D : Any> show(source: FieldSource<D>, scene: LensScene) {
		(looks[source.kind] as SourceLook<D>?)?.show(source.data, scene)
	}
}
