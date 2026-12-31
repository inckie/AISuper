package com.damn.aisuper.modules.impl.os

import com.damn.aisuper.modules.FeatureModuleContext
import com.damn.aisuper.storage.InMemoryStateStorage
import com.damn.aisuper.storage.StateStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** tinyjs-app/tests/os.test.mjs expects the same answers from the JavaScript core. */
class OsFeatureModuleTest {
    private class FakeOs(
        var battery: OsBattery? = null,
        val locale: String? = null,
        val dark: Boolean? = null,
        val network: OsNetwork? = null,
        val hasClipboard: Boolean = false
    ) : OsPlatform {
        var clipboard: String? = null
        override suspend fun battery() = battery
        override suspend fun locale() = locale
        override suspend fun isDarkTheme() = dark
        override suspend fun network() = network ?: error("broken")
        override suspend fun setClipboard(text: String): Boolean {
            if (hasClipboard) clipboard = text
            return hasClipboard
        }
    }

    private class Functions(override val scope: CoroutineScope) : FeatureModuleContext {
        val byName = mutableMapOf<String, suspend (List<JsonElement>) -> JsonElement>()
        override val storage: StateStorage = InMemoryStateStorage()
        override val persistentStorage: StateStorage = InMemoryStateStorage()
        override suspend fun registerFunction(name: String, callback: (List<JsonElement>) -> JsonElement) = error("unused")
        override suspend fun registerSuspendFunction(name: String, callback: suspend (List<JsonElement>) -> JsonElement) {
            byName[name] = callback
        }
        override fun updateValue(id: String, value: JsonElement) = Unit
        override fun readValue(id: String): JsonElement? = null
        override suspend fun call(functionName: String, args: List<JsonElement>): JsonElement {
            byName[functionName]?.let { return it(args) }
            events.send("$functionName ${args.single()}")
            return JsonNull
        }

        /** Calls to functions of the feature script. */
        val events = Channel<String>(Channel.UNLIMITED)
    }

    private suspend fun TestScope.attach(os: OsPlatform) = Functions(backgroundScope).also { OsFeatureModule(os).attach(it) }

    @Test
    fun answersWithWhatThePlatformTells() = runTest {
        val os = FakeOs(OsBattery(85, false), "en_US.UTF-8", true, OsNetwork(true, "wifi"), hasClipboard = true)
        val functions = attach(os)
        assertEquals(OsFeatureModuleFactory.exposedFunctions, functions.byName.keys)
        assertEquals("""{"success":true,"level":85,"charging":false,"error":null}""", functions.call("osGetBattery").toString())
        assertEquals("""{"success":true,"locale":"en-US","language":"en","region":"US","error":null}""", functions.call("osGetLocale").toString())
        assertEquals("""{"success":true,"theme":"dark","error":null}""", functions.call("osGetTheme").toString())
        assertEquals("""{"success":true,"connected":true,"type":"wifi","error":null}""", functions.call("osGetNetwork").toString())
        assertEquals("""{"success":true,"error":null}""", functions.call("osSetClipboard", listOf(JsonPrimitive("hi"))).toString())
        assertEquals("hi", os.clipboard)
    }

    @Test
    fun saysWhatIsNotAvailable() = runTest {
        val functions = attach(FakeOs())
        assertEquals("""{"success":false,"level":null,"charging":null,"error":"Battery is not available on this device"}""", functions.call("osGetBattery").toString())
        assertEquals("""{"success":false,"locale":null,"language":null,"region":null,"error":"Locale is not available on this device"}""", functions.call("osGetLocale").toString())
        assertEquals("""{"success":false,"theme":null,"error":"Theme is not available on this device"}""", functions.call("osGetTheme").toString())
        assertEquals("""{"success":false,"connected":null,"type":null,"error":"Network state is not available on this device"}""", functions.call("osGetNetwork").toString())
        assertEquals("""{"success":false,"error":"Clipboard is not available on this device"}""", functions.call("osSetClipboard", listOf(JsonPrimitive("hi"))).toString())
        for (args in listOf(emptyList(), listOf(JsonNull), listOf(JsonPrimitive(5)))) {
            assertEquals("""{"success":false,"error":"osSetClipboard needs a string"}""", functions.call("osSetClipboard", args).toString())
        }
    }

