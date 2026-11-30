import type { Alias, Plugin } from "vite";

export interface UniKmpSplitPluginOptions {
  /** Gradle 产出的 ESM 本地包根目录（例如 `../sharedJs/build/dist/js/productionLibrary`） */
  sharedRoot: string;
  /** uni-app 源码根目录（例如 `./src`） */
  uniSrcDir: string;
  /** 允许按分包拆出的 KMP 业务子目录白名单（相对于 sharedRoot，例如 `["entries", "my-shared-js", "my-shared"]`） */
  splittableSubdirs: string[];
  /** 可选：显式传入分包根目录列表；省略时自动从 `pagesJsonPath` 读取 */
  subPackageRoots?: string[];
  /** 可选：`pages.json` 路径，默认为 `<uniSrcDir>/pages.json` */
  pagesJsonPath?: string;
  /** 分包内输出 chunk 名（不含 `.js`），默认 `"kmp-vendor"` */
  chunkFileName?: string;
}

export interface KmpAliasOptions {
  packageName: string;
  sharedRoot: string;
  mainModuleName: string;
  features?: string[];
}

export declare function vitePluginUniKmpSplit(options: UniKmpSplitPluginOptions): Plugin;
export declare function createKmpAliases(options: KmpAliasOptions): Alias[];
