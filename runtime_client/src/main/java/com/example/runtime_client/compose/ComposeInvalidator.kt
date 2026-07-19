package com.example.runtime_client.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember

/**
 * Central entry point for triggering Compose UI recomposition after
 * a successful class redefinition.
 *
 * ## How It Works
 *
 * Uses a Compose `MutableState` as a global invalidation signal. Any
 * `@Composable` function that calls [rememberHotReloadVersion] will
 * automatically recompose when [invalidateAll] is called. This leverages
 * Compose's built-in state observation mechanism — no hacks.
 *
 * ## Usage
 *
 * In your root composable or any composable that should respond to
 * hot reload:
 * ```kotlin
 * @Composable
 * fun MyScreen() {
 *     // Re-reads redefined classes when hot reload fires
 *     ComposeInvalidator.rememberHotReloadVersion()
 *     Text(HotReloadTarget().getMessage())
 * }
 * ```
 *
 * ## Relationship with Compose Runtime
 *
 * This implementation uses only public Compose APIs (`mutableLongStateOf`,
 * `remember`). It does NOT access Compose internals (SlotTable,
 * Composition, Recomposer), ensuring forward compatibility.
 */
object ComposeInvalidator {

    private const val TAG = "HotReload:ComposeInvalidator"

    /**
     * Internal invalidation counter. Incremented on each [invalidateAll] call.
     * Any composable observing this state will recompose.
     */
    private val invalidationCounter = mutableLongStateOf(0L)

    /**
     * Triggers recomposition of all active Compose UI trees that observe
     * [rememberHotReloadVersion].
     *
     * Called by [HotReloadManager][com.example.runtime_client.core.HotReloadManager]
     * AFTER successful class redefinition, ensuring Composables read
     * the newly redefined class bytecode.
     */
    fun invalidateAll() {
        invalidationCounter.longValue = System.nanoTime()
        android.util.Log.d(TAG, "invalidateAll() — counter updated to ${invalidationCounter.longValue}")
    }

    /**
     * Triggers recomposition for a specific set of changed classes.
     *
     * Currently delegates to [invalidateAll]. Future optimization will
     * use class-name-to-Composition-group mapping for scoped invalidation.
     *
     * @param changedClassNames Fully qualified class names (JVM internal format)
     *                          that were redefined.
     */
    fun invalidateClasses(changedClassNames: List<String>) {
        android.util.Log.d(TAG, "invalidateClasses($changedClassNames) → delegating to invalidateAll()")
        invalidateAll()
    }

    /**
     * Returns the current invalidation version. Observing this state
     * in a composable causes recomposition when [invalidateAll] is called.
     *
     * @return The current invalidation counter value.
     */
    fun getVersion(): Long = invalidationCounter.longValue

    /**
     * Remember the current hot reload invalidation version.
     *
     * Call this in any `@Composable` that should automatically update
     * when hot reload fires. The composable will recompose whenever
     * [invalidateAll] is called.
     *
     * Usage:
     * ```kotlin
     * @Composable
     * fun Greeting() {
     *     ComposeInvalidator.rememberHotReloadVersion()
     *     Text(GreetingMessageProvider.getMessage())  // Reads redefined class
     * }
     * ```
     */
    @Composable
    fun rememberHotReloadVersion(): Long {
        val version = remember { invalidationCounter }
        return version.longValue
    }

    /**
     * Registers a [Composition][androidx.compose.runtime.Composition] for
     * future invalidation.
     *
     * With the state-based approach, explicit registration is optional.
     * Composables that call [rememberHotReloadVersion] are automatically
     * invalidated. This method is kept for backward compatibility and
     * for cases where composables cannot opt-in directly.
     *
     * @param composition The Composition to track for hot reload invalidation.
     */
    fun registerComposition(composition: Any /* androidx.compose.runtime.Composition */) {
        android.util.Log.d(TAG, "registerComposition() called — state-based invalidation active")
    }

    /**
     * Unregisters a previously registered Composition.
     *
     * @param composition The Composition to stop tracking.
     */
    fun unregisterComposition(composition: Any /* androidx.compose.runtime.Composition */) {
        android.util.Log.d(TAG, "unregisterComposition() called")
    }
}
