package com.example.runtime_client.model

/**
 * Represents a single class change within a hot reload patch.
 *
 * A patch may contain multiple [ClassChange] entries — one per Kotlin/Java class
 * that was modified since the last successful compilation.
 *
 * Future phases will populate these fields from the Patch Builder's output.
 *
 * @property className Fully qualified class name in JVM internal format
 *                     (e.g. `com/example/app/MainActivity$ComposableFunction$1`).
 * @property classBytes Redefined class bytecode (DEX format for Android).
 *                      This is the new version of the class that will replace
 *                      the currently loaded version via JVMTI RedefineClasses.
 * @property timestamp Epoch millis when this class was compiled.
 *                     Used for ordering and conflict detection.
 */
data class ClassChange(
    val className: String,
    val classBytes: ByteArray,
    val timestamp: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ClassChange) return false
        return className == other.className &&
                classBytes.contentEquals(other.classBytes) &&
                timestamp == other.timestamp
    }

    override fun hashCode(): Int {
        var result = className.hashCode()
        result = 31 * result + classBytes.contentHashCode()
        result = 31 * result + timestamp.hashCode()
        return result
    }
}
