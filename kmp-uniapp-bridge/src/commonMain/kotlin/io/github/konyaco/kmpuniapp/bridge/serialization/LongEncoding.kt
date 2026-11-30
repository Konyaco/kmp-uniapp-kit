package io.github.konyaco.kmpuniapp.bridge.serialization

/**
 * Kotlin 64 位 Long 跨越 JS / 小程序 setData 边界时的编码策略。
 */
enum class LongEncodingStrategy {
    /**
     * 默认推荐：全部 Long 统一编码为 JS string。
     * 与 TS 类型 `string` 保持绝对一致，彻底避免 BigInt 导致微信 setData 崩溃与 > 2^53-1 精度丢失。
     */
    ALL_AS_STRING,

    /**
     * 当值落在 JS 安全整数范围（[-2^53+1, 2^53-1]）内时编码为 JS number，超出则降级为 string。
     * 注意：对应 TS 类型需写成 `number | string`。
     */
    SAFE_NUMBER_OR_STRING,
}
