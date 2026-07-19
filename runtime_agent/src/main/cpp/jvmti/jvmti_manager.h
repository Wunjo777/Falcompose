// Copyright 2026 Falcompose Project. All rights reserved.
//
// JVMTIManager — Sole owner of JavaVM* and jvmtiEnv* for the process.
//
// Responsibilities:
//   - Hold the borrowed JavaVM* pointer (received from JNI_OnLoad).
//   - Obtain and hold the borrowed jvmtiEnv* (via GetEnv).
//   - Negotiate JVMTI capabilities via AddCapabilities().
//   - Provide diagnostic information for troubleshooting.
//   - Release resources on shutdown.
//
// Lifecycle (happy path):
//   1. JNI_OnLoad         → SetJavaVm(jvm)
//   2. nativeInit()       → Initialize()  → GetEnv → AddCapabilities
//   3. [agent runs]       → IsInitialized() == true
//   4. nativeShutdown()   → Shutdown()
//
// Ownership semantics:
//   - JavaVM* and jvmtiEnv* are BORROWED pointers. ART creates and
//     destroys them. This class never calls delete on either pointer.
//   - The class itself is a Meyer's singleton — one instance per process,
//     constructed on first GetInstance() call, destroyed at process exit.
//
// Thread-safety:
//   - This class itself is NOT internally synchronized.
//   - The HotReload Kotlin layer enforces a state machine that serializes
//     all calls (Uninitialized → Initializing → Ready → …).
//   - Concurrent access from multiple JNI threads is prevented by design.
//
// Error handling:
//   - All fallible methods return JvmtiErrorCode (0 = success, <0 = error).
//   - On any failure in Initialize(), the manager remains uninitialized;
//     caller must not proceed with hot-reload operations.
//   - Shutdown() is always safe to call (idempotent).

#ifndef RUNTIME_AGENT_JVMTI_JVMTI_MANAGER_H_
#define RUNTIME_AGENT_JVMTI_JVMTI_MANAGER_H_

#include <jni.h>
#include "jvmti.h"

#include <string>

// Forward declarations for types used in the API.
// (jvmti.h provides jvmtiEnv, jvmtiCapabilities, etc.)

namespace hotreload {
namespace jvmti {

// ---------------------------------------------------------------------------
// JvmtiErrorCode — Standardized error codes for all native operations.
//
// Convention:
//   0               = success (maps to JvmtiErrorCode::kSuccess).
//   Negative values  = native-layer errors (this enum).
//   Positive values  = JVMTI-specified errors (JVMTI_ERROR_* constants).
//
// Callers can check `result == 0` or use the named constant.
// ---------------------------------------------------------------------------
enum class JvmtiErrorCode : int32_t {
  kSuccess = 0,

  // Native-layer errors (negative range, -1 … -99).
  kErrorJvmNotAvailable      = -1,   // No JavaVM stored; call SetJavaVm() first.
  kErrorGetEnvFailed         = -2,   // JavaVM::GetEnv() for JVMTI returned error.
  kErrorAddCapabilitiesFailed = -3,  // jvmtiEnv::AddCapabilities() rejected request.
  kErrorAlreadyInitialized   = -4,   // Initialize() called more than once.
  kErrorNotInitialized       = -5,   // Operation requires Initialize() first.
  kErrorNullJavaVm           = -6,   // SetJavaVm() received nullptr.
  kErrorNullJvmtiEnv         = -7,   // Internal: jvmti_env_ is null when it shouldn't be.
  kErrorNotSupported         = -8,   // Runtime does not support JVMTI (API < 26, etc.).

  // Phase 2: Redefinition-specific errors.
  kErrorClassNotFound         = -10,  // Target class not found by JVMTI/JNI.
  kErrorRedefinitionFailed    = -11,  // jvmtiEnv->RedefineClasses() returned error.
  kErrorInvalidClassBytes     = -12,  // class_bytes is null or zero-length.
  kErrorRedefineNotSupported  = -13,  // can_redefine_classes capability not available.

  kErrorInternal              = -99, // Catch-all for unexpected states.
};

// ---------------------------------------------------------------------------
// JVMTIManager
// ---------------------------------------------------------------------------
class JVMTIManager {
 public:
  // --- Singleton access ---
  //
  // Returns the single process-wide instance.
  // Meyer's singleton: constructed exactly once (C++11 §6.7 [stmt.dcl] ¶4
  // guarantees thread-safe initialization of block-scoped statics).
  static JVMTIManager& GetInstance();

  // Not copyable, not movable — single instance enforced at compile time.
  JVMTIManager(const JVMTIManager&) = delete;
  JVMTIManager& operator=(const JVMTIManager&) = delete;
  JVMTIManager(JVMTIManager&&) = delete;
  JVMTIManager& operator=(JVMTIManager&&) = delete;

  // --- Setup ---

  // Stores the JavaVM pointer received from JNI_OnLoad.
  // MUST be called exactly once, before Initialize().
  // Parameter `jvm` must not be nullptr.
  // Lifecycle: jvm is owned by ART; this class borrows the pointer
  // for the duration of the process.
  void SetJavaVm(JavaVM* jvm);

