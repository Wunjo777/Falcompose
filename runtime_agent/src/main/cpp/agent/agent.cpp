// Copyright 2026 Falcompose Project. All rights reserved.
//
// Agent implementation — Phase 1 thin-wrapper pass-through.
//
// Every public method delegates to the corresponding JVMTIManager method.
// No business logic lives here in Phase 1. When Phase 2 adds patch
// orchestration, this file grows the coordination logic while the JNI
// bridge and JVMTIManager stay unchanged.

#include "agent/agent.h"

#include "util/logger.h"

namespace hotreload {
namespace agent {

Agent& Agent::GetInstance() {
  static Agent instance;  // Meyer's singleton — C++11 thread-safe.
  return instance;
}

void Agent::OnLoad(JavaVM* jvm) {
  LOGI("Agent::OnLoad — registering JavaVM with JVMTIManager");
  jvmti_manager_.SetJavaVm(jvm);
}

jvmti::JvmtiErrorCode Agent::Initialize() {
  LOGI("Agent::Initialize — delegating to JVMTIManager");
  return jvmti_manager_.Initialize();
}

void Agent::Shutdown() {
  LOGI("Agent::Shutdown — delegating to JVMTIManager");
  jvmti_manager_.Shutdown();
}

bool Agent::IsSupported() const {
  return jvmti_manager_.IsSupported();
}

std::string Agent::GetDiagnostics() const {
  return jvmti_manager_.GetDiagnostics();
}

}  // namespace agent
}  // namespace hotreload
