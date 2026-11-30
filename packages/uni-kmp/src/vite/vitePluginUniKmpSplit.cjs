const fs = require("node:fs");
const path = require("node:path");

function normalizePosix(p) {
  return p.replace(/\\/g, "/").replace(/\/+$/, "");
}

function readSubPackageRootsFromPagesJson(pagesJsonPath) {
  if (!pagesJsonPath || !fs.existsSync(pagesJsonPath)) return [];
  const raw = fs.readFileSync(pagesJsonPath, "utf8");
  const parsed = JSON.parse(raw);
  const subs = parsed.subPackages || parsed.subpackages || [];
  return subs.map((s) => (s.root || "").replace(/^\/+|\/+$/g, "")).filter(Boolean);
}

/**
 * Workaround [WA-004]: @dcloudio/uni-mp-vite 默认把 src/ 外 JS 全塞进主包 common/vendor.js -> docs/WORKAROUNDS.md#wa-004
 *
 * 全参数化的微信小程序 KMP 分包拆包插件：
 * - 仅对 `splittableSubdirs` 白名单下的业务目录递归追溯静态 `importers`：
 *   若全部入口同属某一个分包，则路由到 `<subPackageRoot>/<chunkFileName>`；
 * - KMP 运行时库（stdlib / coroutines / serialization / lifecycle 等）始终放行回 `common/vendor`，
 *   彻底避免主包 ↔ 分包循环依赖。
 */
function vitePluginUniKmpSplit(options) {
  if (!options?.sharedRoot) {
    throw new Error("[uni-kmp] vitePluginUniKmpSplit requires `sharedRoot`.");
  }
  if (!options?.uniSrcDir) {
    throw new Error("[uni-kmp] vitePluginUniKmpSplit requires `uniSrcDir`.");
  }
  if (!Array.isArray(options.splittableSubdirs) || options.splittableSubdirs.length === 0) {
    throw new Error("[uni-kmp] vitePluginUniKmpSplit requires non-empty `splittableSubdirs`.");
  }

  const resolvedSharedRoot = path.resolve(options.sharedRoot);
  const sharedRootCandidates = [normalizePosix(resolvedSharedRoot)];
  if (fs.existsSync(resolvedSharedRoot)) {
    const realSharedRoot = normalizePosix(fs.realpathSync(resolvedSharedRoot));
    if (!sharedRootCandidates.includes(realSharedRoot)) {
      sharedRootCandidates.push(realSharedRoot);
    }
  }
  const normalizedSrcRoot = normalizePosix(path.resolve(options.uniSrcDir));
  const chunkFileName = options.chunkFileName ?? "kmp-vendor";
  const subRoots =
    options.subPackageRoots ??
    readSubPackageRootsFromPagesJson(options.pagesJsonPath ?? path.join(options.uniSrcDir, "pages.json"));

  const splittablePrefixes = sharedRootCandidates.flatMap((root) =>
    options.splittableSubdirs.map((subdir) => `${root}/${subdir.replace(/^\/+|\/+$/g, "")}/`),
  );

  return {
    name: "vite-plugin-uni-kmp-split",
    enforce: "post",
    outputOptions(outputOptions) {
      const originalManualChunks = outputOptions.manualChunks;
      if (typeof originalManualChunks !== "function" || subRoots.length === 0) return;

      const ownerCache = new Map();

      function resolveOwnerPackages(moduleId, getModuleInfo, visiting = new Set()) {
        const cached = ownerCache.get(moduleId);
        if (cached) return cached;
        if (visiting.has(moduleId)) return new Set();
        visiting.add(moduleId);

        const norm = normalizePosix(moduleId.split("?")[0]);
        const owners = new Set();

        if (norm.startsWith(normalizedSrcRoot + "/")) {
          const rel = norm.slice(normalizedSrcRoot.length + 1);
          const matchedSub = subRoots.find((root) => rel.startsWith(root + "/"));
          owners.add(matchedSub ?? "__main__");
        }

        const info = getModuleInfo(moduleId);
        for (const importer of info?.importers ?? []) {
          for (const owner of resolveOwnerPackages(importer, getModuleInfo, visiting)) {
            owners.add(owner);
          }
        }

        visiting.delete(moduleId);
        ownerCache.set(moduleId, owners);
        return owners;
      }

      outputOptions.manualChunks = (id, meta) => {
        const norm = normalizePosix(id.split("?")[0]);
        if (splittablePrefixes.some((prefix) => norm.startsWith(prefix))) {
          const owners = resolveOwnerPackages(id, meta.getModuleInfo);
          if (owners.size === 1) {
            const onlyOwner = owners.values().next().value;
            if (onlyOwner && onlyOwner !== "__main__") {
              return `${onlyOwner}/${chunkFileName}`;
            }
          }
        }
        return originalManualChunks(id, meta);
      };
    },
  };
}

/**
 * Workaround [WA-007]: 绕开 pnpm file: 静态快照复制，开发期直指 Gradle ESM 输出目录 -> docs/WORKAROUNDS.md#wa-007
 *
 * 自动生成 Vite `resolve.alias` 列表（保证子路径在根包之前匹配）。
 */
function createKmpAliases(options) {
  const { packageName, sharedRoot, mainModuleName, features = [] } = options;
  const rootAbs = path.resolve(sharedRoot);
  const aliases = [];

  for (const feature of features) {
    aliases.push({
      find: `${packageName}/${feature}`,
      replacement: path.join(rootAbs, "entries", `${feature}.mjs`),
    });
  }

  aliases.push({
    find: packageName,
    replacement: path.join(rootAbs, `${mainModuleName}.mjs`),
  });

  return aliases;
}

module.exports = { vitePluginUniKmpSplit, createKmpAliases };
