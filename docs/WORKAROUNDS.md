# Workarounds 注册表（kmp-uniapp-kit）

本文件集中登记本套件为绕过 **Kotlin/JS、uni-app/Vite 或微信小程序运行时限制** 所做的全部工程 Workaround。

## 登记与引用规范

1. **编号不可复用**：按顺序分配 `WA-001`、`WA-002`……已移除的条目保留编号并标注 `已移除`，不把旧号给新条目。
2. **代码双向可追溯**：所有 workaround 代码处必须留一行标准注释，便于全局搜索与回溯：
   ```text
   // Workaround [WA-00X]: <一句话原因> -> docs/WORKAROUNDS.md#wa-00x
   ```
3. **每条必须写清「移除条件」**：避免临时绕过措施演变成没人敢删的历史包袱。
4. **开源边界**：本文件随 `kmp-uniapp-kit` 独立维护，不引用任何私有业务仓库。

---

## 索引

| 编号 | 简述 | 所在模块 | 状态 |
| :--- | :--- | :--- | :--- |
| [WA-001](#wa-001) | `PlainJsEncoder` 边界转纯 POJO（`Long→string`、`List→Array`、`sealed` 拍平） | `:kmp-uniapp-bridge` | 生效中 |
| [WA-002](#wa-002) | JVM 遍历 `SerialDescriptor` 生成 `.d.ts`（替代 KSP） | `:kmp-ts-schema` | 生效中 |
| [WA-003](#wa-003) | 禁用 `kotlinNpmInstall` 并自行组装 `package.json` / 根 `.d.mts` / 多入口 | Gradle / `:kmp-ts-schema` | 生效中 |
| [WA-004](#wa-004) | `vitePluginUniKmpSplit` 劫持 `@dcloudio/uni-mp-vite` 的 `manualChunks` | `@konyaco/uni-kmp` | 生效中 |
| [WA-005](#wa-005) | `expect fun generateRequestId()` 绕开微信小程序缺失同步 `crypto.getRandomValues` | `:kmp-uniapp-bridge` | 生效中 |
| [WA-006](#wa-006) | 零依赖公历实现 `CalendarDate` 替代 `kotlinx-datetime`（规避 `@js-joda/core` +313KB 体积） | `:kmp-uniapp-bridge` | 生效中 |
| [WA-007](#wa-007) | JS 导出签名与旧版 TS / `pnpm file:` 路径解析妥协（`createKmpAliases`） | `@konyaco/uni-kmp` / 调用方 | 生效中 |

---

## WA-001：边界层 `PlainJsEncoder` 抹平 `BigInt` / 集合 / `sealed` / 原型链 {#wa-001}

- **触发根因**（Kotlin `2.4.21` + 微信小程序 `setData` + Vue 3）：
  1. 微信小程序 `setData` 底层跨线程序列化不支持 JS `BigInt`（直接抛 `Do not know how to serialize a BigInt`）；而不开 `-Xes-long-as-bigint` 时 Kotlin `Long` 是装箱对象，同样无法安全渲染或比较；
  2. `@JsExport` 导出的 Kotlin `List`/`Set`/`Map` 是 `KtList`/`KtMap` 包装实例，Vue `v-for` 与 `setData` 不认；
  3. Kotlin `sealed interface` 直接导出会丢失 TypeScript 判别联合类型；
  4. Kotlin `data class` 实例带有类原型链与内部字段，喂给 Vue 3 `ref()` 会触发深层 `Proxy` 与 `setData` 膨胀。
- **绕过做法**：
  - 在 [PlainJsEncoder.kt](../kmp-uniapp-bridge/src/jsMain/kotlin/io/github/konyaco/kmpuniapp/bridge/serialization/PlainJsEncoder.kt) 实现自定义 `AbstractEncoder`，一步产出纯 JS 字面量 `{}` / `[]`：`Long` 按 `LongEncodingStrategy` 编码（默认 `ALL_AS_STRING`）、`List/Set → Array`、`Map → {}`、`Enum → string`、`sealed → { type, ... }`。
  - 前端通过 [useSharedViewModel](../packages/uni-kmp/src/vue/index.mjs) 以 `shallowRef` 承接，配合 [assertSetDataSafe](../packages/uni-kmp/src/dev/assertSetDataSafe.mjs) 在 dev/CI 校验。
- **副作用 / 约束**：
  - 每次发射都会重编目标对象；大状态页应通过 `JsStateBridge.select(...)` + `useSharedSlice(...)` 做细粒度切片订阅。
  - 所有需传给前端的 `UiState` 及其嵌套类型均须标 `@Serializable`。
- **移除条件**：微信小程序 `setData` 原生支持 `BigInt` 与纯结构序列化，且 Kotlin/JS 原生支持把 `data class` / `List` / `sealed` 零开销导出为无原型链纯 JS 对象。
- **回归验证**：运行 `node --test ./packages/uni-kmp/test/*.test.mjs` 并在 iOS/Android 微信真机验证 `setData` 无报错。

---

## WA-002：JVM `SerialDescriptor` 生成 `.d.ts`（替代 KSP） {#wa-002}

- **触发根因**（Kotlin `2.4.21`）：
  - State 经 [WA-001](#wa-001) 的 `PlainJsEncoder` 后在 `@JsExport` 签名里表现为 `dynamic`，Kotlin 自带 `generateTypeScriptDefinitions()` 只能产出 `any`；
  - 引入 KSP 会将代码生成强绑定到具体 Kotlin 编译器版本（每次升级 `2.4.x → 2.5.x` 易被 KSP 适配节奏卡住），且读源码 AST 无法保证与 `kotlinx.serialization` 的 `@SerialName` / 序列化配置 100% 同源。
- **绕过做法**：
  - 在 [TsSchemaEmitter.kt](../kmp-ts-schema/src/main/kotlin/io/github/konyaco/kmpuniapp/tsschema/TsSchemaEmitter.kt) 直接遍历 `SerialDescriptor` 输出 `.d.ts`，与运行时 `PlainJsEncoder` 共享同一套 `KSerializer`。
- **副作用 / 约束**：
  - 业务方需在生成入口注册顶层 `UiState` 的 `serializer().descriptor`；嵌套类型自动递归收集。
- **移除条件**：主动选型方案，除非未来 Kotlin/JS 原生提供可自定义 `Long→string` 与 `sealed` 判别联合映射的官方 `.d.ts` 导出能力。
- **回归验证**：运行 `./gradlew :kmp-ts-schema:test`。

---

## WA-003：禁用 `kotlinNpmInstall` 并自行组装本地 ESM 包与多入口 {#wa-003}

- **触发根因**（Kotlin Gradle Plugin `2.4.21` + Gradle `9.7.1`）：
  1. 即使零外部 npm 依赖，Kotlin/JS 插件仍会触发 `:kotlinNpmInstall` 联网拉取 `typescript` 或测试依赖，拖慢构建并在离线环境失败；
  2. 开启 `kotlin.js.ir.output.granularity=per-file` 后，`.d.mts` 分散在包名子目录中，且跨文件/跨模块引用的 `@JsExport` 类不会自动生成 `.d.mts` 间的 `import` 语句，同时也缺少根目录聚合 `.d.mts` 及按业务域拆分的子入口 `entries/<feature>.mjs`。
- **绕过做法**：
  - 在根 [build.gradle.kts](../build.gradle.kts) 禁用 `kotlinNpmInstall` / `kotlinStorePackageLock` / `kotlinRestorePackageLock`；
  - 在 [EsmPackageAssembler.kt](../kmp-ts-schema/src/main/kotlin/io/github/konyaco/kmpuniapp/tsschema/EsmPackageAssembler.kt) 自动补全 `*.export.d.mts` 跨文件 `import`、聚合根 `.d.mts`、生成 `entries/*.mjs` 与带 `exports` 的 `package.json`（使用 `kotlinx.serialization.json` 序列化）。
- **副作用 / 约束**：
  - Kotlin/JS 桥接模块禁止在 Gradle 中声明 `npm(...)` 依赖；前端第三方 JS 包统一由宿主 `package.json` 管理。
- **移除条件**：Kotlin/JS 官方库发布模式支持零 npm 依赖跳过 `kotlinNpmInstall`，并原生支持 `per-file` 多子路径 `exports` 与根 `.d.mts` 聚合。
- **回归验证**：离线执行 `./gradlew :kmp-uniapp-bridge:compileKotlinJs :kmp-ts-schema:test --offline`。

---

## WA-004：`vitePluginUniKmpSplit` 劫持 uni-app 的 `manualChunks` {#wa-004}

- **触发根因**（`@dcloudio/uni-mp-vite` `3.0.0` + Rollup `4.x`）：
  1. `@dcloudio/uni-mp-vite` 默认把所有不在 `uniApp/src/` 目录内的 JS（含外部 KMP 包与 `node_modules`）一律打入主包 `common/vendor.js`，会导致分包业务代码挤爆微信小程序 2MB 主包限制；
  2. 若将所有 KMP 文件一并拆入分包，KMP 运行时库内部交叉引用会引发主包 ↔ 分包循环依赖（微信小程序禁止主包同步 `require` 分包）。
- **绕过做法**：
  - 在 [vitePluginUniKmpSplit.cjs](../packages/uni-kmp/src/vite/vitePluginUniKmpSplit.cjs) 包装默认 `manualChunks`：仅对 `splittableSubdirs` 白名单内的业务代码递归追溯 `importers`，单分包独享的路由到 `<subPackageRoot>/kmp-vendor`，KMP 运行时库固定放行回 `common/vendor`。
- **副作用 / 约束**：
  - 依赖 `@dcloudio/uni-mp-vite` 在 `outputOptions` 阶段暴露函数型 `manualChunks`；
  - 业务 JS 导出层不得使用把全部 ViewModel 串在一起的全局 DI 模块，否则所有分包代码都会被判为主包可达。
- **移除条件**：`@dcloudio/uni-mp-vite` 官方开放针对外部 workspace/本地 ESM 包的分包 `manualChunks` 配置项。
- **回归验证**：运行 `node --test ./packages/uni-kmp/test/*.test.mjs`，并在宿主小程序打包时确认 0 条 `Circular chunk` 警告且 `common/vendor.js` 零引用分包。

---

## WA-005：`expect fun generateRequestId()` 绕开微信小程序缺失同步 `crypto.getRandomValues` {#wa-005}

- **触发根因**（微信小程序基础库 + Kotlin `2.4` `kotlin.uuid.Uuid`）：
  - `kotlin.uuid.Uuid.random()` 在 Kotlin/JS 下同步调用 `crypto.getRandomValues`，而微信小程序仅提供异步 `wx.getRandomValues`。
- **绕过做法**：
  - 在 [RequestId.kt](../kmp-uniapp-bridge/src/commonMain/kotlin/io/github/konyaco/kmpuniapp/bridge/util/RequestId.kt) 与 [RequestId.js.kt](../kmp-uniapp-bridge/src/jsMain/kotlin/io/github/konyaco/kmpuniapp/bridge/util/RequestId.js.kt) 提供同步追踪 ID 实现。
- **副作用 / 约束**：
  - **非密码学安全随机数**，仅限请求追踪与日志标识，严禁用于加密盐或安全令牌。
- **移除条件**：微信小程序基础库在 iOS/Android 全版本提供同步 `globalThis.crypto.getRandomValues`。
- **回归验证**：运行 `./gradlew :kmp-uniapp-bridge:jvmTest` 并在小程序打包产物扫描零命中 `getRandomValues`。

---

## WA-006：零外部依赖 `CalendarDate` 替代 `kotlinx-datetime` {#wa-006}

- **触发根因**（`kotlinx-datetime` `0.8.0` + 微信小程序 2MB 主包限制）：
  - JS 目标下引入 `kotlinx-datetime 0.8.0` 会强制依赖 `@js-joda/core`，实测给微信小程序主包净增 `+313.4 KB` minified（`+74.7 KB` gzip），命名时区还需额外拉入 `@js-joda/timezone`。
- **绕过做法**：
  - 在 [CalendarDate.kt](../kmp-uniapp-bridge/src/commonMain/kotlin/io/github/konyaco/kmpuniapp/bridge/util/CalendarDate.kt) 实现零外部依赖的纯整型公历算法与 `expect/actual` 本地时区偏移（JS 侧走原生 `Date`），实测仅增 `+5.7 KB` minified。
- **副作用 / 约束**：
  - 仅覆盖本地时区的公历日期、加减与天数差，不包含历史夏令时或完整 IANA 时区数据库。
- **移除条件**：`kotlinx-datetime` JS 目标彻底移除 `@js-joda/core` 依赖并实现可接受的轻量体积。
- **回归验证**：运行 `./gradlew :kmp-uniapp-bridge:jvmTest` 并在真机验证本地时区日期输出。

---

## WA-007：JS 互操作导出签名与 `pnpm file:` 热同步妥协 {#wa-007}

- **触发根因**（Kotlin `2.4.21` `@JsExport` + `pnpm file:`；若宿主停留在旧版 TypeScript 4.9 还涉及 `exports` 解析）：
  1. `@JsExport` 不支持 `suspend` 函数作为参数，异步回调需采用 `() -> Promise<T>`；
  2. `@JsExport` 导出的 Kotlin `enum class` 在 JS 侧是类实例而非字符串字面量；
  3. `pnpm` 的 `file:` 协议会拷贝静态快照，Gradle 重编后不会自动同步（注：TypeScript 5.x 开启 `"moduleResolution": "bundler"` 后已可直接读取 `package.json` 的 `"exports"` 子路径，**不再需要**在 `tsconfig.json` 手写 `paths` 映射；仅遗留 TS 4.9 宿主需要 `paths` 兜底）。
- **绕过做法**：
  - 业务 `@JsExport` 工厂遵循 `() -> Promise<T>` 回调与 `String` 枚举入参约定；
  - 在 [vitePluginUniKmpSplit.cjs](../packages/uni-kmp/src/vite/vitePluginUniKmpSplit.cjs) 提供 `createKmpAliases(...)`，开发期让 Vite 直指 Gradle ESM 输出目录实现热同步（或改用 `pnpm` `link:` / `workspace:*` 符号链接）。
- **副作用 / 约束**：
  - 若使用 `createKmpAliases(...)`，新增业务子入口需同步加入 `features` 列表；改用 `link:` / `workspace:*` + TS 5+ `bundler` 后即可消除该重复登记。
- **移除条件**：
  - `createKmpAliases`：宿主切换为 `pnpm link:` 或 `workspace:*` 后可移除；
  - `Promise` 回调与 `String` 枚举入参：取决于 Kotlin/JS `@JsExport` 后续版本对 `suspend` 函数参数及字符串枚举字面量的原生支持。
- **回归验证**：运行 `node --test ./packages/uni-kmp/test/*.test.mjs` 及宿主 `tsc --noEmit` + `vite build`。
