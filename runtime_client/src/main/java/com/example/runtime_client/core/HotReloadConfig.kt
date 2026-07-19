package com.example.runtime_client.core

/**
 * Immutable configuration for the Hot Reload runtime.
 *
 * Created once at initialization time and passed to
 * [HotReload.init][com.example.runtime_client.HotReload.init].
 *
 * ## Design Principles
 *
 * 1. **Immutable**: Configuration does not change at runtime. If you need
 *    to change settings, call `shutdown()` then `init()` with new config.
 * 2. **Defaults are safe**: All properties have sensible defaults.
 *    No configuration is required for basic usage.
 * 3. **Builder pattern**: Use named parameters in Kotlin. No separate
 *    Builder class needed thanks to Kotlin data class `copy()`.
 *
 * ## Usage
 *
 * ```kotlin
 * val config = HotReloadConfig(
 *     debugEnabled = BuildConfig.DEBUG,
 *     allowConcurrentPatches = false,
 *     maxPatchRetries = 2
 * )
 * HotReload.init(context, config)
 * ```
 *
 * @property debugEnabled Enable verbose logging. Default: false.
 *                        When true, SDK emits detailed diagnostic logs
 *                        including class bytecode sizes, JVMTI return codes,
 *                        and recomposition timing.
 * @property allowConcurrentPatches If true, patches can be queued and applied
 *                        concurrently. If false, attempting to apply a patch
 *                        while one is in progress returns a Failure result.
 *                        Default: false (safer, prevents class redefinition races).
 * @property maxPatchRetries Number of times to retry a failed patch application.
 *                        Retries use exponential backoff. Default: 0 (no retries).
 *                        Useful for transient ART-internal errors that resolve
 *                        on retry.
 * @property nativeLibraryName Name of the native library to load.
 *                        Default: "hotreload_agent". Change only if you have
 *                        a custom native agent build.
 * @property validatePatchBeforeApply If true, performs bytecode verification
 *                        before passing to JVMTI. Catches malformed class files
 *                        early with a clear error message. Default: true.
 * @property logTagPrefix Prefix for all SDK log tags. Default: "HotReload".
 *                        Change to avoid tag conflicts with other libraries.
 */
data class HotReloadConfig(
    val debugEnabled: Boolean = false,
    val allowConcurrentPatches: Boolean = false,
    val maxPatchRetries: Int = 0,
    val nativeLibraryName: String = "hotreload_agent",
    val validatePatchBeforeApply: Boolean = true,
    val logTagPrefix: String = "HotReload"
) {
    init {
        require(maxPatchRetries >= 0) {
            "maxPatchRetries must be non-negative, got: $maxPatchRetries"
        }
        require(nativeLibraryName.isNotBlank()) {
            "nativeLibraryName must not be blank"
        }
        require(logTagPrefix.isNotBlank()) {
            "logTagPrefix must not be blank"
        }
    }
}
