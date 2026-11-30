package io.github.konyaco.kmpuniapp.tsschema

import io.github.konyaco.kmpuniapp.bridge.serialization.LongEncodingStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementDescriptors
import java.io.File

data class TsSchemaOptions(
    val longStrategy: LongEncodingStrategy = LongEncodingStrategy.ALL_AS_STRING,
    val discriminatorKey: String = "type",
    val headerComment: String =
        "// AUTO-GENERATED from Kotlin @Serializable SerialDescriptor. DO NOT EDIT.",
)

/**
 * Workaround [WA-002]: PlainJsEncoder 输出 dynamic 丢失 TS 类型；用 SerialDescriptor 替代 KSP 避免绑定 Kotlin 编译器版本 -> docs/WORKAROUNDS.md#wa-002
 *
 * 业务无关的 TypeScript 声明生成器：
 * 调用方通过 [register] 注册需要跨端暴露的顶层 `SerialDescriptor`，
 * 生成器递归收集全部嵌套 DTO / Enum / Sealed 判别联合，与运行时 `PlainJsEncoder` 保持严格 1:1 对齐。
 */
@OptIn(ExperimentalSerializationApi::class)
class TsSchemaEmitter(
    private val options: TsSchemaOptions = TsSchemaOptions(),
) {
    private val declarations = linkedMapOf<String, String>()
    private val visiting = mutableSetOf<String>()

    fun register(descriptor: SerialDescriptor): TsSchemaEmitter {
        emitNamedIfNeeded(descriptor)
        return this
    }

    fun registerAll(descriptors: Iterable<SerialDescriptor>): TsSchemaEmitter {
        descriptors.forEach(::register)
        return this
    }

    fun render(): String = buildString {
        appendLine(options.headerComment)
        appendLine()
        for (decl in declarations.values) {
            appendLine(decl)
            appendLine()
        }
    }

    fun writeTo(outputFile: File) {
        outputFile.parentFile?.mkdirs()
        outputFile.writeText(render())
    }

    private fun simpleName(descriptor: SerialDescriptor): String =
        descriptor.serialName.substringAfterLast('.').removeSuffix("?")

    private fun emitNamedIfNeeded(descriptor: SerialDescriptor): String {
        val name = simpleName(descriptor)
        if (name in declarations || name in visiting) return name

        when (descriptor.kind) {
            SerialKind.ENUM -> {
                val variants = (0 until descriptor.elementsCount)
                    .map { "\"${descriptor.getElementName(it)}\"" }
                    .joinToString(" | ")
                declarations[name] = "export type $name = $variants;"
            }

            is PolymorphicKind.SEALED -> {
                visiting.add(name)
                val subContainer = descriptor.getElementDescriptor(1)
                val unionArms = subContainer.elementDescriptors.map { sub ->
                    val tag = sub.serialName.substringAfterLast('.')
                    val props = buildList {
                        add("readonly ${options.discriminatorKey}: \"$tag\"")
                        for (i in 0 until sub.elementsCount) {
                            val propName = sub.getElementName(i)
                            val propDesc = sub.getElementDescriptor(i)
                            add("readonly $propName: ${tsType(propDesc)}")
                        }
                    }
                    "{ ${props.joinToString("; ")} }"
                }
                visiting.remove(name)
                declarations[name] = "export type $name =\n  | ${unionArms.joinToString("\n  | ")};"
            }

            StructureKind.CLASS, StructureKind.OBJECT -> {
                visiting.add(name)
                val lines = (0 until descriptor.elementsCount).map { i ->
                    val propName = descriptor.getElementName(i)
                    val propDesc = descriptor.getElementDescriptor(i)
                    "  readonly $propName: ${tsType(propDesc)};"
                }
                visiting.remove(name)
                declarations[name] = buildString {
                    appendLine("export interface $name {")
                    for (line in lines) appendLine(line)
                    append("}")
                }
            }

            else -> Unit
        }
        return name
    }

    private fun tsType(descriptor: SerialDescriptor): String {
        val base = when (descriptor.kind) {
            PrimitiveKind.BOOLEAN -> "boolean"
            PrimitiveKind.BYTE,
            PrimitiveKind.SHORT,
            PrimitiveKind.INT,
            PrimitiveKind.FLOAT,
            PrimitiveKind.DOUBLE,
            -> "number"

            PrimitiveKind.LONG -> when (options.longStrategy) {
                LongEncodingStrategy.ALL_AS_STRING -> "string"
                LongEncodingStrategy.SAFE_NUMBER_OR_STRING -> "number | string"
            }

            PrimitiveKind.CHAR,
            PrimitiveKind.STRING,
            -> "string"

            StructureKind.LIST -> {
                val elem = tsType(descriptor.getElementDescriptor(0))
                "readonly ($elem)[]"
            }

            StructureKind.MAP -> {
                val valType = tsType(descriptor.getElementDescriptor(1))
                "Record<string, $valType>"
            }

            SerialKind.ENUM,
            is PolymorphicKind.SEALED,
            StructureKind.CLASS,
            StructureKind.OBJECT,
            -> emitNamedIfNeeded(descriptor)

            else -> "unknown"
        }
        return if (descriptor.isNullable) "$base | null" else base
    }
}
