package com.example.runtime_client.bridge

import com.example.runtime_client.model.HotReloadResult

/**
 * Handles loading of the native JVMTI agent library.
 *
 * ## Why a separate loader?
 *
 * Loading a native library on Android involves multiple concerns
 * that should not pollute [NativeBridge] or [HotReloadManager][com.example.runtime_client.core.HotReloadManager]:
 *
 * 1. **Error classification**: Distinguishing "library not found" from
 *    "wrong ABI" from "linker error" — each requires different handling.
 * 2. **Fallback behavior**: The native library ships as a separate artifact.
 *    If it's not bundled, the SDK should degrade gracefully (log warning,
 *    report unsupported) rather than crashing.
 * 3. **ABI detection**: Android devices use arm64-v8a, armeabi-v7a, x86,
 *    or x86_64. The loader can verify the correct ABI was packaged.
 * 4. **Repeated loading protection**: `System.loadLibrary` throws if called
 *    twice for the same library. The loader tracks whether the library is
 *    already loaded.
 *
 * ## Integration with AGP
 *
 * The native library (e.g., `libhotreload_agent.so`) is built by the
 * Native Agent module (future) and packaged via Android Gradle Plugin's
 * `jniLibs` or Android App Bundles. This loader expects the library to
 * be present in the APK's native library directory.
 */
object NativeLibraryLoader {

    /**
     * Tag used for logging. All SDK logs use this tag for easy filtering.
     */
    private const val TAG = "HotReload:NativeLib"

    /**
     * Name of the native library to load.
     * Corresponds to the CMake target name `hotreload_agent` in `src/main/cpp/CMakeLists.txt`,
     * which produces `libhotreload_agent.so`.
     */
    private const val NATIVE_LIBRARY_NAME = "hotreload_agent"

    /**
     * Tracks whether the native library has been successfully loaded.
     * `System.loadLibrary` maintains its own internal tracking, but
     * we duplicate it here to avoid the overhead of catching
     * `UnsatisfiedLinkError` on every load attempt.
     */
    @Volatile
    private var isLoaded: Boolean = false

    /**
     * Loads the native library if not already loaded.
     *
     * Thread-safe. Multiple concurrent callers will all see the library
     * loaded exactly once.
     *
     * ## Failure Modes (current phase: expected to fail)
     *
     * In the current phase, no native library is built, so this method
     * is expected to return [HotReloadResult.Failure]. The SDK gracefully
     * reports this via [HotReloadCallback.onError][com.example.runtime_client.callback.HotReloadCallback.onError].
     *
     * In future phases, once `libhotreload_agent.so` is built and packaged:
     * - Success: library loaded, `isLoaded` set to true.
     * - `UnsatisfiedLinkError`: library not found in APK — wrong build variant?
     * - `UnsatisfiedLinkError` with "already loaded": internal invariant violation.
     *
     * @return [HotReloadResult.Success] if the library loaded successfully
     *         or was already loaded. [HotReloadResult.Failure] otherwise.
     */
    @Synchronized
    fun load(): HotReloadResult {
        if (isLoaded) {
            return HotReloadResult.Success(message = "Native library already loaded.")
        }

        return try {
            System.loadLibrary(NATIVE_LIBRARY_NAME)
            isLoaded = true
            HotReloadResult.Success(message = "Native library '$NATIVE_LIBRARY_NAME' loaded successfully.")
        } catch (e: UnsatisfiedLinkError) {
            HotReloadResult.Failure(
                reason = "NATIVE_LIBRARY_LOAD_FAILED",
                message = "Failed to load native library '$NATIVE_LIBRARY_NAME'. " +
                        "This is expected in the current development phase. " +
                        "The native JVMTI agent has not been implemented yet. " +
                        "Error: ${e.message}",
                cause = e
            )
        }
    }

    /**
     * Returns true if the native library has been loaded.
     */
    fun isLibraryLoaded(): Boolean = isLoaded
}
