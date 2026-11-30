package io.github.konyaco.kmpuniapp.bridge.storage

/**
 * 跨平台键值存储端口。
 * `putString` / `remove` 返回 Boolean，便于上层（如会话持久化）保证「写入成功才切换内存态」。
 */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String): Boolean
    fun remove(key: String): Boolean
}

class InMemoryKeyValueStore(
    initial: Map<String, String> = emptyMap(),
) : KeyValueStore {
    private val map = initial.toMutableMap()

    override fun getString(key: String): String? = map[key]

    override fun putString(key: String, value: String): Boolean {
        map[key] = value
        return true
    }

    override fun remove(key: String): Boolean {
        map.remove(key)
        return true
    }
}
