package com.example.runtime_agent

import androidx.test.platform.app.InstrumentationRegistry
import com.example.runtime_agent.util.DexTestHelper
import com.example.runtime_client.bridge.NativeBridge
import com.example.runtime_client.bridge.NativeLibraryLoader
import com.example.runtime_client.model.HotReloadResult
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests for the runtime_agent JVMTI initialization lifecycle.
 *
 * These tests verify that:
 * 1. The native library (libhotreload_agent.so) loads correctly.
 * 2. JVMTI initialization succeeds on API 26+ devices.
 * 3. Device support detection works.
 * 4. Diagnostics are produced.
 * 5. Shutdown cleans up correctly.
 *
 * ## Running These Tests
 *
 * ```
 * # Build and install the test APK
 * ./gradlew :runtime_agent:connectedAndroidTest
 *
 * # Or run a specific test
 * ./gradlew :runtime_agent:connectedAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=\
 * com.example.runtime_agent.AgentInitTest
 * ```
 *
 * ## Prerequisites
 *
 * - Android device/emulator with API ≥ 26 (Oreo).
 * - Device must support JVMTI (standard AOSP builds do; some OEM builds disable it).
 * - Native library must be built: `./gradlew :runtime_agent:build`.
 */
class AgentInitTest {

    private val appContext = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() {
        // Ensure clean state before each test
    }

    @After
    fun tearDown() {
        // Shutdown after each test to start fresh
        NativeBridge.nativeShutdown()
    }

    // ════════════════════════════════════════════════════════════════
    // Test 1: Native library loads
    // ════════════════════════════════════════════════════════════════

    @Test
    fun nativeLibrary_loadsSuccessfully() {
        val result = NativeLibraryLoader.load()
        assertTrue(
            "Expected native library to load. Got: $result",
            result is HotReloadResult.Success
        )
    }

    // ════════════════════════════════════════════════════════════════
    // Test 2: JVMTI agent initializes
    // ════════════════════════════════════════════════════════════════

    @Test
    fun jvmtiAgent_initializesSuccessfully() {
        // Given: library loaded
        val loadResult = NativeLibraryLoader.load()
        assertTrue("Library load failed: $loadResult", loadResult is HotReloadResult.Success)

        // When: initializing the JVMTI agent
        val initResult = NativeBridge.nativeInit()

        // Then: should succeed on API 26+ with JVMTI support
        assertTrue(
            "JVMTI init failed: $initResult. This may be expected on some OEM devices.",
            initResult is HotReloadResult.Success
        )
    }

    // ════════════════════════════════════════════════════════════════
    // Test 3: isSupported detection
    // ════════════════════════════════════════════════════════════════

    @Test
    fun nativeIsSupported_returnsBoolean() {
        // Load library first
        NativeLibraryLoader.load()

        // When: checking support
        val supported = NativeBridge.nativeIsSupported()

        // Then: should return a boolean (true on API 26+ with JVMTI)
        // We don't assert true/false because some devices may not support it.
        // We only assert that the call doesn't crash.
        android.util.Log.i("AgentInitTest", "nativeIsSupported = $supported")
    }

    // ════════════════════════════════════════════════════════════════
    // Test 4: Diagnostics string
    // ════════════════════════════════════════════════════════════════

    @Test
    fun nativeGetDiagnostics_returnsNonEmptyString() {
        NativeLibraryLoader.load()
        NativeBridge.nativeInit()

        // When: requesting diagnostics
        val diagnostics = NativeBridge.nativeGetDiagnostics()

        // Then: should be non-null, non-empty
        assertNotNull("Diagnostics should not be null", diagnostics)
        assertTrue("Diagnostics should be non-empty", diagnostics.isNotEmpty())
        assertTrue(
            "Diagnostics should contain 'HotReload'",
            diagnostics.contains("HotReload")
        )

        android.util.Log.i("AgentInitTest", "Diagnostics:\n$diagnostics")
    }

    // ════════════════════════════════════════════════════════════════
    // Test 5: Shutdown
    // ════════════════════════════════════════════════════════════════

    @Test
    fun jvmtiAgent_shutsDownCleanly() {
        NativeLibraryLoader.load()
        NativeBridge.nativeInit()

        // When: shutting down
        val shutdownResult = NativeBridge.nativeShutdown()

        // Then: should succeed
        assertTrue(
            "Shutdown should succeed. Got: $shutdownResult",
            shutdownResult is HotReloadResult.Success
        )

        // And: second shutdown is also safe (idempotent)
        val secondShutdown = NativeBridge.nativeShutdown()
        assertTrue(
            "Second shutdown should also succeed. Got: $secondShutdown",
            secondShutdown is HotReloadResult.Success
        )
    }

    // ════════════════════════════════════════════════════════════════
    // Test 6: NativeLib wrapper
    // ════════════════════════════════════════════════════════════════

    @Test
    fun nativeLib_stringFromJNI_returnsDiagnostics() {
        // Load library via NativeLib (runtime_agent's own wrapper)
        val nativeLib = NativeLib()

        // When: calling stringFromJNI (backed by nativeGetDiagnostics)
        val result = nativeLib.stringFromJNI()

        // Then: should return diagnostics string
        assertNotNull("stringFromJNI should not return null", result)
        assertTrue("stringFromJNI should be non-empty", result.isNotEmpty())

        android.util.Log.i("AgentInitTest", "NativeLib.stringFromJNI:\n$result")
    }

    // ════════════════════════════════════════════════════════════════
    // Test 7: Full lifecycle
    // ════════════════════════════════════════════════════════════════

    @Test
    fun fullLifecycle_initDiagnosticsShutdown() {
        // 1. Load library
        val loadResult = NativeLibraryLoader.load()
        assertTrue("Load should succeed", loadResult is HotReloadResult.Success)

        // 2. Init
        val initResult = NativeBridge.nativeInit()
        assertTrue("Init should succeed", initResult is HotReloadResult.Success)

        // 3. Check supported
        val supported = NativeBridge.nativeIsSupported()
        android.util.Log.i("AgentInitTest", "Supported after init: $supported")

        // 4. Get diagnostics
        val diag = NativeBridge.nativeGetDiagnostics()
        android.util.Log.i("AgentInitTest", "Diagnostics:\n$diag")

        // 5. Shutdown
        val shutdownResult = NativeBridge.nativeShutdown()
        assertTrue("Shutdown should succeed", shutdownResult is HotReloadResult.Success)

        // 6. Re-init (should work after shutdown)
        val reinitResult = NativeBridge.nativeInit()
        // May or may not succeed depending on JVMTI implementation details
        android.util.Log.i("AgentInitTest", "Re-init result: $reinitResult")

        // 7. Final shutdown
        NativeBridge.nativeShutdown()
    }
}
