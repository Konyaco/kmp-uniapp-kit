# kmp-uniapp-kit

面向 **Kotlin Multiplatform (KMP) × uni-app（微信小程序 + H5 Mobile）** 的轻量基础设施套件，用于把 KMP 共享逻辑层（`StateFlow` ViewModel、领域模型、网络编排）无痛接入 uni-app Vue 3 工程，同时严守微信小程序 2MB 主包限制与 `setData` 序列化红线。

> 本仓库为独立开源就绪的基础设施层，不包含任何业务代码；所有平台与工具链绕过手段均按编号登记在 [docs/WORKAROUNDS.md](docs/WORKAROUNDS.md)。

---

## 模块总览

| 模块 | 路径 | 目标平台 | 职责 |
| :--- | :--- | :--- | :--- |
| **`:kmp-uniapp-bridge`** | [kmp-uniapp-bridge/](kmp-uniapp-bridge/build.gradle.kts) | KMP（JVM / JS，可扩展原生目标） | `PlainJsEncoder`（抹平 `BigInt`/集合/`sealed`/原型链）、`JsStateBridge` + `JsStateSlice`（`select` 切片订阅）、`HttpTransport` / `KeyValueStore` 端口、`UniHttpTransport` / `UniKeyValueStore`、零依赖 `CalendarDate` 与同步 `generateRequestId` |
| **`:kmp-ts-schema`** | [kmp-ts-schema/](kmp-ts-schema/build.gradle.kts) | JVM 构建工具 | `TsSchemaEmitter`（零 KSP，直接遍历 `SerialDescriptor` 生成 1:1 对齐的 `.d.ts`）、`EsmPackageAssembler`（组装 `per-file` ESM 多子入口 `package.json` 与聚合 `.d.mts`） |
| **`@konyaco/uni-kmp`** | [packages/uni-kmp/](packages/uni-kmp/package.json) | TypeScript / Vite 5 / Vue 3 | `vitePluginUniKmpSplit`（参数化微信小程序分包拆包插件）、`createKmpAliases`、`useSharedViewModel` / `useSharedSlice`（`shallowRef` + 自动释放）、`assertSetDataSafe`（dev 期 `setData` 递归校验） |

---

## 文档导航

- **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)** — 三件套职责边界、完整数据流与主仓接入方式
- **[docs/WORKAROUNDS.md](docs/WORKAROUNDS.md)** — `WA-001`–`WA-007` 全量 Workaround 注册表（含触发根因、副作用、移除条件与回归验证）

---

## 快速接入（Gradle Composite Build + Vite）

### 1. 业务 KMP 仓库接入 Gradle `includeBuild`
```kotlin
// settings.gradle.kts
includeBuild("../kmp-uniapp-kit")
```

```kotlin
// shared/build.gradle.kts
commonMain.dependencies {
    api("io.github.konyaco:kmp-uniapp-bridge")
}

// tsSchemaGen/build.gradle.kts
dependencies {
    implementation("io.github.konyaco:kmp-ts-schema")
}
```

### 2. uni-app 侧接入 Vite 分包拆包插件与 Vue Composable
```ts
// vite.config.ts
import { vitePluginUniKmpSplit, createKmpAliases } from "@konyaco/uni-kmp/vite";

export default defineConfig({
  plugins: [
    uni(),
    vitePluginUniKmpSplit({
      sharedRoot,
      uniSrcDir: path.resolve(__dirname, "src"),
      splittableSubdirs: ["entries", "my-shared-js", "my-shared"],
    }),
  ],
  resolve: {
    alias: createKmpAliases({
      packageName: "my-shared-js",
      sharedRoot,
      mainModuleName: "my-shared-js",
      features: ["feed", "report"],
    }),
  },
});
```

---

## 本地测试与门禁

```bash
# 1. Kotlin JVM 单测 + JS 编译验证
./gradlew :kmp-uniapp-bridge:jvmTest :kmp-uniapp-bridge:compileKotlinJs :kmp-ts-schema:test

# 2. uni-kmp 单元测试（Node 20 原生 node:test，零外部依赖）
node --test ./packages/uni-kmp/test/*.test.mjs

# 3. 文档与 WA 编号一致性门禁（相对链接 + WA 编号完整性；可选通过 OSS_FORBIDDEN_TERMS 检查敏感词）
node ./scripts/check-oss-boundary.mjs
```

---

## License

[Apache-2.0](LICENSE)
