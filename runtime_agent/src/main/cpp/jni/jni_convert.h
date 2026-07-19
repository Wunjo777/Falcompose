// Copyright 2026 Falcompose Project. All rights reserved.
//
// jni_convert.h — JNI ↔ native type conversion helpers.
//
// Zero business logic. Pure mechanical translation between JNI objects
// (jobject, jstring, jbyteArray) and native C++ types, and vice-versa.
//
// All functions return nullptr on failure and clear any pending JNI
// exception. Callers must check for nullptr return.

#ifndef RUNTIME_AGENT_JNI_JNI_CONVERT_H_
#define RUNTIME_AGENT_JNI_JNI_CONVERT_H_

#include <jni.h>
#include <string>
#include <cstring>

#include "util/logger.h"

namespace hotreload {
namespace jni {

// =========================================================================
// Structs for parsed JNI objects
// =========================================================================

struct ParsedClassChange {
  std::string class_name;
  jbyteArray class_bytes_ref;  // Borrowed local reference — caller must not delete.
  jsize class_bytes_len;
  jlong timestamp;
  bool valid;
};

// =========================================================================
// HotReloadResult factory helpers
// =========================================================================

// Creates a com.example.runtime_client.model.HotReloadResult$Success instance.
// Returns nullptr with JNI exception pending on failure.
inline jobject NewHotReloadSuccess(JNIEnv* env, const std::string& message,
                                   const std::string& patch_id) {
  // Find the HotReloadResult$Success class
  jclass success_cls = env->FindClass(
      "com/example/runtime_client/model/HotReloadResult$Success");
  if (success_cls == nullptr) {
    LOGE("NewHotReloadSuccess: FindClass(HotReloadResult$Success) failed");
    return nullptr;
  }

  // Constructor: Success(String message, String patchId)
  jmethodID ctor = env->GetMethodID(success_cls, "<init>",
                                     "(Ljava/lang/String;Ljava/lang/String;)V");
  if (ctor == nullptr) {
    LOGE("NewHotReloadSuccess: GetMethodID(<init>) failed");
    env->DeleteLocalRef(success_cls);
    return nullptr;
  }

  jstring jmsg = env->NewStringUTF(message.c_str());
  if (jmsg == nullptr) {
    env->DeleteLocalRef(success_cls);
    return nullptr;
  }

  jstring jpatch_id = nullptr;
  if (!patch_id.empty()) {
    jpatch_id = env->NewStringUTF(patch_id.c_str());
    if (jpatch_id == nullptr) {
      env->DeleteLocalRef(success_cls);
      env->DeleteLocalRef(jmsg);
      return nullptr;
    }
  }

  jobject result = env->NewObject(success_cls, ctor, jmsg, jpatch_id);

  // Clean up local references
  env->DeleteLocalRef(jmsg);
  if (jpatch_id != nullptr) env->DeleteLocalRef(jpatch_id);
  env->DeleteLocalRef(success_cls);

  return result;
}

// Creates a com.example.runtime_client.model.HotReloadResult$Failure instance.
// Returns nullptr with JNI exception pending on failure.
inline jobject NewHotReloadFailure(JNIEnv* env, const std::string& reason,
                                   const std::string& message) {
  jclass failure_cls = env->FindClass(
      "com/example/runtime_client/model/HotReloadResult$Failure");
  if (failure_cls == nullptr) {
    LOGE("NewHotReloadFailure: FindClass(HotReloadResult$Failure) failed");
    return nullptr;
  }

  // Constructor: Failure(String reason, String message, Throwable cause)
  // We pass nullptr for cause.
  jmethodID ctor = env->GetMethodID(
      failure_cls, "<init>",
      "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)V");
  if (ctor == nullptr) {
    LOGE("NewHotReloadFailure: GetMethodID(<init>) failed");
    env->DeleteLocalRef(failure_cls);
    return nullptr;
  }

  jstring jreason = env->NewStringUTF(reason.c_str());
  if (jreason == nullptr) {
    env->DeleteLocalRef(failure_cls);
    return nullptr;
  }

  jstring jmsg = env->NewStringUTF(message.c_str());
  if (jmsg == nullptr) {
    env->DeleteLocalRef(failure_cls);
    env->DeleteLocalRef(jreason);
    return nullptr;
  }

  // cause = null
  jobject result = env->NewObject(failure_cls, ctor, jreason, jmsg, nullptr);

  env->DeleteLocalRef(jreason);
  env->DeleteLocalRef(jmsg);
  env->DeleteLocalRef(failure_cls);

  return result;
}

// =========================================================================
// ClassChange parser
// =========================================================================

// Parses a com.example.runtime_client.model.ClassChange JNI object into
// native fields. The returned struct holds a borrowed local reference to
// classBytes — do NOT call DeleteLocalRef on class_bytes_ref during the
// lifetime of the parsed struct.
inline ParsedClassChange ParseClassChange(JNIEnv* env, jobject class_change) {
  ParsedClassChange result;
  result.valid = false;
  result.class_bytes_ref = nullptr;
  result.class_bytes_len = 0;
  result.timestamp = 0;

  if (class_change == nullptr) {
    LOGE("ParseClassChange: class_change is null");
    return result;
  }

  jclass cls = env->GetObjectClass(class_change);
  if (cls == nullptr) {
    LOGE("ParseClassChange: GetObjectClass failed");
    return result;
  }

  // --- className (String) ---
  jfieldID name_field = env->GetFieldID(cls, "className",
                                         "Ljava/lang/String;");
  if (name_field == nullptr) {
    LOGE("ParseClassChange: GetFieldID(className) failed");
    env->DeleteLocalRef(cls);
    return result;
  }
  auto jname = static_cast<jstring>(env->GetObjectField(class_change, name_field));
  if (jname == nullptr) {
    LOGE("ParseClassChange: className is null");
    env->DeleteLocalRef(cls);
    return result;
  }
  const char* name_chars = env->GetStringUTFChars(jname, nullptr);
  if (name_chars == nullptr) {
    env->DeleteLocalRef(cls);
    env->DeleteLocalRef(jname);
    return result;
  }
  result.class_name = std::string(name_chars);
  env->ReleaseStringUTFChars(jname, name_chars);
  env->DeleteLocalRef(jname);

  // --- classBytes (byte[]) ---
  jfieldID bytes_field = env->GetFieldID(cls, "classBytes", "[B");
  if (bytes_field == nullptr) {
    LOGE("ParseClassChange: GetFieldID(classBytes) failed");
    env->DeleteLocalRef(cls);
    return result;
  }
  auto jbytes = static_cast<jbyteArray>(
      env->GetObjectField(class_change, bytes_field));
  if (jbytes == nullptr) {
    LOGE("ParseClassChange: classBytes is null");
    env->DeleteLocalRef(cls);
    return result;
  }
  result.class_bytes_ref = jbytes;  // Borrowed — caller owns the local ref.
  result.class_bytes_len = env->GetArrayLength(jbytes);

  // --- timestamp (long) ---
  jfieldID ts_field = env->GetFieldID(cls, "timestamp", "J");
  if (ts_field == nullptr) {
    LOGE("ParseClassChange: GetFieldID(timestamp) failed");
    env->DeleteLocalRef(cls);
    return result;
  }
  result.timestamp = env->GetLongField(class_change, ts_field);

  env->DeleteLocalRef(cls);
  result.valid = true;
  return result;
}

}  // namespace jni
}  // namespace hotreload

#endif  // RUNTIME_AGENT_JNI_JNI_CONVERT_H_
