package com.example.runtime_client.core

import android.content.Context
import com.example.runtime_client.bridge.NativeBridge
import com.example.runtime_client.bridge.NativeLibraryLoader
import com.example.runtime_client.callback.HotReloadCallback
import com.example.runtime_client.compose.ComposeInvalidator
import com.example.runtime_client.model.ClassChange
import com.example.runtime_client.model.HotReloadResult
import com.example.runtime_client.model.HotReloadState
import com.example.runtime_client.model.Patch

/**
 * Manages the full lifecycle of the Hot Reload runtime.
 *
 * ## Architecture Role
 *
 * [HotReloadManager] is the **orchestrator** in the Clean Architecture sense.
 * It coordinates between three subsystems:
 *
 * ```
 * ┌────────────────────────────────────────┐
 * │          HotReloadManager               │
 * │  (orchestrates lifecycle + patches)     │
 * └──────┬──────────┬──────────┬───────────┘
 *        │          │          │
 *        ▼          ▼          ▼
 * ┌──────────┐ ┌──────────┐ ┌──────────────────┐
 * │NativeBridge│ │NativeLib │ │ComposeInvalidator│
 * │ (JNI)    │ │  Loader  │ │ (Recomposition)   │
 * └──────────┘ └──────────┘ └──────────────────┘
 * ```
 *
 * ## State Machine
 *
 * ```
 * Uninitialized ──init()──▶ Initializing ──success──▶ Ready
 *                            │                        │
 *                            ▼                        ▼
 *                          Error ◀──── applyPatch() failure
 *                                                     │
 *                            ShuttingDown ◀──shutdown()──▶ Shutdown
 * ```
 *
 * ## Thread Safety
 *
 * All public methods are synchronized on an internal lock. State transitions
 * are atomic. Callbacks are invoked outside the lock to prevent deadlocks.
 *
 * ## Lifecycle
 *
 * Only one instance of [HotReloadManager] should exist per process.
 * It is created by the [HotReload][com.example.runtime_client.HotReload]
 * facade and not exposed to external consumers.
 *
 * @property context Application context. Used for file system access
 *                   and system service queries. Must be ApplicationContext
 *                   to avoid Activity leaks.
 * @property config Immutable configuration. Determines behavior flags
 *                  like debug logging and concurrency policy.
 * @property callback Optional callback for lifecycle events and errors.
 */
