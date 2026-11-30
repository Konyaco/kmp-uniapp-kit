@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package io.github.konyaco.kmpuniapp.bridge.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import io.github.konyaco.kmpuniapp.bridge.serialization.LongEncodingStrategy
import io.github.konyaco.kmpuniapp.bridge.serialization.encodeToPlainJs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.serializer
import kotlin.js.JsExport

/**
 * 细粒度状态切片订阅器：
 * 用于大状态页面（如多 Tab + 搜索弹层 + 长列表）拆出独立 `shallowRef`，
 * 仅在所选切片发生结构变化时才编码并通知前端，大幅降低微信小程序 `setData` 负载。
 */
@JsExport
class JsStateSlice<T : Any> internal constructor(
    private val scope: CoroutineScope,
    private val currentProvider: () -> dynamic,
    private val updatesFlow: Flow<T>,
    private val encoder: (T) -> dynamic,
) {
    val initialValue: dynamic
        get() = currentProvider()

    fun subscribe(onChange: (dynamic) -> Unit): () -> Unit {
        val job = scope.launch {
            updatesFlow.collect { next ->
                onChange(encoder(next))
            }
        }
        return { job.cancel() }
    }
}

/**
 * 通用 KMP ViewModel 生命周期与 StateFlow 桥接基类：
 * 1. 将不可变 State 通过 [encodeToPlainJs] 转为纯 JS POJO（无 BigInt、无 KtList、无原型链）
 * 2. 提供 [subscribe] 供 Vue 3 `shallowRef` 订阅整树状态，或通过受保护方法 [select] 暴露细粒度 [JsStateSlice]
 * 3. 提供 [dispose] 触发 `ViewModelStore.clear()`，自动取消 `viewModelScope` 内全部在途协程
 */
@JsExport
open class JsStateBridge<S : Any> @JsExport.Ignore constructor(
    private val vmStore: ViewModelStore,
    private val stateFlow: StateFlow<S>,
    private val serializer: SerializationStrategy<S>,
    private val longStrategy: LongEncodingStrategy = LongEncodingStrategy.ALL_AS_STRING,
    private val discriminatorKey: String = "type",
) {
    @JsExport.Ignore
    protected val bridgeScope: CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val initialState: dynamic
        get() = encodeToPlainJs(
            serializer = serializer,
            value = stateFlow.value,
            longStrategy = longStrategy,
            discriminatorKey = discriminatorKey,
        )

    fun subscribe(onChange: (dynamic) -> Unit): () -> Unit {
        val job = bridgeScope.launch {
            stateFlow.drop(1).collect { next ->
                onChange(
                    encodeToPlainJs(
                        serializer = serializer,
                        value = next,
                        longStrategy = longStrategy,
                        discriminatorKey = discriminatorKey,
                    ),
                )
            }
        }
        return { job.cancel() }
    }

    /**
     * 供子类在 Kotlin 侧声明细粒度切片订阅（显式指定 [sliceSerializer]，用于自定义序列化器场景），
     * 只有所选子对象变化时才重新编码并推送。
     */
    @JsExport.Ignore
    fun <T : Any> select(
        sliceSerializer: SerializationStrategy<T>,
        selector: (S) -> T,
    ): JsStateSlice<T> {
        val encodeSlice: (T) -> dynamic = { slice ->
            encodeToPlainJs(
                serializer = sliceSerializer,
                value = slice,
                longStrategy = longStrategy,
                discriminatorKey = discriminatorKey,
            )
        }
        return JsStateSlice(
            scope = bridgeScope,
            currentProvider = { encodeSlice(selector(stateFlow.value)) },
            updatesFlow = stateFlow.map(selector).distinctUntilChanged().drop(1),
            encoder = encodeSlice,
        )
    }

    /**
     * 供子类在 Kotlin 侧声明细粒度切片订阅的 reified 便捷重载（如 `val searchSlice = select { it.search }`），
     * 由 `kotlinx.serialization` 编译器插件在调用点静态推导序列化器，不导出到 JS。
     */
    @JsExport.Ignore
    inline fun <reified T : Any> select(
        noinline selector: (S) -> T,
    ): JsStateSlice<T> = select(serializer<T>(), selector)

    fun dispose() {
        bridgeScope.cancel()
        vmStore.clear()
    }
}

/** 便捷构造托管单个 ViewModel 的 [ViewModelStore]。 */
fun singleViewModelStore(key: String, viewModel: ViewModel): ViewModelStore =
    ViewModelStore().apply { put(key, viewModel) }