    @Test
    fun callsTheSubscriberFirstAndOnEveryChange() = runTest {
        val os = FakeOs(OsBattery(85, false))
        val functions = attach(os)
        val battery = listOf(JsonPrimitive("battery"), JsonPrimitive("onBattery"))
        val done = """{"success":true,"error":null}"""

        assertEquals(done, functions.call("osSubscribe", battery).toString())
        assertEquals(done, functions.call("osSubscribe", battery).toString()) // The same one again changes nothing.
        assertEquals("""onBattery {"success":true,"level":85,"charging":false,"error":null}""", functions.events.receive())
        os.battery = OsBattery(86, true)
        assertEquals("""onBattery {"success":true,"level":86,"charging":true,"error":null}""", functions.events.receive())
        assertEquals(done, functions.call("osUnsubscribe", battery.take(1)).toString())
        os.battery = OsBattery(87, true)

        // By the second change of this one, a battery subscription would have reported 87.
        functions.call("osSubscribe", listOf(JsonPrimitive("battery"), JsonPrimitive("other")))
        assertEquals("""other {"success":true,"level":87,"charging":true,"error":null}""", functions.events.receive())
        os.battery = null
        assertEquals("""other {"success":false,"level":null,"charging":null,"error":"Battery is not available on this device"}""", functions.events.receive())

        for (args in listOf(emptyList(), battery.take(1), listOf(JsonPrimitive("clipboard"), JsonPrimitive("f")))) {
            assertEquals(
                """{"success":false,"error":"osSubscribe needs battery, locale, theme or network, and the name of a function"}""",
                functions.call("osSubscribe", args).toString()
            )
        }
        assertEquals("""{"success":false,"error":"osUnsubscribe needs battery, locale, theme or network"}""", functions.call("osUnsubscribe").toString())
    }

    @Test
    fun splitsLocales() = runTest {
        val expected = mapOf(
            "zh-Hant-TW" to """"zh-Hant-TW","language":"zh","region":"TW"""",
            "de" to """"de","language":"de","region":null""",
            "es-419" to """"es-419","language":"es","region":"419""""
        )
        for ((raw, fields) in expected) {
            val answer = attach(FakeOs(locale = raw)).call("osGetLocale").toString()
            assertEquals("""{"success":true,"locale":$fields,"error":null}""", answer)
        }
        assertEquals(attach(FakeOs()).call("osGetLocale"), attach(FakeOs(locale = "C.UTF-8")).call("osGetLocale"))
    }

    @Test
    fun readsTheToolsOfMacAndLinux() {
        assertEquals(OsBattery(85, false), parsePmset("Now drawing from 'Battery Power'\n -InternalBattery-0 (id=1)\t85%; discharging; 4:10 remaining"))
        assertEquals(OsBattery(100, true), parsePmset("Now drawing from 'AC Power'\n -InternalBattery-0 (id=1)\t100%; charged; 0:00 remaining"))
        assertNull(parsePmset("Now drawing from 'AC Power'\n"))
        assertEquals(OsBattery(42, false), parsePowerSupply("42\nDischarging\n"))
        assertEquals(OsBattery(100, true), parsePowerSupply("100\n90\nFull\nCharging\n"))
        val header = "Iface\tDestination\tGateway\n"
        assertEquals(OsNetwork(true, "wifi"), parseRoutes("${header}wlp2s0\t00000000\t0101A8C0\n"))
        assertEquals(OsNetwork(false, "none"), parseRoutes("${header}docker0\t000011AC\t00000000\n"))
    }
}
