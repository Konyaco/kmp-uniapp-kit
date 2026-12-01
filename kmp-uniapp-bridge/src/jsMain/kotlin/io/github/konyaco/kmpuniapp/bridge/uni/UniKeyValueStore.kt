package io.github.konyaco.kmpuniapp.bridge.uni

import io.github.konyaco.kmpuniapp.bridge.storage.InMemoryKeyValueStore
import io.github.konyaco.kmpuniapp.bridge.storage.KeyValueStore

/**
 * 基于 `uni.getStorageSync` / `uni.setStorageSync` 的跨端存储（微信小程序 + H5 通用）。
 * 推荐由 uni-app 宿主显式传入 [uniApi]，以兼容 H5 生产包中 `window.uni = {}` 空全局对象；
 * 仅在未传入 [uniApi] 且无全局 `uni` 的纯测试宿主中自动降级为内存存储。
 */
class UniKeyValueStore(
    private val uniApi: UniHostApi? = null,
) : KeyValueStore {
    private val fallback = InMemoryKeyValueStore()

    private fun resolveApi(): dynamic = uniApi ?: resolveGlobalUni()

    override fun getString(key: String): String? {
        val api = resolveApi()
        if (!hasJsFunction(api, "getStorageSync")) {
            return if (uniApi == null && api == null) fallback.getString(key) else null
        }
        return try {
            val raw = api.getStorageSync(key)
            if (raw == null || raw == undefined || raw == "") null else raw.toString()
        } catch (_: Throwable) {
            null
        }
    }

    override fun putString(key: String, value: String): Boolean {
        val api = resolveApi()
        if (!hasJsFunction(api, "setStorageSync")) {
            return if (uniApi == null && api == null) fallback.putString(key, value) else false
        }
        return try {
            api.setStorageSync(key, value)
            true
        } catch (_: Throwable) {
            false
        }
    }

    override fun remove(key: String): Boolean {
        val api = resolveApi()
        if (!hasJsFunction(api, "removeStorageSync")) {
            return if (uniApi == null && api == null) fallback.remove(key) else false
        }
        return try {
            api.removeStorageSync(key)
            true
        } catch (_: Throwable) {
            false
        }
    }
}
