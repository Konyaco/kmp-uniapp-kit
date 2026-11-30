import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const rootDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");

// Optional caller-provided terms (comma-separated via OSS_FORBIDDEN_TERMS) to guard against private leakage.
const forbiddenTerms = (process.env.OSS_FORBIDDEN_TERMS || "")
  .split(",")
  .map((term) => term.trim())
  .filter(Boolean);

const IGNORE_DIRS = new Set([".gradle", ".kotlin", "build", "node_modules", ".idea", ".git"]);
const TEXT_EXTS = new Set([".kt", ".kts", ".ts", ".mts", ".mjs", ".cjs", ".js", ".json", ".md", ".toml", ".properties", ".yml", ".yaml"]);

const violations = [];

function walkFiles(dir, out = []) {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    if (IGNORE_DIRS.has(entry.name)) continue;
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      walkFiles(full, out);
    } else if (TEXT_EXTS.has(path.extname(entry.name))) {
      out.push(full);
    }
  }
  return out;
}

const files = walkFiles(rootDir);

// 1. Optional forbidden-term leakage check (only when OSS_FORBIDDEN_TERMS is set)
if (forbiddenTerms.length > 0) {
  for (const file of files) {
    const rel = path.relative(rootDir, file).replace(/\\/g, "/");
    const lower = fs.readFileSync(file, "utf8").toLowerCase();
    for (const term of forbiddenTerms) {
      if (lower.includes(term.toLowerCase())) {
        violations.push(`[OSS-BOUNDARY] Found forbidden term "${term}" -> ${rel}`);
      }
    }
  }
}

// 2. Markdown relative link validation
const mdFiles = files.filter((f) => f.endsWith(".md"));
for (const md of mdFiles) {
  const rel = path.relative(rootDir, md).replace(/\\/g, "/");
  const dir = path.dirname(md);
  const content = fs.readFileSync(md, "utf8");
  for (const match of content.matchAll(/\]\(([^)#]+)(?:#[^)]*)?\)/g)) {
    const target = match[1].trim();
    if (!target || /^https?:/.test(target)) continue;
    const resolved = path.resolve(dir, target);
    if (!fs.existsSync(resolved)) {
      violations.push(`[BROKEN-LINK] ${rel} -> ${target}`);
    }
  }
}

// 3. WA-xxx bidirectional consistency validation
const workaroundsPath = path.join(rootDir, "docs/WORKAROUNDS.md");
const workaroundsText = fs.readFileSync(workaroundsPath, "utf8");
const registeredIds = new Set(
  [...workaroundsText.matchAll(/^## (WA-\d{3})：/gm)].map((m) => m[1]),
);

const referencedIds = new Set();
for (const file of files) {
  const rel = path.relative(rootDir, file).replace(/\\/g, "/");
  if (rel === "docs/WORKAROUNDS.md" || rel === "scripts/check-oss-boundary.mjs") continue;
  const content = fs.readFileSync(file, "utf8");
  for (const match of content.matchAll(/Workaround \[(WA-\d{3})\]/g)) {
    const id = match[1];
    referencedIds.add(id);
    if (!registeredIds.has(id)) {
      violations.push(`[WA-UNKNOWN] ${rel} references unregistered ID ${id}`);
    }
  }
}

if (violations.length > 0) {
  console.error("❌ Docs & boundary verification failed:\n" + violations.join("\n"));
  process.exit(1);
}

const termSummary = forbiddenTerms.length > 0
  ? `${forbiddenTerms.length} configured term(s) clean`
  : "term filter not set (pass OSS_FORBIDDEN_TERMS to enable)";
console.log("✅ Docs & boundary verification passed!");
console.log(`   - Scanned text files: ${files.length} (${termSummary})`);
console.log(`   - Markdown links: ${mdFiles.length} file(s) valid`);
console.log(`   - Registered WA IDs (${registeredIds.size}): ${[...registeredIds].sort().join(", ")}`);
console.log(`   - Code-referenced WA IDs (${referencedIds.size}): ${[...referencedIds].sort().join(", ")}`);
