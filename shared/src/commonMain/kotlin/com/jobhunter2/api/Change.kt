@file:OptIn(ExperimentalSerializationApi::class)

package com.jobhunter2.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** A field of a request where "absent", `null` and a value mean three different things. */
@Serializable(with = ChangeSerializer::class)
sealed interface Change<out T : Any> {
    /** The field is not in the body: the old value stays. Must be the default value and must never be written. */
    data object Keep : Change<Nothing>

    /** Null removes the old value. */
    data class To<out T : Any>(
        val value: T?,
    ) : Change<T>
}

/** The new value, or [old] when the field was absent. */
fun <T : Any> Change<T>.applyTo(old: T?): T? =
    when (this) {
        Change.Keep -> old
        is Change.To -> value
    }

class ChangeSerializer<T : Any>(
    private val value: KSerializer<T>,
) : KSerializer<Change<T>> {
    // It is nullable, so `null` comes here and is not taken for an absent field.
    override val descriptor = value.nullable.descriptor

    override fun serialize(encoder: Encoder, value: Change<T>) =
        when (value) {
            Change.Keep -> error("An absent field cannot be written: mark it with @EncodeDefault(NEVER)")
            is Change.To -> encoder.encodeNullableSerializableValue(this.value, value.value)
        }

    override fun deserialize(decoder: Decoder): Change<T> = Change.To(decoder.decodeSerializableValue(value.nullable))
}
