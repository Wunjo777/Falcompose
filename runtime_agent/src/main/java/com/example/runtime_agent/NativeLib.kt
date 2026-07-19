package com.example.runtime_agent

/**
 * Direct JNI wrapper for the runtime_agent native library.
 *
 * This class provides a minimal JNI surface for testing the native agent
 * independently of runtime_client's NativeBridge. The JNI methods registered
 * by JNI_OnLoad target NativeBridge (in runtime_client), so this class is
 * primarily a test/diagnostic utility.
 *
 * For production use, prefer the HotReload facade in runtime_client which
 * coordinates NativeBridge, NativeLibraryLoader, and ComposeInvalidator.
 */
class NativeLib {

    /**
     * Diagnostic string from the native layer (matches JVMTI diagnostics).
     */
    external fun stringFromJNI(): String

    companion object {
        init {
            System.loadLibrary("hotreload_agent")
        }
    }
}
