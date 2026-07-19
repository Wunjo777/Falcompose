package com.example.runtime_agent.testfixture

/**
 * Test fixture class used to verify JVMTI class redefinition.
 *
 * This class is compiled into the test APK's classes.dex. At test runtime,
 * its DEX bytes are extracted and passed back to the JVMTI agent for
 * identity redefinition (redefining a class with its own bytes).
 *
 * ## Redefinition Test Protocol
 *
 * 1. Create instance, call [getMessage] → returns original marker.
 * 2. Read DEX bytes from APK.
 * 3. Binary-patch: replace MARKER_ORIGINAL → MARKER_PATCHED in raw bytes.
 *    (Both are same length — a safe in-place patch.)
 * 4. Call nativeRedefineClass with patched bytes.
 * 5. Create new instance, call [getMessage] → returns patched marker.
 * 6. Verify [getCounter] still works (method not affected by string patch).
 *
 * ## Key Constraints
 *
 * - No schema changes (no new/removed fields or methods).
 * - ART JVMTI only allows method body changes.
 * - Static final String constants are stored in DEX string table.
 * - Method body references to strings are by string-table index.
 */
class HotReloadTarget {

    /**
     * Distinctive marker string. Same length as [MARKER_PATCHED] so we can
     * binary-search-and-replace in the raw DEX bytes without reindexing.
     */
    fun getMessage(): String = "<<<HOT_RELOAD_MARKER>>>"

    companion object {
        /** Original marker (23 chars). */
        const val MARKER_ORIGINAL = "<<<HOT_RELOAD_MARKER>>>"

        /** Patched marker — same length as original for safe binary patch. */
        const val MARKER_PATCHED = "<<<PATCH_APPLIED_OK!>>>"

        /** Simple counter — verifies non-string methods survive redefinition. */
        private var counter: Int = 0
    }

    /**
     * Increments and returns the counter. Used to verify that redefined
     * classes retain their static field state (ART preserves static fields
     * across RedefineClasses for same-class redefinition).
     */
    fun incrementAndGet(): Int {
        counter += 1
        return counter
    }
}
