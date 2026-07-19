package com.example.runtime_client

import android.content.Context
import com.example.runtime_client.callback.HotReloadCallback
import com.example.runtime_client.core.HotReloadConfig
import com.example.runtime_client.core.HotReloadManager
import com.example.runtime_client.model.HotReloadResult
import com.example.runtime_client.model.HotReloadState
import com.example.runtime_client.model.Patch

/**
 * Public entry point for the Hot Reload SDK.
 *
 * ## Overview
 *
 * HotReload enables instant UI updates during Android development by
 * redefining classes at runtime using JVMTI and triggering Compose
 * recomposition — without reinstalling the APK or restarting the Activity.
 *
 * ## Quick Start
 *
 * ```kotlin
 * // In your Application.onCreate():
 * HotReload.init(
 *     context = applicationContext,
 *     config = HotReloadConfig(debugEnabled = BuildConfig.DEBUG),
 *     callback = object : HotReloadCallback {
 *         override fun onStateChanged(oldState: HotReloadState, newState: HotReloadState) {
 *             Log.d("App", "HotReload: $oldState → $newState")
 *         }
 *         override fun onPatchApplied(patch: Patch, durationMs: Long) {
 *             Log.d("App", "Patch ${patch.id} applied in ${durationMs}ms")
 *         }
 *         override fun onError(result: HotReloadResult.Failure) {
 *             Log.e("App", "HotReload error: ${result.message}")
 *         }
 *     }
 * )
 *
 * // In your Activity.onDestroy() or Application.onTerminate():
 * HotReload.shutdown()
 * ```
 *
 * ## Architecture
 *
 * [HotReload] is a **Facade** — it provides a simplified, stable API
 * over the internal subsystem:
 *
 * ```
 * ┌─────────────────────────────────────────────┐
 * │                 HotReload                    │
 * │         (Facade — public API only)           │
 * └─────────────────┬───────────────────────────┘
 *                   │ delegates to
 *                   ▼
 * ┌─────────────────────────────────────────────┐
 * │            HotReloadManager                  │
 * │        (lifecycle + orchestration)           │
 * └──────┬──────────────┬───────────────────────┘
 *        │              │
 *        ▼              ▼
 * ┌──────────────┐ ┌──────────────────────────┐
 * │ NativeBridge  │ │  ComposeInvalidator      │
 * │ (JNI/JVMTI)  │ │  (Recomposition trigger) │
 * └──────────────┘ └──────────────────────────┘
 * ```
 *
 * ## Thread Safety
 *
 * All public methods are thread-safe. State transitions are atomic.
 * Callbacks are invoked on the calling thread unless otherwise documented.
 *
 * ## Lifecycle
 *
 * The SDK is process-scoped (singleton). Each Android process that wants
 * hot reload must call [init] independently. In a typical app, this means
 * calling [init] once in `Application.onCreate()`.
 *
 * ## Current Development Phase
 *
 * **Phase 1 (current):** Architecture and API design. The SDK initializes
 * and manages state correctly, but actual class redefinition is not yet
 * implemented. The native library load is expected to fail gracefully.
 *
 * **Phase 2 (future):** Native JVMTI agent implementation enables actual
 * class redefinition.
 *
 * **Phase 3 (future):** Compose invalidation triggers real UI updates.
 */
object HotReload {

    // ════════════════════════════════════════════════════════════════
    // Internal State
    // ════════════════════════════════════════════════════════════════

    @Volatile
    private var manager: HotReloadManager? = null

    /**
     * Current state of the Hot Reload runtime.
     *
     * Returns [HotReloadState.Uninitialized] if [init] has not been called,
     * or [HotReloadState.Shutdown] after [shutdown].
     */
    val currentState: HotReloadState
        get() = manager?.currentState ?: HotReloadState.Uninitialized

    // ════════════════════════════════════════════════════════════════
    // Public API
    // ════════════════════════════════════════════════════════════════

