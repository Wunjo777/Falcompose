package com.example.runtime_client.bridge

import com.example.runtime_client.model.ClassChange
import com.example.runtime_client.model.HotReloadResult

/**
 * Manages all JNI (Java Native Interface) communication with the native
 * JVMTI agent library.
 *
 * ## Design Rationale
 *
 * All `external` function declarations are centralized in this single class
 * rather than scattered across the codebase. This provides:
 *
 * - **Single point of change**: When the native API evolves (e.g., new JVMTI
 *   capabilities, ART version-specific workarounds), only this file changes.
 * - **Testability**: Java/Kotlin tests can mock NativeBridge to verify
 *   [HotReloadManager][com.example.runtime_client.core.HotReloadManager] logic
 *   without native code.
 * - **Documentation**: All JNI signatures documented in one place, serving
 *   as the contract between Java and C++ layers.
 *
 * ## Thread Safety
 *
 * Native methods may be called from any thread. The underlying native
 * implementation is responsible for its own synchronization (e.g., JVMTI
 * agent must handle concurrent RedefineClasses calls).
 *
 * ## Future Native Methods
 *
 * As the system matures, additional JNI methods will be added here:
 * - `nativeGetLoadedClasses()` → enumerate classes visible to JVMTI
 * - `nativeGetClassVersion(className: String)` → read class file version
 * - `nativeSupportsRedefinition()` → detect ART/JVMTI capabilities
 * - `nativeSetBreakpoint(className: String, line: Int)` → debugger integration
 */
object NativeBridge {

    // ════════════════════════════════════════════════════════════════
    // Lifecycle
    // ════════════════════════════════════════════════════════════════

    /**
     * Initializes the native JVMTI agent.
     *
     * Future implementation will:
     * 1. Call `JNI_GetCreatedJavaVMs` to obtain the JVM reference.
     * 2. Call `jvm->GetEnv(JVMTI_VERSION_1_2)` to obtain the JVMTI environment.
     * 3. Set JVMTI capabilities: `can_redefine_classes`, `can_retransform_classes`.
     * 4. Register JVMTI event callbacks (ClassFileLoadHook, etc.).
     *
     * @return [HotReloadResult.Success] if the agent initialized successfully.
     *         [HotReloadResult.Failure] with reason "NATIVE_INIT_FAILED" on error.
     */
    external fun nativeInit(): HotReloadResult

    /**
     * Shuts down the native JVMTI agent and releases all native resources.
     *
     * Future implementation will:
     * 1. Unregister JVMTI event callbacks.
     * 2. Release JVMTI environment reference.
     * 3. Free any native heap allocations.
     *
     * This method is idempotent — calling it multiple times is safe.
     *
     * @return [HotReloadResult.Success] if clean shutdown completed.
     */
    external fun nativeShutdown(): HotReloadResult

    // ════════════════════════════════════════════════════════════════
    // Class Redefinition (JVMTI)
    // ════════════════════════════════════════════════════════════════

    /**
     * Redefines a single class using JVMTI's `RetransformClasses` or
     * `RedefineClasses` API.
     *
     * Future implementation will:
     * 1. Convert [classChange.classBytes] from DEX to the format ART expects.
     * 2. Construct a `jvmtiClassDefinition` struct with the class name and new bytecode.
     * 3. Call `jvmtiEnv->RedefineClasses(1, &classDef)` .
     * 4. Handle ART-specific restrictions (no schema changes, no field/method removal).
     *
     * ## ART Limitations
     *
     * Android Runtime (ART) imposes stricter limits than standard JVMTI:
     * - Cannot add or remove fields
     * - Cannot add or remove methods (changing method bodies only)
     * - Cannot change class hierarchy
     * - Cannot change access flags
     * - Cannot change interfaces
     *
     * These limitations are acceptable for hot reload use cases, which
     * primarily change function/method bodies within composable functions.
     *
     * @param classChange The class to redefine with its new bytecode.
     * @return [HotReloadResult.Success] if the class was redefined.
     *         [HotReloadResult.Failure] with reason "REDEFINITION_FAILED" on error.
     */
    external fun nativeRedefineClass(classChange: ClassChange): HotReloadResult

    // ════════════════════════════════════════════════════════════════
    // Capability Detection
    // ════════════════════════════════════════════════════════════════

    /**
     * Checks whether the current device/OS supports JVMTI class redefinition.
     *
     * Future implementation will:
     * 1. Check `ro.build.version.sdk` >= 26 (JVM TI available from API 26).
     * 2. Attempt to acquire JVMTI environment.
     * 3. Check `can_redefine_classes` capability flag.
     * 4. Verify ART version is compatible (some OEMs disable JVMTI).
     *
     * @return true if the device supports JVMTI class redefinition.
     */
    external fun nativeIsSupported(): Boolean

    // ════════════════════════════════════════════════════════════════
    // Diagnostics
    // ════════════════════════════════════════════════════════════════

    /**
     * Returns diagnostic information about the native runtime.
     *
     * Future implementation will include:
     * - JVMTI version string
     * - ART version
     * - Available JVMTI capabilities
     * - Number of classes currently loaded
     *
     * @return Human-readable diagnostic string for debugging.
     */
    external fun nativeGetDiagnostics(): String
}
