package com.damn.aisuper.storage

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScopedStateStorageTest {

    @Test
    fun podScopeIsIsolatedPerPodAndDeniesOtherScopes() = runTest {
        val backend = InMemoryStateStorage()
        val podA = ScopedStateStorage(
            delegate = backend,
            context = StorageContext(appletId = "notes-app", featureId = "", moduleName = "notes_pod"),
            maxScope = StorageScope.Pod
        )
        val podB = ScopedStateStorage(
            delegate = backend,
            context = StorageContext(appletId = "notes-app", featureId = "", moduleName = "other_pod"),
            maxScope = StorageScope.Pod
        )

        podA.putString(StorageScope.Pod, "cursor", "42")
        assertEquals("42", podA.getString(StorageScope.Pod, "cursor"))
        assertNull(podB.getString(StorageScope.Pod, "cursor"))
        assertEquals(listOf("cursor"), podA.keys(StorageScope.Pod))

        assertFailsWith<Exception> {
            podA.getString(StorageScope.Applet, "cursor")
        }
        assertFailsWith<Exception> {
            podA.putString(StorageScope.Module, "cursor", "x")
        }

        podA.clearScope(StorageScope.Pod)
        assertFalse(podA.contains(StorageScope.Pod, "cursor"))
    }

    @Test
    fun featureScopeAllowsAppletAndFeatureButDeniesModuleAndPod() = runTest {
        val backend = InMemoryStateStorage()
        val featureStorage = ScopedStateStorage(
            delegate = backend,
            context = StorageContext(appletId = "weather", featureId = "forecast", moduleName = null),
            maxScope = StorageScope.Feature
        )

        featureStorage.putInt(StorageScope.Applet, "unit_idx", 1)
        featureStorage.putBoolean(StorageScope.Feature, "cached", true)
        assertEquals(1, featureStorage.getInt(StorageScope.Applet, "unit_idx"))
        assertTrue(featureStorage.getBoolean(StorageScope.Feature, "cached") == true)

        assertFailsWith<Exception> {
            featureStorage.getString(StorageScope.Module, "secret")
        }
        assertFailsWith<Exception> {
            featureStorage.getString(StorageScope.Pod, "secret")
        }
    }

    @Test
    fun moduleGlobalAndFromKeyWorkAcrossScopes() = runTest {
        val backend = InMemoryStateStorage()
        val modStorage = ScopedStateStorage(
            delegate = backend,
            context = StorageContext(appletId = "mail", featureId = "inbox", moduleName = "sync"),
            maxScope = StorageScope.ModuleGlobal
        )

        modStorage.putString(StorageScope.Module, "page", "1")
        modStorage.putString(StorageScope.ModuleGlobal, "token", "abc")
        assertEquals("1", modStorage.getString(StorageScope.Module, "page"))
        assertEquals("abc", modStorage.getString(StorageScope.ModuleGlobal, "token"))

        assertFailsWith<Exception> {
            modStorage.getString(StorageScope.Pod, "token")
        }

        assertEquals(StorageScope.Pod, StorageScope.fromKey("pod"))
        assertEquals(StorageScope.ModuleGlobal, StorageScope.fromKey("module.global"))
        assertNull(StorageScope.fromKey("unknown"))
    }
}