    /**
     * Initializes the Hot Reload runtime.
     *
     * ## Requirements
     *
     * - Must be called from a thread with a Looper if [HotReloadCallback]
     *   implementations update UI.
     * - [context] must be an ApplicationContext to avoid Activity leaks.
     *   Pass `context.applicationContext` if you only have an Activity reference.
     *
     * ## Idempotency
     *
     * Calling [init] when already initialized returns a Failure with
     * reason "ALREADY_INITIALIZED". Call [shutdown] first to reset.
     *
     * ## Expected Current Behavior
     *
     * In Phase 1, this method returns [HotReloadResult.Failure] because
     * the native library does not exist yet. The SDK internally reaches
     * [HotReloadState.Error]. This validates the initialization sequence
     * works correctly.
     *
     * @param context Application context. Stored internally for file system
     *                and system service access. Must be ApplicationContext.
     * @param config Configuration options. Defaults to production-safe values.
     * @param callback Optional callback for lifecycle events. Pass null if
     *                 you don't need event notifications.
     * @return [HotReloadResult.Success] if initialization completed successfully.
     *         [HotReloadResult.Failure] with a descriptive reason on error.
     */
    @Synchronized
    fun init(
        context: Context,
        config: HotReloadConfig = HotReloadConfig(),
        callback: HotReloadCallback? = null
    ): HotReloadResult {
        val applicationContext = context.applicationContext
            ?: return HotReloadResult.Failure(
                reason = "NULL_CONTEXT",
                message = "Context.applicationContext is null. Pass a valid Application or Activity context."
            )

        val existingManager = manager
        if (existingManager != null && existingManager.currentState != HotReloadState.Shutdown) {
            return HotReloadResult.Failure(
                reason = "ALREADY_INITIALIZED",
                message = "Hot Reload is already initialized (state: ${existingManager.currentState}). " +
                        "Call shutdown() first to re-initialize."
            )
        }

        val newManager = HotReloadManager(
            context = applicationContext,
            config = config,
            callback = callback
        )

        val result = newManager.initialize()

        // Only store the manager if initialization reached a non-Uninitialized state.
        // If init fails immediately (e.g., bad state check), the manager is discarded.
        if (result is HotReloadResult.Success ||
            newManager.currentState == HotReloadState.Error) {
            manager = newManager
        }

        return result
    }

    /**
     * Applies a hot reload patch to the running application.
     *
     * ## When to Call
     *
     * This method will be called by the Patch Receiver (future component)
     * when a new patch arrives from the IDE. It is public to allow custom
     * integration scenarios (e.g., loading patches from a file for testing).
     *
     * ## Current Behavior
     *
     * In Phase 1, always returns a Failure with reason "NOT_IMPLEMENTED".
     *
     * @param patch The patch to apply, containing one or more redefined classes.
     * @return [HotReloadResult.Success] with the patch ID if applied.
     *         [HotReloadResult.Failure] with a descriptive reason on error.
     */
    fun applyPatch(patch: Patch): HotReloadResult {
        val currentManager = manager
            ?: return HotReloadResult.Failure(
                reason = "NOT_INITIALIZED",
                message = "Hot Reload is not initialized. Call HotReload.init() first."
            )
        return currentManager.applyPatch(patch)
    }

    /**
     * Gracefully shuts down the Hot Reload runtime.
     *
     * ## What Gets Released
     *
     * - JVMTI agent is detached from the JVM.
     * - Native heap allocations are freed.
     * - Callback references are cleared.
     *
     * After shutdown, call [init] again to re-enable hot reload.
     *
     * @return [HotReloadResult.Success] when shutdown is complete, or if
     *         the runtime was already shut down.
     */
    @Synchronized
    fun shutdown(): HotReloadResult {
        val currentManager = manager
            ?: return HotReloadResult.Success(message = "Not initialized, nothing to shut down.")

        val result = currentManager.shutdown()
        manager = null
        return result
    }

    /**
     * Forcefully shuts down the runtime, bypassing normal state checks.
     *
     * Use only when the runtime is stuck (e.g., initialization hangs).
     * Prefer [shutdown] for normal usage.
     *
     * @return [HotReloadResult.Success] when forced shutdown is complete.
     */
    fun forceShutdown(): HotReloadResult {
        val currentManager = manager
            ?: return HotReloadResult.Success(message = "Not initialized, nothing to shut down.")

        val result = currentManager.forceShutdown()
        manager = null
        return result
    }

    /**
     * Returns diagnostic information about the Hot Reload runtime.
     *
     * Useful for debugging, issue reports, and verifying the runtime is
     * correctly configured.
     *
     * @return Human-readable diagnostic string, or a message indicating
     *         the runtime is not initialized.
     */
    fun getDiagnostics(): String {
        val currentManager = manager
            ?: return "Hot Reload is not initialized."
        return currentManager.getDiagnostics()
    }
}
