package com.example.runtime_agent

import androidx.test.platform.app.InstrumentationRegistry
import com.example.runtime_agent.testfixture.HotReloadTarget
import com.example.runtime_agent.util.DexTestHelper
import com.example.runtime_client.bridge.NativeBridge
import com.example.runtime_client.bridge.NativeLibraryLoader
import com.example.runtime_client.model.ClassChange
import com.example.runtime_client.model.HotReloadResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests for JVMTI class redefinition via the runtime_agent native library.
 *
 * ## Test Strategy
 *
 * ### Identity Redefinition
 * Reads the test APK's own classes.dex and uses it to redefine a test fixture
 * class ([HotReloadTarget]) with its own bytes. ART supports identity
 * redefinition — it's a no-op semantically but proves the full pipeline:
 *   JNI → Agent → JVMTIManager → jvmtiEnv->RedefineClasses().
 *
 * ### Binary Patch Redefinition
 * Takes the DEX bytes, finds a unique marker string constant, replaces it
 * with a same-length alternative, and redefines the class. Then verifies
 * that new instances of the class return the patched string — proving that
 * the bytecode change actually took effect.
 *
 * ## ART JVMTI Limitations
 *
 * - Only method body changes allowed (no new/removed fields, methods, or
 *   changed signatures).
 * - `static final` String constants: method body references may be
 *   const-string instructions pointing to the DEX string table. Modifying
 *   the string table entry changes what const-string loads.
 * - Class schema MUST remain identical (same fields, same methods, same
 *   access flags, same superclass, same interfaces).
 *
 * ## Running Instructions
 *
 * ```bash
 * # Build everything first
 * ./gradlew :runtime_agent:assembleDebug :runtime_agent:assembleAndroidTest
 *
 * # Run all tests
 * ./gradlew :runtime_agent:connectedAndroidTest
 *
 * # Run just this test class
 * ./gradlew :runtime_agent:connectedAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=\
 * com.example.runtime_agent.RedefineClassTest
 * ```
 */
class RedefineClassTest {

    private val appContext = InstrumentationRegistry.getInstrumentation().targetContext

    /** Fully qualified class name in JVM internal format for the test fixture. */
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
    // Test 1: Identity redefinition
    // ════════════════════════════════════════════════════════════════

    @Test
    fun redefineClass_identityRedefinition_succeeds() {
        // Given: DEX bytes from the APK
        val dexBytes = DexTestHelper.readFullDexFromApk(appContext)
        assertNotNull("Failed to read classes.dex from APK", dexBytes)
        assertTrue("Not a valid DEX file", DexTestHelper.isDexFile(dexBytes!!))

        android.util.Log.i("RedefineClassTest",
            "DEX file: ${dexBytes.size} bytes, valid DEX: ${DexTestHelper.isDexFile(dexBytes)}")

        // Given: target class is loadable (proves it exists)
        val targetBefore = HotReloadTarget()
        val msgBefore = targetBefore.getMessage()
        assertEquals(HotReloadTarget.MARKER_ORIGINAL, msgBefore)
        android.util.Log.i("RedefineClassTest", "Before redefinition: getMessage() = '$msgBefore'")

        // When: identity redefinition (same bytes)
        val classChange = ClassChange(
            className = targetClassName,
            classBytes = dexBytes,
            timestamp = System.currentTimeMillis()
        )
        val result = NativeBridge.nativeRedefineClass(classChange)

        // Then: should succeed
        assertTrue(
            "Identity redefinition should succeed. Got: $result. " +
            "This may fail on devices that disable JVMTI can_redefine_classes.",
            result is HotReloadResult.Success
        )

        // And: class still works after redefinition
        val targetAfter = HotReloadTarget()
        val msgAfter = targetAfter.getMessage()
        assertEquals(
            "Message should be unchanged after identity redefinition",
            HotReloadTarget.MARKER_ORIGINAL,
            msgAfter
        )

        // And: static state preserved (ART preserves statics across identity redefinition)
        val counterBefore = targetBefore.incrementAndGet()
        val counterAfter = targetAfter.incrementAndGet()
        assertEquals(
            "Counter should increment across redefinition boundary",
            counterBefore + 1,
            counterAfter
        )

        android.util.Log.i("RedefineClassTest",
            "Identity redefinition SUCCESS. " +
            "Before: '$msgBefore', counter=$counterBefore. " +
            "After: '$msgAfter', counter=$counterAfter.")
    }

    // ════════════════════════════════════════════════════════════════
    // Test 2: Binary patch redefinition (content change)
    // ════════════════════════════════════════════════════════════════

