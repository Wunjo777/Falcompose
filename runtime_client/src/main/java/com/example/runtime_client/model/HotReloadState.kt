package com.example.runtime_client.model

/**
 * Represents the current state of the Hot Reload runtime.
 *
 * State transitions follow this flow:
 * ```
 * Uninitialized → Initializing → Ready → Applying → Ready
 *                              ↘ Error
 * Ready → ShuttingDown → Shutdown
 * ```
 *
 * Thread-safety: All state transitions are managed by [HotReloadManager][com.example.runtime_client.core.HotReloadManager]
 * under an internal lock. External callers receive immutable state snapshots.
 */
enum class HotReloadState {
    /**
     * SDK not yet initialized.
     * [com.example.runtime_client.HotReload.init] has not been called,
     * or [com.example.runtime_client.HotReload.shutdown] has completed.
     */
    Uninitialized,

    /**
     * Initialization in progress.
     * Native library is being loaded, JVMTI agent is being attached.
     * No patches can be applied in this state.
     */
    Initializing,

    /**
     * Runtime is ready to accept and apply patches.
     * This is the normal operating state after successful initialization.
     */
    Ready,

    /**
     * A patch is currently being applied.
     * Class redefinition and Compose invalidation are in progress.
     * Concurrent patch requests are queued or rejected based on [HotReloadConfig.allowConcurrentPatches][com.example.runtime_client.core.HotReloadConfig.allowConcurrentPatches].
     */
    Applying,

    /**
     * Shutdown in progress.
     * Native resources are being released, callbacks are being unregistered.
     */
    ShuttingDown,

    /**
     * Terminal state after [com.example.runtime_client.HotReload.shutdown] completes.
     * To re-enable hot reload, call [com.example.runtime_client.HotReload.init] again.
     */
    Shutdown,

    /**
     * An unrecoverable error occurred.
     * Details available via [HotReloadCallback.onError][com.example.runtime_client.callback.HotReloadCallback.onError].
     * Call [com.example.runtime_client.HotReload.shutdown] then [com.example.runtime_client.HotReload.init] to recover.
     */
    Error
}
