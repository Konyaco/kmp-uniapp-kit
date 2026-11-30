package io.github.konyaco.kmpuniapp.tsschema

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.serializer
import java.io.File

data class EsmPackageConfig(
    val packageName: String,
    val version: String = "0.1.0",
    val mainModuleName: String,
    /** featureName -> 相对输出目录的 export 文件路径（不含 `.mjs` / `.d.mts` 后缀） */
    val featureEntries: Map<String, String> = emptyMap(),
    /** 自动生成的业务 State `.d.ts` 相对路径（如 `types/shared-models.d.ts`），非空时自动暴露 `./types` 导出 */
    val typesSubpathFile: String? = null,
    val sideEffects: Boolean = false,
)

/**
 * Workaround [WA-003]: per-file 模式下自行聚合根 .d.mts、多子入口 entries/<feature>.mjs 与 package.json -> docs/WORKAROUNDS.md#wa-003
 *
 * 将 Kotlin/JS IR `per-file` 编译产物组装成标准 ESM 本地 npm 包，
 * 供前端 Vite / Rollup 做 Tree-Shaking 与微信小程序分包拆包。
 */
object EsmPackageAssembler {
    private val prettyJson = Json { prettyPrint = true }

    private fun jsStringLiteral(value: String): String =
        prettyJson.encodeToString(serializer<String>(), value)

    fun assemble(destinationDir: File, config: EsmPackageConfig) {
        destinationDir.mkdirs()

        // 1. 补全 Kotlin/JS per-file *.export.d.mts 跨文件/跨模块引用缺失的 import，并聚合根级 <mainModuleName>.d.mts
        val exportDtsFiles = destinationDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".export.d.mts") }
            .sortedBy { it.path }
            .toList()
        repairCrossFileDtsImports(exportDtsFiles)
        if (exportDtsFiles.isNotEmpty()) {
            val reExports = exportDtsFiles.joinToString("\n") { file ->
                val rel = file.relativeTo(destinationDir).invariantSeparatorsPath.removeSuffix(".d.mts")
                "export * from ${jsStringLiteral("./$rel.mjs")};"
            }
            destinationDir.resolve("${config.mainModuleName}.d.mts").writeText(reExports + "\n")
        }

        // 2. 为每个独立业务域生成专属子入口 entries/<feature>.mjs 与 .d.mts
        val entriesDir = destinationDir.resolve("entries")
        if (config.featureEntries.isNotEmpty()) {
            entriesDir.mkdirs()
            for ((feature, relBase) in config.featureEntries) {
                val normalized = relBase.trimStart('/').removeSuffix(".mjs").removeSuffix(".d.mts")
                val stmt = "export * from ${jsStringLiteral("../$normalized.mjs")};\n"
                entriesDir.resolve("$feature.mjs").writeText(stmt)
                entriesDir.resolve("$feature.d.mts").writeText(stmt)
            }
        }

        // 3. 使用 kotlinx.serialization.json 构造标准 package.json，杜绝手工拼接的转义隐患
        val pkgObject = buildJsonObject {
            put("name", config.packageName)
            put("version", config.version)
            put("type", "module")
            put("main", "./${config.mainModuleName}.mjs")
            put("module", "./${config.mainModuleName}.mjs")
            put("types", "./${config.mainModuleName}.d.mts")
            putJsonObject("exports") {
                putJsonObject(".") {
                    put("types", "./${config.mainModuleName}.d.mts")
                    put("import", "./${config.mainModuleName}.mjs")
                }
                for (feature in config.featureEntries.keys.sorted()) {
                    putJsonObject("./$feature") {
                        put("types", "./entries/$feature.d.mts")
                        put("import", "./entries/$feature.mjs")
                    }
                }
                if (!config.typesSubpathFile.isNullOrBlank()) {
                    val cleanTypesPath = config.typesSubpathFile.trimStart('/').removePrefix("./")
                    putJsonObject("./types") {
                        put("types", "./$cleanTypesPath")
                    }
                }
            }
            put("sideEffects", config.sideEffects)
        }

        val serialized = prettyJson.encodeToString(JsonObject.serializer(), pkgObject) + "\n"
        destinationDir.resolve("package.json").writeText(serialized)
    }

    private const val IMPORT_MARKER = "// [EsmPackageAssembler] cross-file dts import"
    private val EXPORT_DECL_REGEX =
        Regex("""^export\s+declare\s+(?:class|interface|type|const|function)\s+([A-Za-z_][A-Za-z0-9_]*)""", RegexOption.MULTILINE)
    private val IDENTIFIER_REGEX = Regex("""\b([A-Za-z_][A-Za-z0-9_]*)\b""")

    private fun repairCrossFileDtsImports(exportDtsFiles: List<File>) {
        if (exportDtsFiles.size <= 1) return

        val symbolToFile = linkedMapOf<String, File>()
        val fileTexts = linkedMapOf<File, String>()

        for (file in exportDtsFiles) {
            val cleaned = file.readText()
                .lineSequence()
                .filterNot { it.contains(IMPORT_MARKER) }
                .joinToString("\n")
            fileTexts[file] = cleaned
            for (match in EXPORT_DECL_REGEX.findAll(cleaned)) {
                symbolToFile.putIfAbsent(match.groupValues[1], file)
            }
        }

        for ((file, cleaned) in fileTexts) {
            val localSymbols = EXPORT_DECL_REGEX.findAll(cleaned).map { it.groupValues[1] }.toSet()
            val importsByTarget = linkedMapOf<File, MutableSet<String>>()

            for (match in IDENTIFIER_REGEX.findAll(cleaned)) {
                val ident = match.groupValues[1]
                if (ident in localSymbols) continue
                val targetFile = symbolToFile[ident] ?: continue
                if (targetFile == file) continue
                importsByTarget.getOrPut(targetFile) { linkedSetOf() }.add(ident)
            }

            if (importsByTarget.isEmpty()) {
                if (cleaned != file.readText()) file.writeText(cleaned)
                continue
            }

            val importLines = importsByTarget.entries
                .sortedBy { it.key.invariantSeparatorsPath }
                .map { (targetFile, symbols) ->
                    val relPath = file.parentFile.toPath()
                        .relativize(targetFile.toPath())
                        .toString()
                        .replace('\\', '/')
                        .removeSuffix(".d.mts") + ".mjs"
                    val normalizedRel = if (relPath.startsWith(".")) relPath else "./$relPath"
                    "import { ${symbols.sorted().joinToString(", ")} } from ${jsStringLiteral(normalizedRel)}; $IMPORT_MARKER"
                }

            file.writeText(importLines.joinToString("\n") + "\n" + cleaned)
        }
    }
}
