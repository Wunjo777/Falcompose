// Copyright 2026 Falcompose Project. All rights reserved.
//
// JVMTIManager implementation.
//
// See jvmti_manager.h for the public API contract, lifecycle, and
// capability-selection rationale. This file contains the implementation
// details: JVMTI calls, capability negotiation, diagnostics formatting.

#include "jvmti/jvmti_manager.h"

#include <android/api-level.h>
#include <cstring>
#include <sstream>

#include "util/logger.h"

namespace hotreload {
namespace jvmti {

// =========================================================================
// Singleton
// =========================================================================

JVMTIManager& JVMTIManager::GetInstance() {
  static JVMTIManager instance;
  return instance;
}

// =========================================================================
// Setup
// =========================================================================

void JVMTIManager::SetJavaVm(JavaVM* jvm) {
  if (jvm == nullptr) {
    LOGE("SetJavaVm: received null JavaVM*");
    return;
  }
  if (java_vm_ != nullptr) {
    LOGW("SetJavaVm: JavaVM already set (0x%p), overwriting with 0x%p",
         static_cast<void*>(java_vm_), static_cast<void*>(jvm));
  }
  java_vm_ = jvm;
  LOGI("JavaVM stored: 0x%p", static_cast<void*>(java_vm_));
}

// =========================================================================
// Initialization
// =========================================================================

JvmtiErrorCode JVMTIManager::Initialize() {
  // --- Precondition checks ---
  if (java_vm_ == nullptr) {
    LOGE("Initialize: JavaVM is null — SetJavaVm() must be called first");
    return JvmtiErrorCode::kErrorNullJavaVm;
  }
  if (initialized_) {
    LOGW("Initialize: already initialized — returning kErrorAlreadyInitialized");
    return JvmtiErrorCode::kErrorAlreadyInitialized;
  }

  // --- Step 1: Obtain jvmtiEnv from the JavaVM ---
  //
  // JVMTI_VERSION_1_2 is the baseline for Android Oreo+ (API 26).
  // It includes all the JVMTI features ART implements. Higher versions
  // (1.3, 1.4) add features ART typically does not implement, so
  // requesting them would cause GetEnv to fail on some devices.
  LOGI("Obtaining JVMTI environment (JVMTI_VERSION_1_2)...");
  jint result = java_vm_->GetEnv(reinterpret_cast<void**>(&jvmti_env_),
                                  JVMTI_VERSION_1_2);
  if (result != JNI_OK) {
    LOGE("GetEnv(JVMTI_VERSION_1_2) failed: result=%d", result);
    jvmti_env_ = nullptr;
    return JvmtiErrorCode::kErrorGetEnvFailed;
  }
  if (jvmti_env_ == nullptr) {
    LOGE("GetEnv returned JNI_OK but jvmti_env is null");
    return JvmtiErrorCode::kErrorGetEnvFailed;
  }
  LOGI("JVMTI environment obtained: 0x%p", static_cast<void*>(jvmti_env_));

  // --- Step 2: Request Phase-1 capabilities ---
  JvmtiErrorCode cap_result = AddCapabilities();
  if (cap_result != JvmtiErrorCode::kSuccess) {
    LOGE("AddCapabilities failed — JVMTIManager NOT initialized");
    // Reset jvmti_env_: a half-initialized env should not be used.
    jvmti_env_ = nullptr;
    return cap_result;
  }

  // --- Step 3: Mark as ready ---
  initialized_ = true;
  LOGI("JVMTIManager::Initialize() completed successfully");
  return JvmtiErrorCode::kSuccess;
}

// =========================================================================
// Shutdown
// =========================================================================

void JVMTIManager::Shutdown() {
  if (!initialized_) {
    LOGD("Shutdown: not initialized — nothing to do");
    return;
  }
  LOGI("JVMTIManager::Shutdown()");
  // Phase 1: jvmti_env_ is borrowed from ART via GetEnv(); we do not
  // dispose it. ART manages its lifetime.
  //
  // TODO(Phase 2): If we ever create a separate JVMTI environment via
  // jvmti_env_->CreateEnvironment(), call DisposeEnvironment() here.
  jvmti_env_ = nullptr;
  initialized_ = false;
  LOGI("JVMTIManager shut down");
}

// =========================================================================
// IsSupported
// =========================================================================

bool JVMTIManager::IsSupported() const {
  if (java_vm_ == nullptr) {
    LOGD("IsSupported: JavaVM is null — JNI_OnLoad may not have run");
    return false;
  }
  int api_level = android_get_device_api_level();
  if (api_level < 26) {
    LOGD("IsSupported: API %d < 26 — JVMTI not available before Oreo",
         api_level);
    return false;
  }
  // Quick probe: try to get a JVMTI env. We don't store the result;
  // this is a non-invasive check. If it fails, the runtime likely
  // does not have JVMTI compiled in.
  jvmtiEnv* probe = nullptr;
  jint result = java_vm_->GetEnv(reinterpret_cast<void**>(&probe),
                                  JVMTI_VERSION_1_2);
  if (result != JNI_OK || probe == nullptr) {
    LOGD("IsSupported: GetEnv probe failed: result=%d", result);
    return false;
  }
  LOGD("IsSupported: true (API=%d, JVMTI probe OK)", api_level);
  return true;
}

// =========================================================================
// Diagnostics
// =========================================================================

std::string JVMTIManager::GetDiagnostics() const {
  std::ostringstream out;

  // --- Header ---
  out << "=== HotReload Agent Diagnostics ===\n";

  // --- Android version ---
  int api_level = android_get_device_api_level();
  out << "Android API Level: " << api_level << "\n";

  // --- JavaVM status ---
  out << "JavaVM: " << (java_vm_ != nullptr ? "present" : "MISSING") << "\n";

  // --- JVMTI env status ---
  out << "JVMTI Env: " << (jvmti_env_ != nullptr ? "present" : "null") << "\n";

  // --- Initialized? ---
  out << "Initialized: " << (initialized_ ? "yes" : "no") << "\n";

  // --- JVMTI version ---
  if (jvmti_env_ != nullptr) {
    jint major = 0;
    jint minor = 0;
    jvmtiError ver_err = jvmti_env_->functions->GetVersionNumber(jvmti_env_, &major, &minor);
    if (ver_err == JVMTI_ERROR_NONE) {
      out << "JVMTI Version: " << major << "." << minor << "\n";
    } else {
      out << "JVMTI Version: <error " << static_cast<int>(ver_err) << ">\n";
    }
  }

  // --- JVMTI supported? ---
  out << "JVMTI Supported: " << (IsSupported() ? "yes" : "no") << "\n";

  // --- Capabilities (live query) ---
  if (jvmti_env_ != nullptr) {
    jvmtiCapabilities caps;
    std::memset(&caps, 0, sizeof(caps));
    jvmtiError cap_err = jvmti_env_->functions->GetCapabilities(jvmti_env_, &caps);
    if (cap_err == JVMTI_ERROR_NONE) {
      out << "--- Available Capabilities ---\n";
      // Phase 1 capability (requested):
      out << "  can_access_local_variables: "
          << (caps.can_access_local_variables ? "yes" : "no") << "\n";
      // Phase 2 capabilities (not requested yet, queried for planning):
      out << "  can_redefine_classes:       "
          << (caps.can_redefine_classes ? "yes" : "no") << "\n";
      out << "  can_retransform_classes:    "
          << (caps.can_retransform_classes ? "yes" : "no") << "\n";
      out << "  can_generate_all_class_hook_events: "
          << (caps.can_generate_all_class_hook_events ? "yes" : "no") << "\n";
      out << "  can_tag_objects:            "
          << (caps.can_tag_objects ? "yes" : "no") << "\n";
      out << "  can_get_constant_pool:      "
          << (caps.can_get_constant_pool ? "yes" : "no") << "\n";
      out << "  can_get_bytecodes:          "
          << (caps.can_get_bytecodes ? "yes" : "no") << "\n";
    } else {
      out << "Capabilities: <query failed, error "
          << static_cast<int>(cap_err) << ">\n";
    }
  } else {
    out << "Capabilities: <jvmtiEnv not available>\n";
  }

  // --- Footer ---
  out << "=== End Diagnostics ===";

  return out.str();
}

// =========================================================================
// Capability Management (private)
// =========================================================================

JvmtiErrorCode JVMTIManager::AddCapabilities() {
  if (jvmti_env_ == nullptr) {
    LOGE("AddCapabilities: jvmti_env is null");
    return JvmtiErrorCode::kErrorNullJvmtiEnv;
  }

  // Build the Phase-2 capability set.
  //
  // See the header file for full rationale.
  //   - can_access_local_variables: safe, universally supported, proves
  //     the capability mechanism works.
  //   - can_redefine_classes: required for class redefinition (hot reload).
  jvmtiCapabilities requested;
  std::memset(&requested, 0, sizeof(requested));
  requested.can_access_local_variables = 1;
  requested.can_redefine_classes = 1;

  LOGI("Requesting capabilities: can_access_local_variables=1, "
       "can_redefine_classes=1");
  jvmtiError err = jvmti_env_->functions->AddCapabilities(jvmti_env_, &requested);
  if (err != JVMTI_ERROR_NONE) {
    LOGE("AddCapabilities failed: JVMTI error %d", static_cast<int>(err));
    return JvmtiErrorCode::kErrorAddCapabilitiesFailed;
  }

  LOGI("Capabilities added successfully");
  LogCapabilities();
  return JvmtiErrorCode::kSuccess;
}

// =========================================================================
// Phase 2: Class Redefinition
// =========================================================================

JvmtiErrorCode JVMTIManager::RedefineClass(
    const std::string& class_name,
    const unsigned char* class_bytes,
    jint class_bytes_len) {
  // --- Precondition checks ---
  if (!initialized_) {
    LOGE("RedefineClass: JVMTIManager not initialized");
    return JvmtiErrorCode::kErrorNotInitialized;
  }
  if (jvmti_env_ == nullptr) {
    LOGE("RedefineClass: jvmti_env is null");
    return JvmtiErrorCode::kErrorNullJvmtiEnv;
  }
  if (class_bytes == nullptr || class_bytes_len <= 0) {
    LOGE("RedefineClass: invalid class_bytes (ptr=%p, len=%d)",
         static_cast<const void*>(class_bytes), class_bytes_len);
    return JvmtiErrorCode::kErrorInvalidClassBytes;
  }

  // --- Verify can_redefine_classes is available ---
  jvmtiCapabilities caps;
  std::memset(&caps, 0, sizeof(caps));
  jvmtiError cap_err = jvmti_env_->functions->GetCapabilities(jvmti_env_, &caps);
  if (cap_err != JVMTI_ERROR_NONE) {
    LOGE("RedefineClass: GetCapabilities failed: %d",
         static_cast<int>(cap_err));
    return JvmtiErrorCode::kErrorRedefineNotSupported;
  }
  if (!caps.can_redefine_classes) {
    LOGE("RedefineClass: can_redefine_classes not available on this device");
    return JvmtiErrorCode::kErrorRedefineNotSupported;
  }

  // --- Build the JVMTI class definition ---
  //
  // ART's RedefineClasses expects the class name in JVM internal format
  // (e.g. "com/example/Foo") and class bytes in DEX format.
  //
  // NOTE: class_name from the Kotlin layer uses '/' separators
  // (JVM internal format). This is what ART expects.
  jvmtiClassDefinition class_def;
  class_def.klass = nullptr;
  class_def.class_byte_count = static_cast<jint>(class_bytes_len);
  // Cast away const: JVMTI does NOT modify class_bytes during redefinition,
  // but the struct field is non-const for legacy reasons.
  class_def.class_bytes = const_cast<unsigned char*>(class_bytes);

  // --- Load the target class to get a jclass handle ---
  //
  // JVMTI RedefineClasses needs a jclass handle for the target.
  // We use JNI to find the class by name.
  JNIEnv* jni_env = nullptr;
  jint get_env_result = java_vm_->GetEnv(
      reinterpret_cast<void**>(&jni_env), JNI_VERSION_1_6);
  if (get_env_result != JNI_OK || jni_env == nullptr) {
    // If we're not on a JNI thread, try to attach.
    // For most hot-reload calls, we'll be on a Java/Kotlin thread.
    JavaVMAttachArgs attach_args;
    attach_args.version = JNI_VERSION_1_6;
    attach_args.name = const_cast<char*>("HotReloadAgent::RedefineClass");
    attach_args.group = nullptr;
    jint attach_result = java_vm_->AttachCurrentThread(
        reinterpret_cast<JNIEnv**>(&jni_env), &attach_args);
    if (attach_result != JNI_OK || jni_env == nullptr) {
      LOGE("RedefineClass: cannot obtain JNIEnv (GetEnv=%d, Attach=%d)",
           get_env_result, attach_result);
      return JvmtiErrorCode::kErrorInternal;
    }
  }

  // Convert class name to JNI FindClass format (replace '/' with '.'
  // is NOT needed — FindClass works with both formats on Android).
  // Actually FindClass expects binary name with '.' not '/'.
  // But ClassLoader.loadClass works with both. Let's use a safer approach.
  std::string dot_name = class_name;
  for (char& c : dot_name) {
    if (c == '/') c = '.';
  }

  jclass target_class = jni_env->FindClass(dot_name.c_str());
  if (target_class == nullptr) {
    LOGE("RedefineClass: FindClass('%s') failed", dot_name.c_str());
    if (jni_env->ExceptionCheck()) {
      jni_env->ExceptionDescribe();
      jni_env->ExceptionClear();
    }
    return JvmtiErrorCode::kErrorClassNotFound;
  }

  class_def.klass = target_class;

  // --- Call JVMTI RedefineClasses ---
  LOGI("RedefineClass: redefining '%s' (%d bytes)...",
       class_name.c_str(), class_bytes_len);
  jvmtiError redefine_err = jvmti_env_->functions->RedefineClasses(jvmti_env_, 1, &class_def);

  // Clean up the local JNI reference
  jni_env->DeleteLocalRef(target_class);

  if (redefine_err != JVMTI_ERROR_NONE) {
    LOGE("RedefineClass: RedefineClasses failed: JVMTI error %d",
         static_cast<int>(redefine_err));

    // Map specific JVMTI errors to our error codes
    switch (redefine_err) {
      case JVMTI_ERROR_UNSUPPORTED_REDEFINITION_METHOD_ADDED:
        LOGE("  → Unsupported: method added (ART restriction).");
        break;
      case JVMTI_ERROR_UNSUPPORTED_REDEFINITION_SCHEMA_CHANGED:
        LOGE("  → Unsupported: field/schema changed (ART restriction).");
        break;
      case JVMTI_ERROR_UNSUPPORTED_REDEFINITION_HIERARCHY_CHANGED:
        LOGE("  → Unsupported: hierarchy changed (ART restriction).");
        break;
      case JVMTI_ERROR_UNSUPPORTED_REDEFINITION_CLASS_MODIFIERS_CHANGED:
        LOGE("  → Unsupported: class modifiers changed (ART restriction).");
        break;
      case JVMTI_ERROR_NAMES_DONT_MATCH:
        LOGE("  → Class name in bytes doesn't match target class.");
        break;
      case JVMTI_ERROR_INVALID_CLASS_FORMAT:
        LOGE("  → Invalid DEX class format.");
        break;
      case JVMTI_ERROR_FAILS_VERIFICATION:
        LOGE("  → Class verification failed.");
        break;
      default:
        break;
    }
    return JvmtiErrorCode::kErrorRedefinitionFailed;
  }

  LOGI("RedefineClass: '%s' redefined successfully (%d bytes)",
       class_name.c_str(), class_bytes_len);
  return JvmtiErrorCode::kSuccess;
}

void JVMTIManager::LogCapabilities() const {
  if (jvmti_env_ == nullptr) return;

  jvmtiCapabilities caps;
  std::memset(&caps, 0, sizeof(caps));
  jvmtiError err = jvmti_env_->functions->GetCapabilities(jvmti_env_, &caps);
  if (err != JVMTI_ERROR_NONE) {
    LOGW("LogCapabilities: GetCapabilities failed: %d",
         static_cast<int>(err));
    return;
  }

  LOGI("Current capabilities:");
  LOGI("  can_access_local_variables: %d", caps.can_access_local_variables);
  LOGI("  can_redefine_classes:       %d", caps.can_redefine_classes);
  LOGI("  can_retransform_classes:    %d", caps.can_retransform_classes);
  LOGI("  can_generate_all_class_hook_events: %d",
       caps.can_generate_all_class_hook_events);
}

}  // namespace jvmti
}  // namespace hotreload
