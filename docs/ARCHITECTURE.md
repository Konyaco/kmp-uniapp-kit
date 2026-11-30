# 架构与接入说明

本文说明 `kmp-uniapp-kit` 三个模块的职责边界、运行时数据流以及业务仓库的推荐接入方式。所有绕过上游限制的实现细节见 [WORKAROUNDS.md](WORKAROUNDS.md)。

---

## 1. 为什么拆成三件套

```text
Kotlin :shared (业务层) ──► :kmp-uniapp-bridge (KMP 端口与运行时桥接)
Kotlin :sharedJs (薄胶水) ──► :kmp-ts-schema (JVM 构建期生成 .d.ts 与多入口 ESM)
uni-app Vite + Vue 3      ──► @konyaco/uni-kmp (分包拆包插件 + shallowRef Composable)
```

1. **`:kmp-uniapp-bridge`（KMP 运行时库）**：
   - `commonMain` 仅暴露极简端口与工具（`HttpTransport`、`KeyValueStore`、`LongEncodingStrategy`、`CalendarDate`、`generateRequestId`），不引入 Compose Runtime、Ktor Client 或 `kotlinx-datetime`，确保业务 `:shared` 模块在 Android / iOS / OHOS / JS 全平台保持轻量；
   - `jsMain` 提供 `encodeToPlainJs`、`JsStateBridge`、`JsStateSlice`、`UniHttpTransport`、`UniKeyValueStore`。
2. **`:kmp-ts-schema`（JVM 构建期工具）**：
   - 仅在构建期运行，不打入任何端产物；
   - 通过 `TsSchemaEmitter` 遍历 `kotlinx.serialization` 的 `SerialDescriptor` 生成 TypeScript 声明，与 `PlainJsEncoder` 共享同一套序列化契约；
   - 通过 `EsmPackageAssembler` 把 Kotlin/JS `per-file` 产物拼装为带 subpath `exports` 的标准本地 ESM 包。
3. **`@konyaco/uni-kmp`（前端工具包）**：
   - 零外部运行时依赖（仅 peer 依赖 `vue` / `vite`）；
   - `vitePluginUniKmpSplit` 在 Rollup `outputOptions` 阶段把仅被单个分包引用的 KMP 业务模块路由到 `<subPackageRoot>/kmp-vendor.js`，而把 KMP 运行时库留在 `common/vendor.js`，杜绝主包膨胀与循环引用；
   - `useSharedViewModel` / `useSharedSlice` 以 `shallowRef` 订阅不可变 POJO 快照，并在 `onUnmounted` 自动取消订阅与清理 `ViewModelStore`。

---

## 2. 运行时单向数据流

1. 页面挂载：`useSharedViewModel(() => createFeatureVm())` 创建托管在 `ViewModelStore` 中的共享 `ViewModel`，读取 `initialState`（已由 `PlainJsEncoder` 编码为纯 POJO）放入 `shallowRef`。
2. 用户交互：页面调用 `vm.someAction(...)` → Kotlin `viewModelScope` 发起协程 → 业务网络层调用 `HttpTransport`（uni-app 侧即 `UniHttpTransport` → `uni.request`）→ 更新 `MutableStateFlow<S>`。
3. 状态回推：`JsStateBridge`（或细粒度 `JsStateSlice`）收到新不可变 State → `PlainJsEncoder` 一步转为纯 JS POJO → 回调更新 `shallowRef.value` → uni-app 触发微信小程序 `setData`。
4. 页面卸载：`onUnmounted` 触发 `unsubscribe()` 与 `vm.dispose()` → `ViewModelStore.clear()` 取消 `viewModelScope` 内全部在途协程，同时触发 `UniHttpTransport` 的 `requestTask.abort()`。

---

## 3. 大状态页切片订阅指南（`select` + `useSharedSlice`）

对于包含多 Tab、长列表与搜索弹层的页面，推荐在 Kotlin 桥接子类中拆分独立切片，避免输入单个搜索字符触发整页列表重新编码与 `setData`：

```kotlin
@JsExport
class HomeViewModelJs(
    vmStore: ViewModelStore,
    private val vm: HomeViewModel,
) : JsStateBridge<HomeState>(vmStore, vm.state, HomeState.serializer()) {
    val searchSlice = select { it.search }
    val feedSlice = select { it.currentFeed }
}
```

```ts
const { vm } = useSharedViewModel(() => createHomeVm());
const search = useSharedSlice(vm.searchSlice);
const feed = useSharedSlice(vm.feedSlice);
```

---

## 4. 关键 Kotlin/JS 编译参数说明 {#编译参数说明}

| 参数 / 配置 | 所在位置 | 为什么这样配 |
| :--- | :--- | :--- |
| `target = "es2015"` | `js { compilerOptions { ... } }` | 启用原生 ES class 与现代语法，显著减小 Kotlin/JS 产物体积；Kotlin 2.4 的 JS 编译器仅接受 `"es5"` 或 `"es2015"`（传 `"es2020"` 会直接报不支持）。微信开发者工具与 Vite 会统一负责向下兼容转译。 |
| `-Xes-long-as-bigint` | `js { compilerOptions { freeCompilerArgs } }` | 不开此参数时，Kotlin/JS 会用装箱类 `{ low_, high_ }` + 软件 64 位算术函数模拟 `Long`，增大标准库体积且拖慢计算；开启后 Kotlin **内部** `Long` 运算直接编译为原生 JS `BigInt`（iOS JSCore 与 Android V8 微信真机均已实测支持），同时在跨出边界进入 Vue / 微信 `setData` 前由 `PlainJsEncoder`（[WA-001](WORKAROUNDS.md#wa-001)）统一转为 `string`，兼得内部精简高效与外部 `setData` 绝对安全。 |
| `useEsModules()` + `binaries.library()` | `js { ... }` | 输出标准 ES Module 库而非自包含可执行文件，让前端 Vite 5 / Rollup 接管 Tree-Shaking、Terser 压缩与分包切分。 |
| `kotlin.js.ir.output.granularity=per-file` | `gradle.properties` | 按 Kotlin 源文件粒度输出 `.mjs`，是 Rollup 精准 Tree-Shaking 与 `vitePluginUniKmpSplit` 按分包拆出业务代码（[WA-004](WORKAROUNDS.md#wa-004)）的必要前提。 |
| `kotlin.js.yarn=false` + 禁用 `kotlinNpmInstall` | `gradle.properties` / 根 `build.gradle.kts` | 纯 Kotlin/JS 库零外部 npm 依赖时，阻止 Kotlin Gradle 插件联网拉取冗余测试工具链（[WA-003](WORKAROUNDS.md#wa-003)）。 |

