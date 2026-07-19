# CMakeLists.txt — HotReload Agent Native Library
#
# Builds libhotreload_agent.so, the JVMTI-based Android class-redefinition
# engine for the Falcompose Compose Hot Reload tool.
#
# Phase 2 (current): Class redefinition via RedefineClasses, JNI bridge to Kotlin.

cmake_minimum_required(VERSION 3.22.1)

project("hotreload_agent"
        VERSION 0.1.0
        DESCRIPTION "Falcompose HotReload JVMTI Agent"
        LANGUAGES CXX)

# ---------------------------------------------------------------------------
# C++ Standard: C++17
#
# Required for:
#   - Meyer's singleton thread-safety guarantee (§6.7 [stmt.dcl] ¶4)
#   - std::ostringstream (diagnostics)
#   - constexpr if (future)
#   - Structured bindings (future)
# ---------------------------------------------------------------------------
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)  # No GNU extensions; strict ISO C++17.

# ---------------------------------------------------------------------------
# Compiler Flags
#
# -Wall -Wextra -pedantic: Maximum useful warnings.
#
# NOTE: -Werror is NOT set for Phase 1 to avoid build-breakage from
# harmless warnings during development. Enable in Phase 2.
#
# NOTE: -fno-exceptions and -fno-rtti are NOT set. The codebase uses
# neither, but disabling them requires thorough verification that no
# library dependency silently uses them.
# ---------------------------------------------------------------------------
add_compile_options(
    -Wall
    -Wextra
    -pedantic
)

# ---------------------------------------------------------------------------
# Source Files
#
# Organized by layer (bottom-up):
#   util/   — Logger macros (header-only + placeholder .cpp).
#   jvmti/  — JVMTIManager (JVMTI lifecycle, capabilities, diagnostics).
#   agent/  — Agent (top-level coordinator, thin pass-through in Phase 1).
#   jni/    — JNI bridge (JNI_OnLoad, RegisterNatives, param conversion).
# ---------------------------------------------------------------------------
set(SOURCES
    # Utility layer
    util/logger.cpp

    # JVMTI layer
    jvmti/jvmti_manager.cpp

    # Agent layer
    agent/agent.cpp

    # JNI layer (entry point)
    jni/jni_bridge.cpp
)

# ---------------------------------------------------------------------------
# Shared Library Target
#
# Named "hotreload_agent" to match NativeLibraryLoader's expectation
# in runtime_client: System.loadLibrary("hotreload_agent").
# ---------------------------------------------------------------------------
add_library(hotreload_agent SHARED ${SOURCES})

# ---------------------------------------------------------------------------
# Include Directories
#
# src/main/cpp is the project root for #include paths.
# All includes use paths relative to this directory:
#   #include "util/logger.h"
#   #include "jvmti/jvmti_manager.h"
#   #include "agent/agent.h"
#
# jvmti.h (JVMTI header) is provided locally in jvmti/ directory since
# the Android NDK does not bundle it. It was sourced from the JDK include/
# directory (standard OpenJDK distribution).
# ---------------------------------------------------------------------------
target_include_directories(hotreload_agent PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

# ---------------------------------------------------------------------------
# Link Libraries
#
#   android — Android system APIs (android_get_device_api_level, etc.).
#   log     — liblog for __android_log_print (LOGD/I/W/E macros).
#
# Both are system libraries provided by the Android NDK; no additional
# dependencies are required.
# ---------------------------------------------------------------------------
target_link_libraries(hotreload_agent
    PRIVATE
    android
    log
)

# ---------------------------------------------------------------------------
# Debug Build: Uncomment for verbose diagnostics during development.
# ---------------------------------------------------------------------------
# target_compile_definitions(hotreload_agent PRIVATE HOTRELOAD_DEBUG)
