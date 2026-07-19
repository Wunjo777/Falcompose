// Copyright 2026 Falcompose Project. All rights reserved.
//
// Agent — Top-level native coordinator for the HotReload system.
//
// Owns the full native lifecycle. Sits between the JNI bridge and the
// individual managers (JVMTIManager today; ClassRedefiner, PatchManager,
// etc. in future phases). JNI functions call Agent; Agent delegates to
// the appropriate subsystem.
//
// Phase 1 (current):
//   - Pass-through to JVMTIManager for init / shutdown / diagnostics.
//   - Establishes the singleton + delegation pattern Phase 2 slots into.
//
// Phase 2+ (planned):
//   - Patch queue ordering and deduplication.
//   - Class redefinition orchestration (RedefineClasses / RetransformClasses).
//   - Compose invalidation coordination with the Kotlin layer.
//   - Error recovery and rollback.
//
// Lifecycle:
//   - Created by first call to GetInstance() (Meyer's singleton, C++11 thread-safe).
//   - Destroyed at process exit.
//   - Never copied, never moved.

#ifndef RUNTIME_AGENT_AGENT_AGENT_H_
#define RUNTIME_AGENT_AGENT_AGENT_H_

#include <string>

#include "jvmti/jvmti_manager.h"

namespace hotreload {
namespace agent {

class Agent {
 public:
  // Returns the single process-wide Agent instance.
  // Thread-safe first construction (C++11 static local init).
  static Agent& GetInstance();

  // Not copyable, not movable — single instance per process.
  Agent(const Agent&) = delete;
  Agent& operator=(const Agent&) = delete;
  Agent(Agent&&) = delete;
  Agent& operator=(Agent&&) = delete;

  // --- Lifecycle (delegates to JVMTIManager in Phase 1) ---

  // Forwards JavaVM to JVMTIManager. Must be called exactly once from
  // JNI_OnLoad before Initialize().
  void OnLoad(JavaVM* jvm);

  // Initializes the JVMTI agent. Must call OnLoad() first.
  // Returns kSuccess (0) on success, negative error code on failure.
  jvmti::JvmtiErrorCode Initialize();

  // Shuts down all native subsystems. Idempotent.
  void Shutdown();

  // --- Diagnostics (delegates to JVMTIManager in Phase 1) ---

  // True if the current runtime can support JVMTI-based hot reload.
  bool IsSupported() const;

  // Multi-line diagnostic string for debugging / issue reports.
  std::string GetDiagnostics() const;

  // --- Phase 2: Class Redefinition ---

  // Redefines a single class. Delegates to JVMTIManager::RedefineClass().
  // Returns kSuccess on success, negative error code on failure.
  jvmti::JvmtiErrorCode RedefineClass(const std::string& class_name,
                                      const unsigned char* class_bytes,
                                      jint class_bytes_len);

 private:
  Agent() = default;
  ~Agent() = default;

  // Reference to the JVMTI manager singleton.
  // Convenience; always resolves to JVMTIManager::GetInstance().
  jvmti::JVMTIManager& jvmti_manager_ = jvmti::JVMTIManager::GetInstance();
};

}  // namespace agent
}  // namespace hotreload

#endif  // RUNTIME_AGENT_AGENT_AGENT_H_
