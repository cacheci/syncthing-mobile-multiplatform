package moe.https.syncthing

import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppSmokeTest {
    @Test
    fun applicationInitializesCoreDependencies() {
        val app = ApplicationProvider.getApplicationContext<SyncthingApplication>()
        assertNotNull(app.appSettingsStorage)
        assertNotNull(app.coreRuntime)
        assertNotNull(app.coreController)
        assertNotNull(app.backupController)
        assertTrue(app.coreRuntime.snapshot.value.availableCores.isNotEmpty())
    }

    @Test
    fun mainActivityLaunchesAndResumes() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
        }
    }

    @Test
    fun appSettingsStorageRoundTrip() {
        val app = ApplicationProvider.getApplicationContext<SyncthingApplication>()
        val storage = app.appSettingsStorage
        val boolKey = "smoke_test_bool"
        val stringKey = "smoke_test_string"
        val setKey = "smoke_test_set"
        try {
            storage.putBoolean(boolKey, true)
            storage.putString(stringKey, "value")
            storage.putStringSet(setKey, setOf("a", "b"))

            assertTrue(storage.getBoolean(boolKey, false))
            assertEquals("value", storage.getString(stringKey))
            assertEquals(setOf("a", "b"), storage.getStringSet(setKey))
        } finally {
            storage.remove(boolKey)
            storage.remove(stringKey)
            storage.remove(setKey)
            assertFalse(storage.contains(boolKey))
        }
    }

    @Test
    fun coreWebUiEndpointIsFormatted() {
        val app = ApplicationProvider.getApplicationContext<SyncthingApplication>()
        val endpoint = app.coreRuntime.provideWebUiEndpoint()
        assertTrue(
            "Unexpected Web UI endpoint: $endpoint",
            endpoint.startsWith("unix://") ||
                endpoint.startsWith("http://") ||
                endpoint.startsWith("https://"),
        )
    }
}