    @Test
    fun redefineClass_binaryPatchStringConstant_changesBehavior() {
        // Given: DEX bytes from APK
        val dexBytes = DexTestHelper.readFullDexFromApk(appContext)
        assertNotNull("Failed to read classes.dex from APK", dexBytes)
        assertTrue("Not a valid DEX file", DexTestHelper.isDexFile(dexBytes!!))

        // Given: verify original behavior
        val targetBefore = HotReloadTarget()
        assertEquals(HotReloadTarget.MARKER_ORIGINAL, targetBefore.getMessage())

        // When: binary-patch the marker string in the DEX bytes
        val originalMarker = HotReloadTarget.MARKER_ORIGINAL.toByteArray(Charsets.UTF_8)
        val patchedMarker = HotReloadTarget.MARKER_PATCHED.toByteArray(Charsets.UTF_8)

        android.util.Log.i("RedefineClassTest",
            "Patching marker: '${HotReloadTarget.MARKER_ORIGINAL}' → '${HotReloadTarget.MARKER_PATCHED}'")
        android.util.Log.i("RedefineClassTest",
            "Original bytes: ${originalMarker.joinToString { "%02X".format(it) }}")
        android.util.Log.i("RedefineClassTest",
            "Patched bytes: ${patchedMarker.joinToString { "%02X".format(it) }}")

        val patchedDex = DexTestHelper.replaceBytes(dexBytes, originalMarker, patchedMarker)
        assertTrue("Patched DEX should still be valid", DexTestHelper.isDexFile(patchedDex))

        // Verify the patch was applied to the bytes
        val originalCount = dexBytes.countOccurrencesOf(originalMarker)
        val patchedCount = patchedDex.countOccurrencesOf(patchedMarker)
        android.util.Log.i("RedefineClassTest",
            "Marker occurrences: original=$originalCount in original, " +
            "patched=$patchedCount in patched")

        // When: redefine the class with patched bytes
        val classChange = ClassChange(
            className = targetClassName,
            classBytes = patchedDex,
            timestamp = System.currentTimeMillis()
        )
        val result = NativeBridge.nativeRedefineClass(classChange)

        // Then: should succeed
        assertTrue(
            "Binary-patch redefinition should succeed. Got: $result",
            result is HotReloadResult.Success
        )

        // And: new instances should return the PATCHED message
        val targetAfter = HotReloadTarget()
        val msgAfter = targetAfter.getMessage()

        android.util.Log.i("RedefineClassTest",
            "After patch: getMessage() = '$msgAfter' (expected: '${HotReloadTarget.MARKER_PATCHED}')")

        assertEquals(
            "After patching the marker string, new instances should return the patched value",
            HotReloadTarget.MARKER_PATCHED,
            msgAfter
        )
    }

    // ════════════════════════════════════════════════════════════════
    // Test 3: Null ClassChange — error handling
    // ════════════════════════════════════════════════════════════════

    @Test
    fun redefineClass_nullClassChange_returnsFailure() {
        // This test verifies the JNI layer handles null gracefully.
        // We can't actually pass null through Kotlin's type system for
        // a non-null parameter, so we test with an invalid class name.

        val classChange = ClassChange(
            className = "com/example/DoesNotExist",
            classBytes = ByteArray(10) { 0x00.toByte() }, // Invalid DEX
            timestamp = System.currentTimeMillis()
        )
        val result = NativeBridge.nativeRedefineClass(classChange)

        // Should be a failure — invalid class bytes
        assertTrue(
            "Invalid DEX bytes should produce Failure. Got: $result",
            result is HotReloadResult.Failure
        )
        android.util.Log.i("RedefineClassTest",
            "Expected failure: ${(result as HotReloadResult.Failure).reason}")
    }

    // ════════════════════════════════════════════════════════════════
    // Test 4: Redefine without init — error handling
    // ════════════════════════════════════════════════════════════════

    @Test
    fun redefineClass_withoutInit_returnsFailure() {
        // Shutdown first to test the not-initialized case
        NativeBridge.nativeShutdown()

        val dexBytes = DexTestHelper.readFullDexFromApk(appContext)
        assertNotNull("Failed to read classes.dex", dexBytes)

        val classChange = ClassChange(
            className = targetClassName,
            classBytes = dexBytes!!,
            timestamp = System.currentTimeMillis()
        )
        val result = NativeBridge.nativeRedefineClass(classChange)

        // Should fail because agent is not initialized
        assertTrue(
            "RedefineClass without init should fail. Got: $result",
            result is HotReloadResult.Failure
        )
        val failure = result as HotReloadResult.Failure
        android.util.Log.i("RedefineClassTest",
            "Expected failure (not initialized): reason=${failure.reason}")
        assertEquals("NOT_INITIALIZED", failure.reason)
    }
}

// ════════════════════════════════════════════════════════════════════
// Extension helpers
// ════════════════════════════════════════════════════════════════════

/**
 * Counts non-overlapping occurrences of [needle] in this ByteArray.
 */
private fun ByteArray.countOccurrencesOf(needle: ByteArray): Int {
    var count = 0
    var pos = 0
    while (pos <= size - needle.size) {
        val match = (needle.indices).all { this[pos + it] == needle[it] }
        if (match) {
            count++
            pos += needle.size
        } else {
            pos++
        }
    }
    return count
}
