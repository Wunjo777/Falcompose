// Copyright 2026 Falcompose Project. All rights reserved.
//
// jni_bridge.cpp — JNI layer for HotReload Agent.
//
// ==========================================================================
// ARCHITECTURAL RULE: ZERO BUSINESS LOGIC IN THIS FILE.
// ==========================================================================
//
// Every JNI function follows the exact same pattern:
//   1. Convert JNI parameters to native C++ types (if any).
//   2. Delegate to Agent (or JVMTIManager for setup).
//   3. Convert the native result back to a JNI return value.
//
// No capability checks, no state decisions, no logging policy — those
// belong in Agent and JVMTIManager. This file is a mechanical translation
// layer, nothing more.
//
// ==========================================================================
// REGISTRATION METHOD: RegisterNatives (dynamic)
// ==========================================================================
//
// We use RegisterNatives instead of the standard JNI naming convention
// (Java_com_example_...) because:
//   - It decouples the C++ function names from the Kotlin package names.
//   - It makes the mapping table explicit and greppable.
//   - It avoids C++ name-mangling surprises when the Kotlin side moves.
//
// The method table (g_methods[]) is registered in JNI_OnLoad.
//
// ==========================================================================
// PHASE 2 TODO LIST (do NOT implement now):
// ==========================================================================
//   - TODO(Phase 2): nativeRedefineClass — wire to Agent::RedefineClass().
//   - TODO(Phase 2): ClassFileLoadHook — register JVMTI callback.
//   - TODO(Phase 2): RetransformClasses — agent-driven retransform.
//   - TODO(Phase 2): Socket listener — receive patches from tooling server.
//   - TODO(Phase 2): Patch apply — deserialize, validate, apply, report.
//   - TODO(Phase 2): Compose invalidation — notify ComposeInvalidator.
//   - TODO(Phase 2): DEX / ClassLoader — multi-DEX class lookup.
//   - TODO(Phase 2): Return HotReloadResult objects instead of bare jint.
// ==========================================================================

#include <jni.h>
#include <cstring>

#include "agent/agent.h"
#include "jvmti/jvmti_manager.h"
#include "util/logger.h"

// Shorthand for the namespaces used throughout this file.
using hotreload::agent::Agent;
using hotreload::jvmti::JVMTIManager;
using hotreload::jvmti::JvmtiErrorCode;

// =========================================================================
// JNI native method implementations
// =========================================================================

// --- nativeInit -----------------------------------------------------------
// Kotlin: external fun nativeInit(): Int
// Returns 0 on success, negative error code on failure.
static jint jni_nativeInit(JNIEnv* /*env*/, jobject /*thiz*/) {
  LOGI("JNI: nativeInit() called");
  JvmtiErrorCode result = Agent::GetInstance().Initialize();
  if (result != JvmtiErrorCode::kSuccess) {
    LOGE("JNI: nativeInit() failed with error %d",
         static_cast<int32_t>(result));
  }
  return static_cast<jint>(result);
}

// --- nativeShutdown -------------------------------------------------------
// Kotlin: external fun nativeShutdown()
// Idempotent; safe to call any number of times.
static void jni_nativeShutdown(JNIEnv* /*env*/, jobject /*thiz*/) {
  LOGI("JNI: nativeShutdown() called");
  Agent::GetInstance().Shutdown();
}

// --- nativeRedefineClass --------------------------------------------------
// Kotlin: external fun nativeRedefineClass(…): Int
//
// PHASE 1: STUB — always returns kErrorNotSupported.
// Phase 2 will deserialize the ClassChange, locate the target class,
// and call jvmtiEnv->RedefineClasses().
static jint jni_nativeRedefineClass(JNIEnv* /*env*/, jobject /*thiz*/
                                    /*, jobject class_change — Phase 2 */) {
  LOGW("JNI: nativeRedefineClass() called — NOT IMPLEMENTED (Phase 2)");
  // TODO(Phase 2): Implement class redefinition.
  //   1. Extract className and classBytes from the ClassChange object.
  //   2. Find the class via JVMTI or JNI.
  //   3. Call jvmti_env->RedefineClasses().
  //   4. Return result code.
  return static_cast<jint>(JvmtiErrorCode::kErrorNotSupported);
}

// --- nativeIsSupported ----------------------------------------------------
// Kotlin: external fun nativeIsSupported(): Boolean
// Returns JNI_TRUE if the runtime likely supports JVMTI-based hot reload.
static jboolean jni_nativeIsSupported(JNIEnv* /*env*/, jobject /*thiz*/) {
  LOGD("JNI: nativeIsSupported() called");
  bool supported = Agent::GetInstance().IsSupported();
  return supported ? JNI_TRUE : JNI_FALSE;
}

