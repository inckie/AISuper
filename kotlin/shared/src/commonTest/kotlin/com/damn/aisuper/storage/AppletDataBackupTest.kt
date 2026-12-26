package com.damn.aisuper.storage

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AppletDataBackupTest {
    private val storage = InMemoryStateStorage()
    private val backup = AppletDataBackup(storage)

    private fun scoped(applet: String, feature: String = "main", module: String? = null, max: StorageScope = StorageScope.Feature) =
        ScopedStateStorage(storage, StorageContext(applet, feature, module), max)

    @Test
    fun restoreBringsBackEveryScopeAndRemovesLaterValues() = runTest {
        val feature = scoped("notes")
        val moduleA = scoped("notes", "main", "sync", StorageScope.ModuleGlobal)
        val moduleB = scoped("notes", "other", "sync", StorageScope.ModuleGlobal)
        val pod = scoped("notes", "", "worker", StorageScope.Pod)
        val neighbour = scoped("notes2")
        feature.putString(StorageScope.Applet, "a/b", "Größe ✓")
        feature.putString(StorageScope.Feature, "list", "[1, 2]")
        moduleA.putString(StorageScope.Module, "page", "1")
        moduleB.putString(StorageScope.Module, "page", "2")
        moduleA.putString(StorageScope.ModuleGlobal, "token", "abc")
        pod.putString(StorageScope.Pod, "cursor", "42")
        neighbour.putString(StorageScope.Applet, "a/b", "other")

        val text = backup.export("notes", "Notes")
        feature.putString(StorageScope.Applet, "a/b", "changed")
        feature.putString(StorageScope.Feature, "later", "x")
        moduleB.delete(StorageScope.Module, "page")
        neighbour.putString(StorageScope.Applet, "a/b", "other changed")

        val data = backup.read(text, "notes")
        assertEquals(6, data.size)
        backup.restore("notes", data)

        assertEquals("Größe ✓", feature.getString(StorageScope.Applet, "a/b"))
        assertEquals("[1, 2]", feature.getString(StorageScope.Feature, "list"))
        assertNull(feature.getString(StorageScope.Feature, "later"))
        assertEquals("1", moduleA.getString(StorageScope.Module, "page"))
        assertEquals("2", moduleB.getString(StorageScope.Module, "page"))
        assertEquals("abc", moduleA.getString(StorageScope.ModuleGlobal, "token"))
        assertEquals("42", pod.getString(StorageScope.Pod, "cursor"))
        assertEquals("other changed", neighbour.getString(StorageScope.Applet, "a/b"))
        assertEquals(6, backup.count("notes"))
    }

    @Test
    fun aFluentOsExportRestoresOnlyTheAskedApplet() = runTest {
        // Two entries as in web/tests/fixtures/data-file-v1.json of FluentOS
        val data = backup.read(
            """{"format": "applet-data", "version": 1, "createdAt": 1798250400000, "source": "android",
                "includesSecrets": true, "someLaterField": "ignored", "entries": [
                {"appletId": "fluentos-rpc", "appletName": "RPC", "scope": "system", "scopeId": "default",
                 "featureId": "remote_surfaces", "moduleId": null, "key": "configs", "value": "[]", "updatedAt": 1},
                {"appletId": "my_applet", "appletName": "My applet", "scope": "feature", "scopeId": "main_view",
                 "featureId": "main_view", "moduleId": null, "key": "last_city", "value": "Berlin", "updatedAt": 1}
                ], "settings": {"monday": {"boardId": "123"}}}""",
            "my_applet"
        )
        backup.restore("my_applet", data)

        assertEquals("Berlin", scoped("my_applet", "main_view").getString(StorageScope.Feature, "last_city"))
        assertEquals(0, backup.count("fluentos-rpc"))
    }

    @Test
    fun aFileThatDoesNotFitIsRefused() = runTest {
        scoped("notes").putString(StorageScope.Applet, "k", "v")
        val good = backup.export("notes", "Notes")

        for (bad in listOf(
            "", "[]", "{}", good.dropLast(5),
            good.replace("applet-data", "other"),
            good.replace("\"version\": 1", "\"version\": 2"),
            good.replace("\"scope\": \"applet\"", "\"scope\": \"aplet\""),
            good.replace("\"value\": \"v\",", "")
        )) {
            assertFailsWith<AppletDataException>(bad) { backup.read(bad, "notes") }
        }
        assertFailsWith<AppletDataException> { backup.read(good, "weather") }
    }
}
