// Copyright 2026 Falcompose Project. All rights reserved.
//
// Logger — Unified logging facade for the HotReload native agent.
//
// Wraps Android liblog (__android_log_print) behind four severity macros:
//   LOGD — Debug information, disabled in release builds.
//   LOGI — Normal operational messages (init, shutdown, state changes).
//   LOGW — Recoverable issues, fallback paths taken.
//   LOGE — Fatal or unexpected errors that prevent correct operation.
//
// Usage:
//   LOGI("JVMTI env obtained: version %d.%d", major, minor);
//   LOGE("GetEnv() failed: %d", result);
//
// Do NOT call __android_log_print directly anywhere else in the project.
// All log output must flow through these macros so formatting, tag, and
// future redirection (file, ring-buffer) stay in one place.

#ifndef RUNTIME_AGENT_UTIL_LOGGER_H_
#define RUNTIME_AGENT_UTIL_LOGGER_H_

#include <android/log.h>

// Log tag shown in `adb logcat -s HotReloadAgent`.
#define LOG_TAG "HotReloadAgent"

#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#endif  // RUNTIME_AGENT_UTIL_LOGGER_H_