// --- nativeGetDiagnostics -------------------------------------------------
// Kotlin: external fun nativeGetDiagnostics(): String
// Returns a multi-line diagnostic dump. Caller must free the returned jstring.
static jstring jni_nativeGetDiagnostics(JNIEnv* env, jobject /*thiz*/) {
  LOGD("JNI: nativeGetDiagnostics() called");
  std::string diag = Agent::GetInstance().GetDiagnostics();
  return env->NewStringUTF(diag.c_str());
}

// =========================================================================
// Method table for RegisterNatives
// =========================================================================
//
// Each entry maps a Kotlin method name + JNI type signature to a C++
// function pointer. The signatures use JNI field descriptors:
//   I  = jint
//   Z  = jboolean
//   V  = void
//   Ljava/lang/String; = jstring
//
// If the Kotlin signatures change (e.g., nativeInit starts returning
// HotReloadResult instead of Int), update the descriptor strings here.

static JNINativeMethod g_methods[] = {
    {"nativeInit",           "()I",                 reinterpret_cast<void*>(jni_nativeInit)},
    {"nativeShutdown",       "()V",                 reinterpret_cast<void*>(jni_nativeShutdown)},
    {"nativeRedefineClass",  "()I",                 reinterpret_cast<void*>(jni_nativeRedefineClass)},
    {"nativeIsSupported",    "()Z",                 reinterpret_cast<void*>(jni_nativeIsSupported)},
    {"nativeGetDiagnostics", "()Ljava/lang/String;", reinterpret_cast<void*>(jni_nativeGetDiagnostics)},
};

static constexpr int kMethodCount =
    sizeof(g_methods) / sizeof(JNINativeMethod);

// =========================================================================
// JNI_OnLoad — Entry point when System.loadLibrary() is called.
// =========================================================================
//
// Called exactly once by the ART runtime when the shared library is loaded.
// This is the earliest point at which native code can execute.
//
// Responsibilities:
//   1. Save the JavaVM pointer for later JVMTI initialization.
//   2. Register all native method implementations via RegisterNatives.
//
// If this function returns JNI_ERR, the library load fails and a
// java.lang.UnsatisfiedLinkError is thrown.

jint JNI_OnLoad(JavaVM* vm, void* /*reserved*/) {
  LOGI("JNI_OnLoad: HotReload Agent native library loading...");

  // --- Validate JavaVM ---
  if (vm == nullptr) {
    // Cannot log here (logger may not be initialized), but this should
    // never happen in a correct ART runtime.
    return JNI_ERR;
  }

  // --- Step 1: Store JavaVM for later JVMTI init ---
  JVMTIManager::GetInstance().SetJavaVm(vm);

  // --- Step 2: Obtain JNIEnv for RegisterNatives ---
  JNIEnv* env = nullptr;
  jint get_env_result = vm->GetEnv(reinterpret_cast<void**>(&env),
                                    JNI_VERSION_1_6);
  if (get_env_result != JNI_OK || env == nullptr) {
    LOGE("JNI_OnLoad: GetEnv(JNI_VERSION_1_6) failed: result=%d",
         get_env_result);
    return JNI_ERR;
  }

  // --- Step 3: Register native methods ---
  //
  // FindClass locates the Kotlin object that declares the `external fun`
  // declarations. This class must be on the classpath at library-load time
  // (it is, since NativeBridge lives in :runtime_client which depends on
  // this library's .so).
  jclass native_bridge_class =
      env->FindClass("com/example/runtime_client/bridge/NativeBridge");
  if (native_bridge_class == nullptr) {
    LOGE("JNI_OnLoad: FindClass(NativeBridge) failed — class not found. "
         "Check that :runtime_client is on the classpath.");
    // Clear any pending JNI exception so we can return cleanly.
    if (env->ExceptionCheck()) {
      env->ExceptionDescribe();
      env->ExceptionClear();
    }
    return JNI_ERR;
  }

  jint register_result = env->RegisterNatives(native_bridge_class,
                                               g_methods, kMethodCount);
  if (register_result != JNI_OK) {
    LOGE("JNI_OnLoad: RegisterNatives failed: result=%d", register_result);
    if (env->ExceptionCheck()) {
      env->ExceptionDescribe();
      env->ExceptionClear();
    }
    return JNI_ERR;
  }

  LOGI("JNI_OnLoad: %d native methods registered successfully for "
       "com.example.runtime_client.bridge.NativeBridge", kMethodCount);
  LOGI("JNI_OnLoad: HotReload Agent native library loaded — ready.");

  return JNI_VERSION_1_6;
}

// =========================================================================
// JNI_OnUnload — Called when the library is unloaded (process exit).
// =========================================================================
//
// Phased as an idempotent cleanup hook. Ensures all native resources
// are released even if the Kotlin layer forgets to call nativeShutdown().

void JNI_OnUnload(JavaVM* /*vm*/, void* /*reserved*/) {
  LOGI("JNI_OnUnload: cleaning up...");
  JVMTIManager::GetInstance().Shutdown();
  LOGI("JNI_OnUnload: cleanup complete");
}
