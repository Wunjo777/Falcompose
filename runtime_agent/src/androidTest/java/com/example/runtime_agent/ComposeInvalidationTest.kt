package com.example.runtime_agent

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.example.runtime_agent.testfixture.HotReloadTarget
import com.example.runtime_agent.util.DexTestHelper
import com.example.runtime_client.bridge.NativeBridge
import com.example.runtime_client.bridge.NativeLibraryLoader
import com.example.runtime_client.compose.ComposeInvalidator
import com.example.runtime_client.model.ClassChange
import com.example.runtime_client.model.HotReloadResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Tests that Compose recomposition correctly picks up redefined class bytecode.
 *
 * ## Test Scenario (simulates a real hot reload)
 *
 * 1. App displays `Text(HotReloadTarget().getMessage())` → shows original marker.
 * 2. Developer changes the string constant in `HotReloadTarget.getMessage()`.
 * 3. Gradle recompiles → produces new DEX bytecode.
 * 4. Patch is sent to the running app via nativeRedefineClass().
 * 5. ComposeInvalidator.invalidateAll() triggers recomposition.
 * 6. UI now shows the patched string.
 *
 * This test verifies steps 4-6 end-to-end. Steps 1-3 are simulated by
 * binary-patching the DEX bytecode.
 *
 * ## Running Instructions
 *
 * ```bash
 * ./gradlew :runtime_agent:connectedAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=\
 * com.example.runtime_agent.ComposeInvalidationTest
 * ```
 */
class ComposeInvalidationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val appContext = InstrumentationRegistry.getInstrumentation().targetContext
    private val targetClassName = "com/example/runtime_agent/testfixture/HotReloadTarget"

    @Before
    fun setUp() {
        val loadResult = NativeLibraryLoader.load()
        assertTrue("Library load prerequisite: $loadResult", loadResult is HotReloadResult.Success)
        val initResult = NativeBridge.nativeInit()
        assertTrue("JVMTI init prerequisite: $initResult", initResult is HotReloadResult.Success)
    }

    @After
    fun tearDown() {
        NativeBridge.nativeShutdown()
    }

    // ════════════════════════════════════════════════════════════════
    // Test: Compose UI reflects redefined class after invalidation
    // ════════════════════════════════════════════════════════════════

    @Test
    fun afterRedefinitionAndInvalidation_uiShowsPatchedContent() {
        // ═══ Step 1: Set up Compose content with hot-reload-aware composable ═══
        composeTestRule.setContent {
            HotReloadAwareGreeting()
        }

        // ═══ Step 2: Verify original content is displayed ═══
        composeTestRule
            .onNodeWithText(HotReloadTarget.MARKER_ORIGINAL)
            .assertExists()

        android.util.Log.i("ComposeInvalidationTest",
            "UI shows original marker: '${HotReloadTarget.MARKER_ORIGINAL}'")

        // ═══ Step 3: Prepare patched DEX bytes ═══
        val dexBytes = DexTestHelper.readFullDexFromApk(appContext)
        assertNotNull("Failed to read classes.dex from APK", dexBytes)

        val originalMarker = HotReloadTarget.MARKER_ORIGINAL.toByteArray(Charsets.UTF_8)
        val patchedMarker = HotReloadTarget.MARKER_PATCHED.toByteArray(Charsets.UTF_8)

        val patchedDex = DexTestHelper.replaceBytes(dexBytes!!, originalMarker, patchedMarker)

        // ═══ Step 4: Apply the patch via native agent ═══
        val classChange = ClassChange(
            className = targetClassName,
            classBytes = patchedDex,
            timestamp = System.currentTimeMillis()
        )
        val redefineResult = NativeBridge.nativeRedefineClass(classChange)
        assertTrue(
            "RedefineClass should succeed. Got: $redefineResult",
            redefineResult is HotReloadResult.Success
        )

        android.util.Log.i("ComposeInvalidationTest",
            "Class '$targetClassName' redefined successfully")

        // ═══ Step 5: Trigger Compose recomposition ═══
        ComposeInvalidator.invalidateAll()

        // ═══ Step 6: Wait for recomposition and verify ═══
        // Compose recomposition happens asynchronously. We wait for the
        // UI to show the new text.
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText(HotReloadTarget.MARKER_PATCHED)
            .assertExists()

        android.util.Log.i("ComposeInvalidationTest",
            "UI now shows patched marker: '${HotReloadTarget.MARKER_PATCHED}'")

        // Also verify the old text is gone
        composeTestRule
            .onNodeWithText(HotReloadTarget.MARKER_ORIGINAL)
            .assertDoesNotExist()
    }

    // ════════════════════════════════════════════════════════════════
    // Test: Invalidation without redefinition (smoke test)
    // ════════════════════════════════════════════════════════════════

    @Test
    fun invalidationWithoutRedefinition_uiStillShowsOriginal() {
        composeTestRule.setContent {
            HotReloadAwareGreeting()
        }

        composeTestRule
            .onNodeWithText(HotReloadTarget.MARKER_ORIGINAL)
            .assertExists()

        // Invalidate without any redefinition
        ComposeInvalidator.invalidateAll()
        composeTestRule.waitForIdle()

        // Content should be unchanged (no redefinition happened)
        composeTestRule
            .onNodeWithText(HotReloadTarget.MARKER_ORIGINAL)
            .assertExists()
    }

    // ════════════════════════════════════════════════════════════════
    // Test: Multiple invalidations
    // ════════════════════════════════════════════════════════════════

    @Test
    fun multipleInvalidations_doNotCauseErrors() {
        composeTestRule.setContent {
            HotReloadAwareGreeting()
        }

        // Multiple invalidations should not crash or corrupt state
        repeat(5) { i ->
            ComposeInvalidator.invalidateAll()
            composeTestRule.waitForIdle()
            android.util.Log.i("ComposeInvalidationTest", "Invalidation #$i complete")
        }

        // UI should still show the original content
        composeTestRule
            .onNodeWithText(HotReloadTarget.MARKER_ORIGINAL)
            .assertExists()
    }
}

// ════════════════════════════════════════════════════════════════════
// Composable Test Helpers
// ════════════════════════════════════════════════════════════════════

/**
 * A hot-reload-aware composable that reads from [HotReloadTarget].
 *
 * Calls [ComposeInvalidator.rememberHotReloadVersion] to subscribe to
 * invalidation events. When [ComposeInvalidator.invalidateAll] is called,
 * this composable recomposes and reads the (potentially redefined)
 * [HotReloadTarget.getMessage] method, picking up any bytecode changes.
 */
@Composable
fun HotReloadAwareGreeting() {
    // Observing the invalidation version causes recomposition on invalidateAll()
    val version = ComposeInvalidator.rememberHotReloadVersion()

    // This reads from a class that can be redefined via JVMTI.
    // After redefinition, the new method body executes here.
    val message = HotReloadTarget().getMessage()

    Text(
        text = "Message: $message (v$version)"
    )
}