  // --- Initialization ---

  // Initializes the JVMTI environment.
  //
  // Precondition: SetJavaVm() has been called with a valid JavaVM*.
  //
  // Steps:
  //   1. Calls java_vm_->GetEnv() with JVMTI_VERSION_1_2 to obtain
  //      the jvmtiEnv* interface pointer.
  //   2. If GetEnv() fails, logs the error, returns kErrorGetEnvFailed
  //      immediately — no further work is performed.
  //   3. Calls AddCapabilities() to request the minimal Phase-1 capability
  //      set. See AddCapabilities() documentation for rationale.
  //   4. If AddCapabilities() fails, logs the error, resets jvmti_env_
  //      to nullptr, and returns kErrorAddCapabilitiesFailed.
  //   5. Marks the manager as initialized.
  //
  // Returns kSuccess (0) on success, negative error code on failure.
  JvmtiErrorCode Initialize();

  // --- Shutdown ---

  // Releases JVMTI resources and resets state.
  //
  // Idempotent — safe to call any number of times.
  // Post-condition: initialized_ == false, jvmti_env_ == nullptr.
  // Note: JavaVM* is intentionally NOT cleared — it may be needed
  // for diagnostics even after shutdown.
  //
  // TODO(Phase 2): Call jvmti_env_->DisposeEnvironment() if we created
  // a separate environment. Currently the env is obtained via GetEnv()
  // which returns a borrowed pointer; ART owns its lifetime.
  void Shutdown();

  // --- State queries ---

  // True if Initialize() completed successfully.
  bool IsInitialized() const { return initialized_; }

  // True if the current Android runtime likely supports JVMTI.
  //
  // Checks:
  //   - JavaVM pointer is non-null (JNI_OnLoad succeeded).
  //   - Android API level >= 26 (JVMTI was added in Oreo).
  //
  // This check is a fast pre-flight. It does NOT guarantee that
  // Initialize() will succeed — only that the platform is capable.
  bool IsSupported() const;

  // --- Phase 2: Class Redefinition ---

  // Redefines a single class using JVMTI's RedefineClasses.
  //
  // Parameters:
  //   class_name  — JVM internal format (e.g. "com/example/Foo$Bar").
  //   class_bytes — New class bytecode in DEX format.
  //   class_bytes_len — Length of class_bytes in bytes.
  //
  // Returns kSuccess on success, or an error code on failure.
  // Precondition: Initialize() must have completed successfully.
  JvmtiErrorCode RedefineClass(const std::string& class_name,
                               const unsigned char* class_bytes,
                               jint class_bytes_len);

  // --- Diagnostics ---

  // Returns a multi-line, human-readable diagnostic string suitable for
  // `adb logcat` or embedding in an issue report.
  //
  // Includes:
  //   - Android API level
  //   - JVMTI version (major.minor)
  //   - Whether JVMTI is initialized
  //   - Available JVMTI capabilities (queried live, not cached)
  //   - JavaVM and jvmtiEnv pointer status
  //
  // Safe to call at any time, even before initialization.
  std::string GetDiagnostics() const;

  // --- Accessors ---

  JavaVM* GetJavaVm() const { return java_vm_; }
  jvmtiEnv* GetJvmtiEnv() const { return jvmti_env_; }

 private:
  // Private constructor/destructor — only GetInstance() may create.
  JVMTIManager() = default;
  ~JVMTIManager() = default;

  // -----------------------------------------------------------------------
  // Capability Selection
  //
  // Phase 2: Requests can_redefine_classes for actual class redefinition.
  //
  // REQUESTED:
  //   can_access_local_variables
  //     - Basic, universally-supported capability on ART ≥ 26.
  //     - Proves the AddCapabilities() mechanism works end-to-end.
  //   can_redefine_classes
  //     - Required for RedefineClasses() — the core hot-reload operation.
  //     - Supported on ART ≥ 26 (Oreo) on standard Android builds.
  //     - Some OEM builds disable this; capability is checked at runtime.
  //
  // NOT REQUESTED (will request in future phases):
  //   can_retransform_classes     — Needed for RetransformClasses().
  //   can_generate_all_class_hook_events — Needed for ClassFileLoadHook.
  JvmtiErrorCode AddCapabilities();

  // Queries available capabilities from jvmtiEnv and logs them.
  // Used by both Initialize() (for confirmation) and GetDiagnostics()
  // (for troubleshooting). Safe to call with a valid jvmti_env_.
  void LogCapabilities() const;

  // --- Data members ---

  // Borrowed from JNI_OnLoad. Owned by ART. Never deleted by this class.
  JavaVM* java_vm_ = nullptr;

  // Borrowed from ART via GetEnv(). Owned by ART. Never deleted by this class.
  jvmtiEnv* jvmti_env_ = nullptr;

  // True after a successful Initialize() call; false after Shutdown().
  bool initialized_ = false;
};

}  // namespace jvmti
}  // namespace hotreload

#endif  // RUNTIME_AGENT_JVMTI_JVMTI_MANAGER_H_
