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

#include <jni.h>
#include <cstring>

#include "agent/agent.h"
#include "jni/jni_convert.h"
#include "jvmti/jvmti_manager.h"
#include "util/logger.h"

// Shorthand for the namespaces used throughout this file.
using hotreload::agent::Agent;
using hotreload::jni::NewHotReloadFailure;
using hotreload::jni::NewHotReloadSuccess;
using hotreload::jni::ParseClassChange;
using hotreload::jvmti::JVMTIManager;
using hotreload::jvmti::JvmtiErrorCode;

// =========================================================================
// JNI native method implementations
// =========================================================================

// --- nativeInit -----------------------------------------------------------
// Kotlin: external fun nativeInit(): HotReloadResult
// JNI signature: ()Lcom/example/runtime_client/model/HotReloadResult;
static jobject jni_nativeInit(JNIEnv* env, jobject /*thiz*/) {
  LOGI("JNI: nativeInit() called");
  JvmtiErrorCode result = Agent::GetInstance().Initialize();
  if (result == JvmtiErrorCode::kSuccess) {
    return NewHotReloadSuccess(env, "JVMTI agent initialized successfully.", "");
  }
  // Map error code to a readable reason string
  std::string reason = "NATIVE_INIT_FAILED";
  std::string message = "Native JVMTI agent initialization failed";
  switch (result) {
    case JvmtiErrorCode::kErrorNullJavaVm:
      message += ": JavaVM not set (JNI_OnLoad may not have run).";
      break;
    case JvmtiErrorCode::kErrorAlreadyInitialized:
      message += ": agent is already initialized.";
      break;
    case JvmtiErrorCode::kErrorGetEnvFailed:
      message += ": could not obtain JVMTI environment (device may not support JVMTI).";
      break;
    case JvmtiErrorCode::kErrorAddCapabilitiesFailed:
      message += ": failed to request JVMTI capabilities.";
      break;
    default:
      message += ": error code " + std::to_string(static_cast<int>(result)) + ".";
      break;
  }
  return NewHotReloadFailure(env, reason, message);
}

// --- nativeShutdown -------------------------------------------------------
// Kotlin: external fun nativeShutdown(): HotReloadResult
// JNI signature: ()Lcom/example/runtime_client/model/HotReloadResult;
static jobject jni_nativeShutdown(JNIEnv* env, jobject /*thiz*/) {
  LOGI("JNI: nativeShutdown() called");
  Agent::GetInstance().Shutdown();
  return NewHotReloadSuccess(env, "JVMTI agent shut down successfully.", "");
}

// --- nativeRedefineClass --------------------------------------------------
// Kotlin: external fun nativeRedefineClass(classChange: ClassChange): HotReloadResult
// JNI signature: (Lcom/example/runtime_client/model/ClassChange;)Lcom/example/runtime_client/model/HotReloadResult;
static jobject jni_nativeRedefineClass(JNIEnv* env, jobject /*thiz*/,
                                        jobject class_change) {
  LOGI("JNI: nativeRedefineClass() called");

  // --- Step 1: Parse the ClassChange object ---
  if (class_change == nullptr) {
    return NewHotReloadFailure(env, "NULL_CLASS_CHANGE",
                               "ClassChange parameter is null.");
  }

  auto parsed = ParseClassChange(env, class_change);
  if (!parsed.valid) {
    return NewHotReloadFailure(env, "PARSE_ERROR",
                               "Failed to parse ClassChange fields.");
  }

  LOGI("JNI: redefining class '%s' (%d bytes, timestamp=%lld)",
       parsed.class_name.c_str(),
       static_cast<int>(parsed.class_bytes_len),
       static_cast<long long>(parsed.timestamp));

  // --- Step 2: Pin the byte array and get raw bytes ---
  jbyte* raw_bytes = env->GetByteArrayElements(parsed.class_bytes_ref, nullptr);
  if (raw_bytes == nullptr) {
    return NewHotReloadFailure(env, "PIN_ERROR",
                               "Failed to pin classBytes array.");
  }

  // --- Step 3: Delegate to Agent ---
  JvmtiErrorCode result = Agent::GetInstance().RedefineClass(
      parsed.class_name,
      reinterpret_cast<const unsigned char*>(raw_bytes),
      parsed.class_bytes_len);

  // --- Step 4: Release the pinned array ---
  // JNI_ABORT = don't copy changes back (byte array is read-only here)
  env->ReleaseByteArrayElements(parsed.class_bytes_ref, raw_bytes, JNI_ABORT);

  // --- Step 5: Convert result ---
  if (result == JvmtiErrorCode::kSuccess) {
    return NewHotReloadSuccess(
        env,
        "Class '" + parsed.class_name + "' redefined successfully.",
        "");
  }

  // Map error code to reason
  std::string reason;
  std::string message;
  switch (result) {
    case JvmtiErrorCode::kErrorNotInitialized:
      reason = "NOT_INITIALIZED";
      message = "JVMTI agent is not initialized. Call nativeInit() first.";
      break;
    case JvmtiErrorCode::kErrorClassNotFound:
      reason = "CLASS_NOT_FOUND";
      message = "Class '" + parsed.class_name + "' not found.";
      break;
    case JvmtiErrorCode::kErrorInvalidClassBytes:
      reason = "INVALID_CLASS_BYTES";
      message = "Class bytes for '" + parsed.class_name +
                "' are null or empty.";
      break;
    case JvmtiErrorCode::kErrorRedefineNotSupported:
      reason = "REDEFINE_NOT_SUPPORTED";
      message = "can_redefine_classes capability not available on this device.";
      break;
    case JvmtiErrorCode::kErrorRedefinitionFailed:
      reason = "REDEFINITION_FAILED";
      message = "JVMTI RedefineClasses failed for '" + parsed.class_name +
                "'. Check logcat for details.";
      break;
    default:
      reason = "UNKNOWN_ERROR";
      message = "RedefineClass failed with error " +
                std::to_string(static_cast<int>(result)) + ".";
      break;
  }
  return NewHotReloadFailure(env, reason, message);
}

