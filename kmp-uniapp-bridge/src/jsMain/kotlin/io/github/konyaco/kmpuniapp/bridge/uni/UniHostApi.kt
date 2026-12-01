@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package io.github.konyaco.kmpuniapp.bridge.uni

import kotlin.js.JsExport

/**
 * uni-app 宿主平台 API 适配器。
 *
 * 在微信小程序中全局 `uni` 包含完整 API；但在 uni-app H5 生产构建中，`@dcloudio/uni-h5`
 * 仅初始化空对象 `window.uni = {}`，并将宿主 TS/Vue 文件中的 `uni.xxx` 调用在编译期静态改写为模块导入。
 * KMP/JS 侧若直接访问全局 `uni`，在 H5 生产包里会拿到空对象。
 * 宿主应显式传入 `{ request, getStorageSync, setStorageSync, removeStorageSync }`，确保 H5 与小程序一致可用。
 */
@JsExport
external interface UniHostApi {
    fun request(options: Any): Any?
    fun getStorageSync(key: String): Any?
    fun setStorageSync(key: String, data: String)
    fun removeStorageSync(key: String)
}
