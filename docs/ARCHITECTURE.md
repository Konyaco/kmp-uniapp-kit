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
| `target = "es2015"` | `js { compilerOptions { ... } }` | 启用原生 ES class 与现代语法，显著减小 Kotlin/JS 产物体积；Kotlin 2.4 的 JS 编译器仅接受 `"es5"` 或 `"es2015"`（传 `"es2020"` 会直接报不支持）。现代微信基础库原生支持 ES2015，**上传时切勿开启 `miniprogram-ci` 的 `es6: true`**（详见第 5 节）。 |
| `-Xes-long-as-bigint` | `js { compilerOptions { freeCompilerArgs } }` | 不开此参数时，Kotlin/JS 会用装箱类 `{ low_, high_ }` + 软件 64 位算术函数模拟 `Long`，增大标准库体积且拖慢计算；开启后 Kotlin **内部** `Long` 运算直接编译为原生 JS `BigInt`（iOS JSCore 与 Android V8 微信真机均已实测支持），同时在跨出边界进入 Vue / 微信 `setData` 前由 `PlainJsEncoder`（[WA-001](WORKAROUNDS.md#wa-001)）统一转为 `string`，兼得内部精简高效与外部 `setData` 绝对安全。 |
| `useEsModules()` + `binaries.library()` | `js { ... }` | 输出标准 ES Module 库而非自包含可执行文件，让前端 Vite 5 / Rollup 接管 Tree-Shaking、Terser 压缩与分包切分。 |
| `kotlin.js.ir.output.granularity=per-file` | `gradle.properties` | 按 Kotlin 源文件粒度输出 `.mjs`，是 Rollup 精准 Tree-Shaking 与 `vitePluginUniKmpSplit` 按分包拆出业务代码（[WA-004](WORKAROUNDS.md#wa-004)）的必要前提。 |
| `kotlin.js.yarn=false` + 禁用 `kotlinNpmInstall` | `gradle.properties` / 根 `build.gradle.kts` | 纯 Kotlin/JS 库零外部 npm 依赖时，阻止 Kotlin Gradle 插件联网拉取冗余测试工具链（[WA-003](WORKAROUNDS.md#wa-003)）。 |

---

## 5. CI 构建与微信小程序上传常见陷阱

1. **微信小程序上传时关闭 `es6: true`，并用 Vite `esbuild` 精准降级 ES2020 语法**
   - `miniprogram-ci`（以及微信开发者工具的「ES6 转 ES5」）开启 `es6: true` 后，会对 `common/vendor.js` 里 Kotlin/JS `target = "es2015"` 生成的大量原生 `class` 做 Babel 降级并注入大量 `_createClass` / `_inherits` 辅助代码，实测导致主包凭空膨胀 **+15% 左右**（容易直接撞破微信 2048 KB 主包上限）。
   - 但直接把 `es6` 设为 `false` 后，微信服务端校验器（`errcode: -80057`）仍不接受 ES2020 的 `??` / `?.` 等语法。
   - **最佳实践**：在 `miniprogram-ci` 中设置 `es6: false`、`es7: false`、`minifyJS: true`，同时在 `vite.config.ts` 中对 `mp-weixin` 配置：
     ```ts
     esbuild: process.env.UNI_PLATFORM === "mp-weixin"
       ? { target: "es2018", supported: { bigint: true } }
       : undefined
     ```
     这样只精准降级 `??`、`?.`、`catch {}` 等 ES2019+/ES2020 语法，同时完整保留 ES2015 `class` 与 Kotlin/JS 原生 `BigInt` 字面量（[WA-001](WORKAROUNDS.md#wa-001)），主包体积零额外膨胀。

2. **Gradle 9 的 `gradle/gradle-daemon-jvm.properties` 会覆盖 CI 的 `JAVA_HOME`**
   - 若 IDE 为 KMP 工程自动生成了 `gradle/gradle-daemon-jvm.properties`（例如锁定 `toolchainVendor=AZUL`、`toolchainVersion=21` 与 `api.foojay.io` 下载地址），Gradle 9 会优先遵循该文件而忽略容器的 `JAVA_HOME` / `-Dorg.gradle.java.home`，在离线或受限网络 CI 中直接报 `Toolchain auto-provisioning is not enabled`。
   - 建议在 CI 构建脚本中临时移开该文件（或不要锁定特定 JDK 厂商），并配合 `-Porg.gradle.java.installations.auto-download=false -Porg.gradle.java.installations.auto-detect=false` 直接使用 CI 预装的 JDK 17+。

3. **无 Android SDK 的前端 CI 按需裁剪 Gradle 模块**
   - 若业务 Monorepo 同时包含 Android / Compose Multiplatform 与 uni-app，建议在 `settings.gradle.kts` 中支持类似 `-PuniAppOnly=true` 的属性，在前端 CI 仅加载 `:shared`、`:sharedJs` 与 `:sharedTsGen`，跳过 `:androidApp` 等原生模块，避免前端容器安装 Android SDK 并显著缩短配置耗时。

4. **受限网络 CI 用 `--init-script` 注入镜像，而非污染仓库配置**
   - 在无法直连境外源的 CI 环境中，通过 Gradle `--init-script` 在 `gradle.beforeSettings` 阶段对 `pluginManagement.repositories.all` 与 `dependencyResolutionManagement.repositories.all` 动态重写仓库 URL，可同时覆盖主工程与 `includeBuild` 依赖，无需改动开源库或本地开发配置。

5. **uni-app H5 生产包中 `window.uni` 是空对象 `{}`，必须由宿主显式注入 `UniHostApi`**
   - `@dcloudio/uni-h5` 在 H5 生产构建里只初始化空壳 `window.uni = {}`，并通过 `@dcloudio/vite-plugin-uni` 将业务 `.ts`/`.vue` 源码里的 `uni.request`、`uni.setStorageSync` 等静态改写为 `@dcloudio/uni-h5` 按需导入。
   - KMP/JS 侧若直接访问全局 `uni`，在微信小程序中正常，但在 H5 生产包中会因空对象调用报错。
   - **正确做法**：在宿主 TS 初始化 `SharedAppCore` 时显式构造并传入 `UniHostApi`：
     ```ts
     const uniHostApi = {
       request: (options: UniApp.RequestOptions) => uni.request(options),
       getStorageSync: (key: string) => uni.getStorageSync(key),
       setStorageSync: (key: string, data: string) => uni.setStorageSync(key, data),
       removeStorageSync: (key: string) => uni.removeStorageSync(key),
     };
     ```
     交给 `UniHttpTransport(uniHostApi)` 与 `UniKeyValueStore(uniHostApi)`，即可让 H5 编译器静态改写生效，同时完整保留 Tree-Shaking。