// --- nativeIsSupported ----------------------------------------------------
// Kotlin: external fun nativeIsSupported(): Boolean
// JNI signature: ()Z
static jboolean jni_nativeIsSupported(JNIEnv* /*env*/, jobject /*thiz*/) {
  LOGD("JNI: nativeIsSupported() called");
  bool supported = Agent::GetInstance().IsSupported();
  return supported ? JNI_TRUE : JNI_FALSE;
}

// --- nativeGetDiagnostics -------------------------------------------------
// Kotlin: external fun nativeGetDiagnostics(): String
// JNI signature: ()Ljava/lang/String;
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
//   I               = jint
//   Z               = jboolean
//   V               = void
//   Ljava/lang/String;  = jstring
//   Lpkg/Cls;       = jobject reference to pkg.Cls
//
// IMPORTANT: These signatures MUST match the Kotlin `external fun`
// declarations in NativeBridge.kt exactly, or RegisterNatives will fail.

static JNINativeMethod g_methods[] = {
    // nativeInit(): HotReloadResult
    {"nativeInit",
     "()Lcom/example/runtime_client/model/HotReloadResult;",
     reinterpret_cast<void*>(jni_nativeInit)},

    // nativeShutdown(): HotReloadResult
    {"nativeShutdown",
     "()Lcom/example/runtime_client/model/HotReloadResult;",
     reinterpret_cast<void*>(jni_nativeShutdown)},

    // nativeRedefineClass(ClassChange): HotReloadResult
    {"nativeRedefineClass",
     "(Lcom/example/runtime_client/model/ClassChange;)"
     "Lcom/example/runtime_client/model/HotReloadResult;",
     reinterpret_cast<void*>(jni_nativeRedefineClass)},

    // nativeIsSupported(): Boolean
    {"nativeIsSupported",
     "()Z",
     reinterpret_cast<void*>(jni_nativeIsSupported)},

    // nativeGetDiagnostics(): String
    {"nativeGetDiagnostics",
     "()Ljava/lang/String;",
     reinterpret_cast<void*>(jni_nativeGetDiagnostics)},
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
  // declarations. This class must be on the classpath at library-load time.
  jclass native_bridge_class =
      env->FindClass("com/example/runtime_client/bridge/NativeBridge");
  if (native_bridge_class == nullptr) {
    LOGE("JNI_OnLoad: FindClass(NativeBridge) failed — class not found. "
         "Check that :runtime_client is on the classpath.");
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

  // --- Step 4: Also register methods for NativeLib (runtime_agent module) ---
  // NativeLib provides a minimal JNI surface for testing runtime_agent
  // independently of runtime_client.
  static JNINativeMethod native_lib_methods[] = {
      {"stringFromJNI", "()Ljava/lang/String;",
       reinterpret_cast<void*>(jni_nativeGetDiagnostics)},
  };
  static constexpr int kNativeLibMethodCount =
      sizeof(native_lib_methods) / sizeof(JNINativeMethod);

  jclass native_lib_class =
      env->FindClass("com/example/runtime_agent/NativeLib");
  if (native_lib_class == nullptr) {
    LOGW("JNI_OnLoad: FindClass(NativeLib) failed — runtime_agent NativeLib "
         "not on classpath. This is expected in some test configurations.");
  } else {
    jint nl_result = env->RegisterNatives(native_lib_class,
                                           native_lib_methods,
                                           kNativeLibMethodCount);
    if (nl_result != JNI_OK) {
      LOGW("JNI_OnLoad: RegisterNatives for NativeLib failed: result=%d",
           nl_result);
    } else {
      LOGI("JNI_OnLoad: %d methods registered for NativeLib",
           kNativeLibMethodCount);
    }
  }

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
