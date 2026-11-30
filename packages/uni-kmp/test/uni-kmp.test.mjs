import test from "node:test";
import assert from "node:assert/strict";
import { assertSetDataSafe } from "../src/dev/assertSetDataSafe.mjs";
import { vitePluginUniKmpSplit, createKmpAliases } from "../src/vite/vitePluginUniKmpSplit.mjs";

test("assertSetDataSafe accepts clean nested POJOs with stringified 64-bit IDs", () => {
  assert.doesNotThrow(() => {
    assertSetDataSafe({
      id: "9223372036854770123",
      phase: { type: "Ready" },
      items: [{ title: "ok", tags: ["a", "b"] }],
      breakdown: { north: "1000" },
      empty: null,
    });
  });
});

test("assertSetDataSafe rejects BigInt, custom prototypes, and Kotlin $ metadata", () => {
  assert.throws(() => assertSetDataSafe({ id: 9007199254740993123n }), /BigInt/);

  class FakeKotlinClass {
    constructor() {
      this.name = "x";
    }
  }
  assert.throws(() => assertSetDataSafe({ item: new FakeKotlinClass() }), /non-POJO/);
  assert.throws(() => assertSetDataSafe({ $metadata$: {} }), /Kotlin internal property/);
  assert.throws(() => assertSetDataSafe({ fn: () => {} }), /function/);
});

test("vitePluginUniKmpSplit routes single-subpackage business modules out of common/vendor", () => {
  const sharedRoot = "/repo/sharedJs/build/dist";
  const uniSrcDir = "/repo/uniApp/src";
  const plugin = vitePluginUniKmpSplit({
    sharedRoot,
    uniSrcDir,
    subPackageRoots: ["pages/analytics", "pages/billing"],
    splittableSubdirs: ["entries", "app-shared-js", "app-shared"],
  });

  const graph = {
    "/repo/sharedJs/build/dist/entries/analytics.mjs": ["/repo/uniApp/src/pages/analytics/detail.vue"],
    "/repo/sharedJs/build/dist/app-shared/AnalyticsVm.mjs": ["/repo/sharedJs/build/dist/entries/analytics.mjs"],
    "/repo/sharedJs/build/dist/app-shared/SharedFormatter.mjs": [
      "/repo/uniApp/src/pages/analytics/detail.vue",
      "/repo/uniApp/src/pages/billing/checkout.vue",
    ],
    "/repo/sharedJs/build/dist/app-shared/HomeVm.mjs": ["/repo/uniApp/src/pages/index/index.vue"],
    "/repo/sharedJs/build/dist/kotlin-kotlin-stdlib/math.mjs": ["/repo/sharedJs/build/dist/app-shared/AnalyticsVm.mjs"],
  };

  const outputOptions = {
    manualChunks: () => "common/vendor",
  };
  plugin.outputOptions(outputOptions);

  const meta = {
    getModuleInfo: (id) => ({ importers: graph[id] ?? [] }),
  };

  // 单分包独享业务模块 -> 拆入分包 kmp-vendor
  assert.equal(
    outputOptions.manualChunks("/repo/sharedJs/build/dist/app-shared/AnalyticsVm.mjs", meta),
    "pages/analytics/kmp-vendor",
  );
  // 跨多分包共享业务模块 -> 留主包 common/vendor
  assert.equal(
    outputOptions.manualChunks("/repo/sharedJs/build/dist/app-shared/SharedFormatter.mjs", meta),
    "common/vendor",
  );
  // 主包业务模块 -> 留主包 common/vendor
  assert.equal(
    outputOptions.manualChunks("/repo/sharedJs/build/dist/app-shared/HomeVm.mjs", meta),
    "common/vendor",
  );
  // KMP 运行时库（不在白名单）-> 永远留主包 common/vendor，防循环依赖
  assert.equal(
    outputOptions.manualChunks("/repo/sharedJs/build/dist/kotlin-kotlin-stdlib/math.mjs", meta),
    "common/vendor",
  );
});

test("createKmpAliases places subpath features before root package alias", () => {
  const aliases = createKmpAliases({
    packageName: "@demo/shared-js",
    sharedRoot: "/repo/dist",
    mainModuleName: "demo-shared-js",
    features: ["feed", "analytics"],
  });
  assert.equal(aliases.length, 3);
  assert.equal(aliases[0].find, "@demo/shared-js/feed");
  assert.equal(aliases[1].find, "@demo/shared-js/analytics");
  assert.equal(aliases[2].find, "@demo/shared-js");
});
