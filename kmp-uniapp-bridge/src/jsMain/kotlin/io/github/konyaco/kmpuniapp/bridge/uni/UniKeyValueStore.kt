package io.github.konyaco.kmpuniapp.bridge.uni

import io.github.konyaco.kmpuniapp.bridge.storage.InMemoryKeyValueStore
import io.github.konyaco.kmpuniapp.bridge.storage.KeyValueStore

/**
 * 基于 `uni.getStorageSync` / `uni.setStorageSync` 的跨端存储（微信小程序 + H5 通用）。
 * 在无全局 `uni` 的测试宿主中自动降级为内存存储。
 */
class UniKeyValueStore : KeyValueStore {
    private val fallback = InMemoryKeyValueStore()

    override fun getString(key: String): String? {
        val uniApi = resolveGlobalUni() ?: return fallback.getString(key)
        return try {
            val raw = uniApi.getStorageSync(key)
            if (raw == null || raw == undefined || raw == "") null else raw.toString()
        } catch (_: Throwable) {
            fallback.getString(key)
        }
    }

    override fun putString(key: String, value: String): Boolean {
        val uniApi = resolveGlobalUni() ?: return fallback.putString(key, value)
        return try {
            uniApi.setStorageSync(key, value)
            true
        } catch (_: Throwable) {
            false
        }
    }

    override fun remove(key: String): Boolean {
        val uniApi = resolveGlobalUni() ?: return fallback.remove(key)
        return try {
            uniApi.removeStorageSync(key)
            true
        } catch (_: Throwable) {
            false
        }
    }
}