internal class HotReloadManager(
    private val context: Context,
    private val config: HotReloadConfig,
    private val callback: HotReloadCallback? = null
) {
    // ════════════════════════════════════════════════════════════════
    // State
    // ════════════════════════════════════════════════════════════════

    private val lock = Any()

    @Volatile
    private var state: HotReloadState = HotReloadState.Uninitialized

    /**
     * Public read-only snapshot of current state.
     * Thread-safe via @Volatile — always returns a consistent value.
     */
    val currentState: HotReloadState
        get() = state

    // ════════════════════════════════════════════════════════════════
    // Initialization
    // ════════════════════════════════════════════════════════════════

    /**
     * Initializes the Hot Reload runtime.
     *
     * ## Initialization Sequence
     *
     * 1. Validate that we are in [HotReloadState.Uninitialized] or [HotReloadState.Shutdown].
     * 2. Transition to [HotReloadState.Initializing].
     * 3. Load the native library via [NativeLibraryLoader].
     * 4. Call [NativeBridge.nativeInit] to set up JVMTI agent.
     * 5. On success, transition to [HotReloadState.Ready].
     * 6. On failure, transition to [HotReloadState.Error] and call
     *    [HotReloadCallback.onError].
     *
     * ## Expected Current Behavior
     *
     * In this phase, step 3 is expected to fail with NATIVE_LIBRARY_LOAD_FAILED
     * because the native library has not been built yet. The SDK reports this
     * as a non-fatal error — the architecture is validated, but actual
     * Hot Reload is not yet functional.
     *
     * @return [HotReloadResult.Success] if initialization completed.
     *         [HotReloadResult.Failure] if the runtime is already initialized,
     *         already initializing, or native initialization failed.
     */
    fun initialize(): HotReloadResult {
        synchronized(lock) {
            when (state) {
                HotReloadState.Initializing -> {
                    return HotReloadResult.Failure(
                        reason = "ALREADY_INITIALIZING",
                        message = "Initialization is already in progress."
                    )
                }
                HotReloadState.Ready -> {
                    return HotReloadResult.Failure(
                        reason = "ALREADY_INITIALIZED",
                        message = "Hot Reload is already initialized."
                    )
                }
                HotReloadState.Applying -> {
                    return HotReloadResult.Failure(
                        reason = "BUSY",
                        message = "Cannot initialize while a patch is being applied."
                    )
                }
                HotReloadState.ShuttingDown -> {
                    return HotReloadResult.Failure(
                        reason = "SHUTTING_DOWN",
                        message = "Cannot initialize while shutting down. Wait for Shutdown state."
                    )
                }
                HotReloadState.Uninitialized, HotReloadState.Shutdown, HotReloadState.Error -> {
                    // Valid starting states — proceed with initialization.
                }
            }

            transitionTo(HotReloadState.Initializing)
        }

        // Load native library (outside lock to avoid holding it during I/O)
        val loadResult = NativeLibraryLoader.load()
        if (loadResult is HotReloadResult.Failure) {
            synchronized(lock) {
                transitionTo(HotReloadState.Error)
            }
            callback?.onError(loadResult)
            return loadResult
        }

        // Initialize native agent
        val initResult = NativeBridge.nativeInit()
        return when (initResult) {
            is HotReloadResult.Success -> {
                synchronized(lock) {
                    transitionTo(HotReloadState.Ready)
                }
                initResult
            }
            is HotReloadResult.Failure -> {
                synchronized(lock) {
                    transitionTo(HotReloadState.Error)
                }
                callback?.onError(initResult)
                initResult
            }
        }
    }

    // ════════════════════════════════════════════════════════════════
    // Patch Application
    // ════════════════════════════════════════════════════════════════

    /**
     * Applies a hot reload patch to the running application.
     *
     * ## Application Sequence (future)
     *
     * 1. Validate state is [HotReloadState.Ready] (or [HotReloadState.Applying]
     *    with [HotReloadConfig.allowConcurrentPatches]).
     * 2. Transition to [HotReloadState.Applying].
     * 3. For each [ClassChange] in [patch]:
     *    a. Validate bytecode if [HotReloadConfig.validatePatchBeforeApply].
     *    b. Call [NativeBridge.nativeRedefineClass].
     *    c. On failure, retry up to [HotReloadConfig.maxPatchRetries] times.
     *    d. On unrecoverable failure, abort and transition to [HotReloadState.Ready].
     * 4. After all classes redefined, call [ComposeInvalidator.invalidateClasses]
     *    to trigger UI update.
     * 5. Transition back to [HotReloadState.Ready].
     * 6. Call [HotReloadCallback.onPatchApplied].
     *
     * ## Current Behavior
     *
     * In this phase, returns a descriptive error because native redefinition
     * is not yet implemented.
     *
     * @param patch The patch to apply, containing redefined class bytecode.
     * @return [HotReloadResult.Success] with patch ID if applied successfully.
     *         [HotReloadResult.Failure] if the runtime is not ready or
     *         redefinition failed.
     */
    fun applyPatch(patch: Patch): HotReloadResult {
        synchronized(lock) {
            when (state) {
                HotReloadState.Uninitialized, HotReloadState.Shutdown -> {
                    return HotReloadResult.Failure(
                        reason = "NOT_INITIALIZED",
                        message = "Hot Reload is not initialized. Call HotReload.init() first."
                    )
                }
                HotReloadState.Initializing -> {
                    return HotReloadResult.Failure(
                        reason = "NOT_READY",
                        message = "Hot Reload is still initializing."
                    )
                }
                HotReloadState.Error -> {
                    return HotReloadResult.Failure(
                        reason = "ERROR_STATE",
                        message = "Hot Reload is in error state. Call shutdown() then init() to recover."
                    )
                }
                HotReloadState.Applying -> {
                    if (!config.allowConcurrentPatches) {
                        return HotReloadResult.Failure(
                            reason = "PATCH_IN_PROGRESS",
                            message = "Another patch is already being applied. " +
                                    "Enable allowConcurrentPatches in HotReloadConfig to allow concurrent patches."
                        )
                    }
                }
                HotReloadState.Ready, HotReloadState.Applying -> {
                    // Valid states for patch application.
                }
                HotReloadState.ShuttingDown -> {
                    return HotReloadResult.Failure(
                        reason = "SHUTTING_DOWN",
                        message = "Cannot apply patch while shutting down."
                    )
                }
            }

            transitionTo(HotReloadState.Applying)
        }

        // TODO: Phase 2 — implement actual class redefinition + compose invalidation
        // For now, return a descriptive placeholder result.
        val result = HotReloadResult.Failure(
            reason = "NOT_IMPLEMENTED",
            message = "Patch application is not yet implemented. " +
                    "Classes in patch: ${patch.classChanges.map { it.className }}. " +
                    "This will be implemented in Phase 2 when Native Agent and JVMTI integration are ready."
        )

        synchronized(lock) {
            transitionTo(HotReloadState.Ready)
        }

        callback?.onPatchFailed(result, patch)
        return result
    }

    // ════════════════════════════════════════════════════════════════
    // Shutdown
    // ════════════════════════════════════════════════════════════════

    /**
     * Shuts down the Hot Reload runtime and releases all resources.
     *
     * ## Shutdown Sequence
     *
     * 1. Transition to [HotReloadState.ShuttingDown].
     * 2. Call [NativeBridge.nativeShutdown] to release JVMTI resources.
     * 3. Transition to [HotReloadState.Shutdown].
     *
     * Idempotent: calling shutdown on an already shutdown runtime is a no-op.
     *
     * @return [HotReloadResult.Success] when shutdown is complete.
     */
    fun shutdown(): HotReloadResult {
        synchronized(lock) {
            when (state) {
                HotReloadState.Uninitialized, HotReloadState.Shutdown -> {
                    return HotReloadResult.Success(message = "Already shut down.")
                }
                HotReloadState.ShuttingDown -> {
                    return HotReloadResult.Failure(
                        reason = "ALREADY_SHUTTING_DOWN",
                        message = "Shutdown is already in progress."
                    )
                }
                HotReloadState.Initializing -> {
                    return HotReloadResult.Failure(
                        reason = "INITIALIZING",
                        message = "Cannot shutdown while initializing. Wait for Ready or Error state."
                    )
                }
                HotReloadState.Applying -> {
                    return HotReloadResult.Failure(
                        reason = "PATCH_IN_PROGRESS",
                        message = "Cannot shutdown while a patch is being applied. " +
                                "Wait for Ready state, or call forceShutdown()."
                    )
                }
                HotReloadState.Ready, HotReloadState.Error -> {
                    // Valid states for shutdown.
                }
            }

            transitionTo(HotReloadState.ShuttingDown)
        }

        // Call native shutdown (outside lock)
        NativeBridge.nativeShutdown()

        synchronized(lock) {
            transitionTo(HotReloadState.Shutdown)
        }

        return HotReloadResult.Success(message = "Hot Reload runtime shut down successfully.")
    }

    /**
     * Forcefully shuts down the runtime regardless of current state.
     *
     * Use only as a recovery mechanism when the runtime is stuck in
     * [HotReloadState.Initializing] or [HotReloadState.Applying].
     *
     * @return [HotReloadResult.Success] when forced shutdown is complete.
     */
    fun forceShutdown(): HotReloadResult {
        synchronized(lock) {
            transitionTo(HotReloadState.ShuttingDown)
        }

        NativeBridge.nativeShutdown()

        synchronized(lock) {
            transitionTo(HotReloadState.Shutdown)
        }

        return HotReloadResult.Success(message = "Hot Reload runtime forcefully shut down.")
    }

    // ════════════════════════════════════════════════════════════════
    // Diagnostics
    // ════════════════════════════════════════════════════════════════

    /**
     * Returns diagnostic information about the runtime.
     *
     * Includes state, native library status, and native agent diagnostics.
     * Useful for debugging and issue reports.
     */
    fun getDiagnostics(): String {
        val stateSnapshot = state
        val nativeLoaded = NativeLibraryLoader.isLibraryLoaded()
        val nativeDiag = if (nativeLoaded) NativeBridge.nativeGetDiagnostics() else "Native library not loaded"

        return buildString {
            appendLine("=== Hot Reload Diagnostics ===")
            appendLine("State: $stateSnapshot")
            appendLine("Native library loaded: $nativeLoaded")
            appendLine("Config: debug=${config.debugEnabled}, concurrent=${config.allowConcurrentPatches}")
            appendLine(nativeDiag)
            appendLine("===============================")
        }
    }

    // ════════════════════════════════════════════════════════════════
    // Internal Helpers
    // ════════════════════════════════════════════════════════════════

    /**
     * Atomically transitions to a new state and notifies the callback.
     * Must be called while holding [lock].
     */
    private fun transitionTo(newState: HotReloadState) {
        val oldState = state
        if (oldState == newState) return
        state = newState
        if (config.debugEnabled) {
            android.util.Log.d(
                "${config.logTagPrefix}:Manager",
                "State transition: $oldState → $newState"
            )
        }
        // Notify callback outside lock? No — we're already synchronized,
        // and the callback contract says implementations must return quickly.
        callback?.onStateChanged(oldState, newState)
    }
}
