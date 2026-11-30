package io.github.konyaco.kmpuniapp.bridge.uni

import io.github.konyaco.kmpuniapp.bridge.http.HttpRequest
import io.github.konyaco.kmpuniapp.bridge.http.HttpTransport
import io.github.konyaco.kmpuniapp.bridge.http.RawHttpResponse
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun resolveGlobalUni(): dynamic = js("typeof uni !== 'undefined' ? uni : null")

/**
 * 基于 `uni.request` 的轻量 HttpTransport。
 * 同时兼容微信小程序与 H5，不依赖浏览器 fetch / XMLHttpRequest / TextDecoder，
 * 且在协程取消（如页面卸载触发 ViewModelStore.clear()）时自动调用 `requestTask.abort()`。
 */
class UniHttpTransport : HttpTransport {
    override suspend fun send(request: HttpRequest): RawHttpResponse =
        suspendCancellableCoroutine { cont ->
            val uniApi = resolveGlobalUni()
            if (uniApi == null) {
                cont.resumeWithException(IllegalStateException("Global `uni` object is not available"))
                return@suspendCancellableCoroutine
            }

            val headersObj: dynamic = js("({})")
            for ((k, v) in request.headers) {
                headersObj[k] = v
            }

            val options: dynamic = js("({})")
            options.url = request.url
            options.method = request.method.name
            options.header = headersObj
            options.dataType = "text"
            options.responseType = "text"
            options.timeout = request.timeoutMs.toInt()
            if (request.body != null) {
                options.data = request.body
            }
            options.success = { res: dynamic ->
                val statusCode = (res.statusCode as? Number)?.toInt() ?: 0
                val rawData = res.data
                val bodyText = when {
                    rawData == null || rawData == undefined -> ""
                    js("typeof rawData === 'string'") as Boolean -> rawData.unsafeCast<String>()
                    else -> JSON.stringify(rawData)
                }
                val respHeaders = mutableMapOf<String, String>()
                val h = res.header
                if (h != null && h != undefined) {
                    val keys = js("Object.keys(h)").unsafeCast<Array<String>>()
                    for (k in keys) {
                        respHeaders[k] = h[k]?.toString().orEmpty()
                    }
                }
                if (cont.isActive) {
                    cont.resume(RawHttpResponse(statusCode = statusCode, bodyText = bodyText, headers = respHeaders))
                }
            }
            options.fail = { err: dynamic ->
                val msg = err?.errMsg?.toString() ?: "uni.request failed"
                if (cont.isActive) {
                    cont.resumeWithException(RuntimeException(msg))
                }
            }

            val task = uniApi.request(options)
            cont.invokeOnCancellation {
                if (task != null && task != undefined && js("typeof task.abort === 'function'") as Boolean) {
                    task.abort()
                }
            }
        }
}
