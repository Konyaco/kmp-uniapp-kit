package io.github.konyaco.kmpuniapp.bridge.serialization

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.encoding.AbstractEncoder
import kotlinx.serialization.encoding.CompositeEncoder
import kotlinx.serialization.modules.EmptySerializersModule
import kotlinx.serialization.modules.SerializersModule

private const val MAX_JS_SAFE_INTEGER = 9_007_199_254_740_991L
private const val MIN_JS_SAFE_INTEGER = -9_007_199_254_740_991L

/**
 * Workaround [WA-001]: 微信 setData 不支持 BigInt/KtList/类原型链，且 sealed 会丢失 TS 判别联合 -> docs/WORKAROUNDS.md#wa-001
 *
 * 将任意 `@Serializable` Kotlin 对象直接编码为纯净 JavaScript Plain Object（POJO）：
 * - Long → 按 [longStrategy] 编码（默认全部转 `string`，杜绝 BigInt 崩溃与 > 2^53-1 精度丢失）
 * - List / Set → 原生 JS Array（`[]`）
 * - Map → 纯 JS 对象（`{}`）
 * - Enum → 枚举名 `string`
 * - sealed interface / class → 扁平判别联合对象 `{ [discriminatorKey]: "Variant", ... }`
 * - 零原型链、零 Kotlin `$metadata$` 内部属性、零 JSON 字符串往返开销
 */
@OptIn(ExperimentalSerializationApi::class)
fun <T> encodeToPlainJs(
    serializer: SerializationStrategy<T>,
    value: T,
    longStrategy: LongEncodingStrategy = LongEncodingStrategy.ALL_AS_STRING,
    discriminatorKey: String = "type",
    serializersModule: SerializersModule = EmptySerializersModule(),
): dynamic {
    val encoder = PlainJsEncoder(
        longStrategy = longStrategy,
        discriminatorKey = discriminatorKey,
        serializersModule = serializersModule,
    )
    encoder.encodeSerializableValue(serializer, value)
    return encoder.result()
}

@OptIn(ExperimentalSerializationApi::class)
private class PlainJsEncoder(
    private val longStrategy: LongEncodingStrategy,
    private val discriminatorKey: String,
    override val serializersModule: SerializersModule,
) : AbstractEncoder() {

    private sealed class Frame {
        abstract fun put(value: dynamic)
        abstract fun build(): dynamic

        class Root : Frame() {
            var value: dynamic = null
            override fun put(value: dynamic) {
                this.value = value
            }
            override fun build(): dynamic = value
        }

        class Obj(discriminatorKey: String, initialDiscriminator: String? = null) : Frame() {
            val obj: dynamic = js("({})")
            var currentKey: String? = null

            init {
                if (initialDiscriminator != null) {
                    obj[discriminatorKey] = initialDiscriminator
                }
            }

            override fun put(value: dynamic) {
                val key = currentKey ?: error("Object property key missing")
                obj[key] = value
                currentKey = null
            }

            override fun build(): dynamic = obj
        }

        class Arr : Frame() {
            val arr: dynamic = js("([])")
            override fun put(value: dynamic) {
                arr.push(value)
            }
            override fun build(): dynamic = arr
        }

        class MapObj : Frame() {
            val obj: dynamic = js("({})")
            private var expectKey = true
            private var pendingKey: String = ""

            override fun put(value: dynamic) {
                if (expectKey) {
                    pendingKey = value.toString()
                    expectKey = false
                } else {
                    obj[pendingKey] = value
                    expectKey = true
                }
            }

            override fun build(): dynamic = obj
        }

        class Polymorphic : Frame() {
            var discriminator: String? = null
            var payload: dynamic = null

            override fun put(value: dynamic) {
                if (discriminator == null) {
                    discriminator = value.toString()
                } else {
                    payload = value
                }
            }

            override fun build(): dynamic = payload
        }
    }

    private val stack = mutableListOf<Frame>(Frame.Root())

    fun result(): dynamic = stack.first().build()

    private fun current(): Frame = stack.last()

    override fun encodeElement(descriptor: SerialDescriptor, index: Int): Boolean {
        when (val frame = current()) {
            is Frame.Obj -> frame.currentKey = descriptor.getElementName(index)
            else -> Unit
        }
        return true
    }

    override fun beginStructure(descriptor: SerialDescriptor): CompositeEncoder {
        val parent = current()
        val discriminator = if (parent is Frame.Polymorphic) parent.discriminator else null
        val frame = when (descriptor.kind) {
            StructureKind.LIST -> Frame.Arr()
            StructureKind.MAP -> Frame.MapObj()
            is PolymorphicKind -> Frame.Polymorphic()
            else -> Frame.Obj(discriminatorKey = discriminatorKey, initialDiscriminator = discriminator)
        }
        stack.add(frame)
        return this
    }

    override fun endStructure(descriptor: SerialDescriptor) {
        val finished = stack.removeAt(stack.lastIndex)
        current().put(finished.build())
    }

    override fun encodeNull() = current().put(null)
    override fun encodeBoolean(value: Boolean) = current().put(value)
    override fun encodeByte(value: Byte) = current().put(value.toInt())
    override fun encodeShort(value: Short) = current().put(value.toInt())
    override fun encodeInt(value: Int) = current().put(value)
    override fun encodeFloat(value: Float) = current().put(value.toDouble())
    override fun encodeDouble(value: Double) = current().put(value)
    override fun encodeChar(value: Char) = current().put(value.toString())
    override fun encodeString(value: String) = current().put(value)

    override fun encodeLong(value: Long) {
        val encoded: dynamic = when (longStrategy) {
            LongEncodingStrategy.ALL_AS_STRING -> value.toString()
            LongEncodingStrategy.SAFE_NUMBER_OR_STRING ->
                if (value in MIN_JS_SAFE_INTEGER..MAX_JS_SAFE_INTEGER) value.toDouble() else value.toString()
        }
        current().put(encoded)
    }

    override fun encodeEnum(enumDescriptor: SerialDescriptor, index: Int) {
        current().put(enumDescriptor.getElementName(index))
    }
}
