package io.github.konyaco.kmpuniapp.bridge.http

enum class HttpMethod {
    GET,
    POST,
    PUT,
    PATCH,
    DELETE,
    HEAD,
}

data class HttpRequest(
    val method: HttpMethod,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val timeoutMs: Long = 15_000L,
)

class HttpUploadRequest(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val fieldName: String = "file",
    val fileName: String,
    val bytes: ByteArray,
    val contentType: String,
    val fields: Map<String, String> = emptyMap(),
    val timeoutMs: Long = 120_000L,
)

data class RawHttpResponse(
    val statusCode: Int,
    val bodyText: String,
    val headers: Map<String, String> = emptyMap(),
)

class RawBinaryResponse(
    val statusCode: Int,
    val bytes: ByteArray,
    val headers: Map<String, String> = emptyMap(),
)

/**
 * 极简跨平台 HTTP 传输端口。
 * - 原生端（Android / iOS / Desktop / OHOS）可接入 Ktor（OkHttp / Darwin / Curl）
 * - uni-app（微信小程序 + H5）直接注入 [io.github.konyaco.kmpuniapp.bridge.uni.UniHttpTransport]，零 Ktor JS 体积
 */
interface HttpTransport {
    suspend fun send(request: HttpRequest): RawHttpResponse

    suspend fun upload(request: HttpUploadRequest): RawHttpResponse =
        throw UnsupportedOperationException("Multipart upload is not supported by this HttpTransport")

    suspend fun download(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Long = 120_000L,
        onProgress: (Float) -> Unit = {},
    ): RawBinaryResponse =
        throw UnsupportedOperationException("Binary download is not supported by this HttpTransport")

    fun close() {}
}
