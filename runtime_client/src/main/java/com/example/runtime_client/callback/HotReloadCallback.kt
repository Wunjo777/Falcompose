package com.example.runtime_client.callback

import com.example.runtime_client.model.HotReloadState
import com.example.runtime_client.model.Patch

/**
 * Callback interface for observing Hot Reload runtime events.
 *
 * All methods are called on the main thread unless otherwise documented.
 * Implementations must return quickly — delegate heavy work to a background
 * coroutine or thread.
 *
 * Usage:
 * ```kotlin
 * HotReload.init(context, config, object : HotReloadCallback {
 *     override fun onStateChanged(oldState: HotReloadState, newState: HotReloadState) {
 *         updateUI(newState)
 *     }
 *     override fun onPatchApplied(patch: Patch) {
 *         Log.d("HotReload", "Patch ${patch.id} applied")
 *     }
 *     override fun onError(error: HotReloadResult.Failure) {
 *         showErrorDialog(error.message)
 *     }
 * })
 * ```
 *
 * All methods have empty default implementations — override only what you need.
 */
interface HotReloadCallback {

    /**
     * Called when the runtime state transitions.
     *
     * Useful for updating debug overlays, state indicators, or logging.
     *
     * @param oldState Previous state before the transition.
     * @param newState Current state after the transition.
     */
    fun onStateChanged(oldState: HotReloadState, newState: HotReloadState) {}

    /**
     * Called after a patch has been successfully applied.
     *
     * This includes both class redefinition and Compose invalidation.
     * At this point, the UI should already reflect the updated code.
     *
     * @param patch The patch that was applied.
     * @param durationMs Wall-clock time from patch receipt to recomposition complete.
     */
    fun onPatchApplied(patch: Patch, durationMs: Long) {}

    /**
     * Called when a patch application fails.
     *
     * The runtime remains in [HotReloadState.Ready] state after a failed patch.
     * Subsequent patches can still be applied.
     *
     * @param result Failure details including error code and message.
     * @param patch The patch that failed, or null if the failure is not patch-specific.
     */
    fun onPatchFailed(result: com.example.runtime_client.model.HotReloadResult.Failure, patch: Patch?) {}

    /**
     * Called when an unrecoverable runtime error occurs.
     *
     * The runtime transitions to [HotReloadState.Error].
     * Further patches will be rejected until [com.example.runtime_client.HotReload.shutdown]
     * followed by [com.example.runtime_client.HotReload.init] is called.
     *
     * @param result Failure details.
     */
    fun onError(result: com.example.runtime_client.model.HotReloadResult.Failure) {}
}
