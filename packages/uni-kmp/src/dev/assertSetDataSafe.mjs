/**
 * 开发期 / CI 微信小程序 `setData` 安全递归校验工具：
 * 拦截 BigInt、非纯 POJO 原型链（Kotlin Class 实例）、Kotlin `$` 内部元数据字段与不可序列化值。
 */
export function assertSetDataSafe(value, options = {}) {
  const pathLabel = options.pathLabel != null ? options.pathLabel : "$";
  const forbidDollarKeys = options.forbidDollarKeys != null ? options.forbidDollarKeys : true;

  function walk(node, currentPath) {
    if (node === null || node === undefined) return;
    const t = typeof node;
    if (t === "bigint") {
      throw new Error(
        `[uni-kmp] WeChat setData unsafe: BigInt detected at ${currentPath} (${node.toString()}n). Encode Long as string via PlainJsEncoder.`,
      );
    }
    if (t === "function" || t === "symbol") {
      throw new Error(`[uni-kmp] WeChat setData unsafe: ${t} detected at ${currentPath}.`);
    }
    if (t !== "object") return;

    if (Array.isArray(node)) {
      for (let i = 0; i < node.length; i++) {
        walk(node[i], `${currentPath}[${i}]`);
      }
      return;
    }

    const proto = Object.getPrototypeOf(node);
    if (proto !== Object.prototype && proto !== null) {
      const ctorName =
        proto && proto.constructor && proto.constructor.name ? proto.constructor.name : "Unknown";
      throw new Error(
        `[uni-kmp] WeChat setData unsafe: non-POJO instance (${ctorName}) detected at ${currentPath}.`,
      );
    }

    for (const key of Object.keys(node)) {
      if (forbidDollarKeys && key.includes("$")) {
        throw new Error(
          `[uni-kmp] WeChat setData unsafe: suspected Kotlin internal property "${key}" at ${currentPath}.${key}.`,
        );
      }
      walk(node[key], `${currentPath}.${key}`);
    }
  }

  walk(value, pathLabel);
  // 最终模拟微信底层跨线程 JSON 序列化（同步兜底循环引用等异常）
  JSON.stringify(value);
}
