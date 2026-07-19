package com.example.runtime_agent

class NativeLib {

    /**
     * A native method that is implemented by the 'runtime_agent' native library,
     * which is packaged with this application.
     */
    external fun stringFromJNI(): String

    companion object {
        // Used to load the 'runtime_agent' library on application startup.
        init {
            System.loadLibrary("runtime_agent")
        }
    }
}