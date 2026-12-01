package io.github.konyaco.kmpuniapp.tsschema

import io.github.konyaco.kmpuniapp.bridge.serialization.LongEncodingStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Serializable
private enum class SampleStatus {
    DRAFT,
    PUBLISHED,
}

@Serializable
private sealed interface SamplePhase {
    @Serializable
    @SerialName("Idle")
    data object Idle : SamplePhase

    @Serializable
    @SerialName("Error")
    data class Error(val reason: String, val code: Int) : SamplePhase
}

@Serializable
private data class SampleItem(
    val id: Long,
    val label: String?,
    val status: SampleStatus,
)

@Serializable
private data class SampleState(
    val items: List<SampleItem>,
    val counters: Map<String, Long>,
    val phase: SamplePhase,
)

class TsSchemaAndAssemblerTest {
    @Test
    fun emitsAlignedInterfacesEnumsAndSealedUnions() {
        val output = TsSchemaEmitter()
            .register(SampleState.serializer().descriptor)
            .render()

        assertTrue(output.contains("""export type SampleStatus = "DRAFT" | "PUBLISHED";"""))
        assertTrue(output.contains("""readonly id: string;"""))
        assertTrue(output.contains("""readonly label: string | null;"""))
        assertTrue(output.contains("""readonly counters: Record<string, string>;"""))
        assertTrue(output.contains("""{ readonly type: "Idle" }"""))
        assertTrue(output.contains("""{ readonly type: "Error"; readonly reason: string; readonly code: number }"""))
    }

    @Test
    fun supportsSafeNumberOrStringLongStrategyAndCustomDiscriminator() {
        val output = TsSchemaEmitter(
            TsSchemaOptions(
                longStrategy = LongEncodingStrategy.SAFE_NUMBER_OR_STRING,
                discriminatorKey = "kind",
            ),
        ).register(SampleState.serializer().descriptor).render()

        assertTrue(output.contains("""readonly id: number | string;"""))
        assertTrue(output.contains("""readonly counters: Record<string, number | string>;"""))
        assertTrue(output.contains("""{ readonly kind: "Idle" }"""))
    }

    @Test
    fun assemblesRootDtsFeatureEntriesAndPackageJson() {
        val dir = Files.createTempDirectory("esm-assembler-test").toFile()
        try {
            val bridgeDir = dir.resolve("bridge/state")
            bridgeDir.mkdirs()
            bridgeDir.resolve("JsStateBridge.export.d.mts").writeText(
                """
                export declare class JsStateBridge<S extends any> {
                    get initialState(): any;
                    subscribe(onChange: (p0: any) => void): () => void;
                    dispose(): void;
                }
                export declare namespace JsStateBridge {
                    namespace ${'$'}metadata${'$'} {
                        const constructor: abstract new <S extends any>() => JsStateBridge<S>;
                    }
                }
                """.trimIndent() + "\n",
            )
            val exportDir = dir.resolve("demo-pkg/com/example")
            exportDir.mkdirs()
            exportDir.resolve("FeatureA.export.d.mts").writeText(
                """
                export declare class FeatureVmJs extends JsStateBridge.${'$'}metadata${'$'}.constructor<any> {}
                export declare function hello(uniApi?: UniHostApi | null): FeatureVmJs;
                """.trimIndent() + "\n",
            )

            EsmPackageAssembler.assemble(
                destinationDir = dir,
                config = EsmPackageConfig(
                    packageName = "@demo/shared-js",
                    version = "1.0.0",
                    mainModuleName = "demo-pkg",
                    featureEntries = mapOf("feature-a" to "demo-pkg/com/example/FeatureA.export"),
                    typesSubpathFile = "types/models.d.ts",
                ),
            )

            val repairedDts = exportDir.resolve("FeatureA.export.d.mts").readText()
            assertTrue(repairedDts.contains("""import { JsStateBridge } from "../../../bridge/state/JsStateBridge.export.mjs";"""))
            assertTrue(repairedDts.contains("""import { UniHostApi } from "../../../types/external-host-types.mjs";"""))

            val externalTypesDts = dir.resolve("types/external-host-types.d.mts").readText()
            assertTrue(externalTypesDts.contains("export interface UniHostApi"))
            assertTrue(dir.resolve("types/external-host-types.mjs").exists())

            val rootDts = dir.resolve("demo-pkg.d.mts").readText()
            assertTrue(rootDts.contains("""export * from "./demo-pkg/com/example/FeatureA.export.mjs";"""))
            assertTrue(rootDts.contains("""export * from "./types/external-host-types.mjs";"""))

            val entryMjs = dir.resolve("entries/feature-a.mjs").readText()
            assertTrue(entryMjs.contains("""export * from "../demo-pkg/com/example/FeatureA.export.mjs";"""))

            val pkgText = dir.resolve("package.json").readText()
            val parsed = Json.parseToJsonElement(pkgText).jsonObject
            assertEquals("@demo/shared-js", parsed["name"]?.jsonPrimitive?.content)
            val exports = parsed["exports"]!!.jsonObject
            assertTrue("./feature-a" in exports)
            assertTrue("./types" in exports)
            assertEquals(false, parsed["sideEffects"]?.jsonPrimitive?.booleanOrNull)
        } finally {
            dir.deleteRecursively()
        }
    }
}
