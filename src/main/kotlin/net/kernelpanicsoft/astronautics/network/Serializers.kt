@file:OptIn(ExperimentalSerializationApi::class)

package net.kernelpanicsoft.astronautics.network

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.DoubleArraySerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.joml.Quaterniond
import org.joml.Vector3d
import java.util.UUID

/** A [UUID] in packets: its text. */
object UuidSerializer : KSerializer<UUID> {
	override val descriptor = PrimitiveSerialDescriptor("create_astronautics.UUID", PrimitiveKind.STRING)
	override fun serialize(encoder: Encoder, value: UUID) = encoder.encodeString(value.toString())
	override fun deserialize(decoder: Decoder): UUID = UUID.fromString(decoder.decodeString())
}

/** A JOML [Vector3d] in packets: x, y, z. */
object Vector3dSerializer : KSerializer<Vector3d> {
	private val parts = DoubleArraySerializer()
	override val descriptor = SerialDescriptor("create_astronautics.Vector3d", parts.descriptor)
	override fun serialize(encoder: Encoder, value: Vector3d) = encoder.encodeSerializableValue(parts, doubleArrayOf(value.x, value.y, value.z))
	override fun deserialize(decoder: Decoder): Vector3d = decoder.decodeSerializableValue(parts).let { Vector3d(it[0], it[1], it[2]) }
}

/** A JOML [Quaterniond] in packets: x, y, z, w. */
object QuaterniondSerializer : KSerializer<Quaterniond> {
	private val parts = DoubleArraySerializer()
	override val descriptor = SerialDescriptor("create_astronautics.Quaterniond", parts.descriptor)
	override fun serialize(encoder: Encoder, value: Quaterniond) = encoder.encodeSerializableValue(parts, doubleArrayOf(value.x, value.y, value.z, value.w))
	override fun deserialize(decoder: Decoder): Quaterniond = decoder.decodeSerializableValue(parts).let { Quaterniond(it[0], it[1], it[2], it[3]) }
}
