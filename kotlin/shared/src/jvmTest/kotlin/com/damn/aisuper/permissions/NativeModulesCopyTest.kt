package com.damn.aisuper.permissions

import com.damn.aisuper.modules.NativeModules
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class NativeModulesCopyTest {
    @Test
    fun theCopyForJavaScriptIsCurrent() {
        val file = File("../../packages/rpc-core-ts/src/nativeModules.ts")
        val json = Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), NativeModules.toJson())
        val expected = "// A copy of NativeModules.kt. Do not edit: run `AISUPER_UPDATE_COPIES=1 ./gradlew :shared:jvmTest --tests \"*NativeModulesCopyTest\"` in kotlin.\n" +
            "export const NATIVE_MODULES = $json;\n"
        if (System.getenv("AISUPER_UPDATE_COPIES") != null) file.writeText(expected)
        assertEquals(expected, file.readText().replace("\r\n", "\n"), "nativeModules.ts is outdated, its first line says how to update it")
    }
}
