# =============================================================================
# Hot Reload Native Agent — CMake Build Configuration
# =============================================================================
#
# This CMakeLists.txt is a PLACEHOLDER for the future native JVMTI agent.
# No native code is compiled in Phase 1.
#
# Future Implementation Plan:
#
#   cmake_minimum_required(VERSION 3.22.1)
#   project("hotreload_agent")
#
#   add_library(
#       hotreload_agent
#       SHARED
#       jni/hotreload_agent.cpp
#       jvmti/jvmti_agent.cpp
#       jvmti/class_redefinition.cpp
#   )
#
#   target_include_directories(hotreload_agent PRIVATE
#       ${CMAKE_SOURCE_DIR}/include
#   )
#
#   target_link_libraries(hotreload_agent
#       android
#       log
#   )
#
# The native agent will be responsible for:
# 1. JNI_OnLoad — register native methods with the JVM.
# 2. JVMTI agent initialization — obtain JVMTI environment, set capabilities.
# 3. Class redefinition via jvmtiEnv->RedefineClasses().
# 4. ART-specific workarounds for class redefinition limitations.
#
# Referenced from build.gradle.kts:
#   externalNativeBuild { cmake { path("src/main/cpp/CMakeLists.txt") } }
# =============================================================================

cmake_minimum_required(VERSION 3.22.1)
project("hotreload_agent")

# Placeholder — no sources to compile in this phase.
# When native implementation begins, add source files here.
