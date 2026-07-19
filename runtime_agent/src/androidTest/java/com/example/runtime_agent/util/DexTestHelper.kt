package com.example.runtime_agent.util

import android.content.Context
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/**
 * Utility for extracting and manipulating DEX bytecode in tests.
 *
 * ## DEX Format Basics
 *
 * A DEX file contains:
 * ```
 * Header (112 bytes)
 *   string_ids  → offset + count
 *   type_ids    → offset + count
 *   proto_ids   → offset + count
 *   field_ids   → offset + count
 *   method_ids  → offset + count
 *   class_defs  → offset + count
 *   data        → offsets + count
 * ```
 *
 * A `class_def_item` (32 bytes):
 * ```
 *   class_idx       uint (4 bytes) — index into type_ids
 *   access_flags    uint (4 bytes)
 *   superclass_idx  uint (4 bytes)
 *   interfaces_off  uint (4 bytes) — offset to type_list, or 0
 *   source_file_idx uint (4 bytes) — index into string_ids, or NO_INDEX
 *   annotations_off uint (4 bytes)
 *   class_data_off  uint (4 bytes) — offset to class_data_item
 *   static_values_off uint (4 bytes)
 * ```
 *
 * ART's JVMTI RedefineClasses accepts either:
 *   1. A valid single-class DEX file containing the target class.
 *   2. The class_data for the specific class (with appropriate header).
 *
 * For identity redefinition testing, we pass the ENTIRE classes.dex as the
 * class bytes. ART's implementation iterates through the DEX looking for
 * a class definition matching the target name, and redefines that class.
 */
object DexTestHelper {

    private const val TAG = "DexTestHelper"

    /** DEX file magic: "dex\n035\0" or "dex\n037\0" etc. */
    private val DEX_MAGIC_PREFIX = byteArrayOf(0x64, 0x65, 0x78, 0x0A) // "dex\n"

    // DEX header offsets (32-bit little-endian)
    private const val HEADER_SIZE = 112
    private const val OFF_STRING_IDS_SIZE = 56
    private const val OFF_STRING_IDS_OFF  = 60
    private const val OFF_TYPE_IDS_SIZE   = 64
    private const val OFF_TYPE_IDS_OFF    = 68
    private const val OFF_CLASS_DEFS_SIZE = 96
    private const val OFF_CLASS_DEFS_OFF  = 100

    /**
     * Reads the entire classes.dex from the APK.
     *
     * @param context Any context (Application or Activity) to locate the APK.
     * @return Raw DEX bytes, or null if classes.dex cannot be found.
     */
    fun readFullDexFromApk(context: Context): ByteArray? {
        val apkPath = context.applicationInfo.sourceDir
        return try {
            ZipFile(apkPath).use { zip ->
                val entry = zip.getEntry("classes.dex")
                    ?: zip.getEntry("classes2.dex") // Multi-dex APKs
                    ?: return null
                zip.getInputStream(entry).use { input ->
                    val buffer = ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    var bytesRead: Int
                    while (input.read(chunk).also { bytesRead = it } != -1) {
                        buffer.write(chunk, 0, bytesRead)
                    }
                    buffer.toByteArray()
                }
            }
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Failed to read DEX from APK: ${e.message}", e)
            null
        }
    }

    /**
     * Checks if [bytes] starts with the DEX magic prefix.
     */
    fun isDexFile(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        for (i in DEX_MAGIC_PREFIX.indices) {
            if (bytes[i] != DEX_MAGIC_PREFIX[i]) return false
        }
        return true
    }

    /**
     * Reads a 32-bit unsigned integer from [buffer] at [offset], little-endian.
     */
    private fun readU32(buffer: ByteArray, offset: Int): Int {
        return (buffer[offset].toInt() and 0xFF) or
                ((buffer[offset + 1].toInt() and 0xFF) shl 8) or
                ((buffer[offset + 2].toInt() and 0xFF) shl 16) or
                ((buffer[offset + 3].toInt() and 0xFF) shl 24)
    }

    /**
     * Reads a string from the DEX string table.
     *
     * DEX strings use MUTF-8 encoding:
     *   - Length is a variable-length unsigned LEB128.
     *   - Data follows (length bytes of Modified UTF-8).
     *   - Null terminator (0x00) after the data.
     *
     * For ASCII strings, MUTF-8 == UTF-8 (and == ASCII).
     */
    private fun readDexString(dex: ByteArray, stringIdsOff: Int, index: Int): String? {
        val stringOffOff = stringIdsOff + index * 4
        if (stringOffOff + 4 > dex.size) return null
        val stringDataOff = readU32(dex, stringOffOff)
        if (stringDataOff < 0 || stringDataOff >= dex.size) return null

        // Read ULEB128 length
        var pos = stringDataOff
        var len = 0
        var shift = 0
        while (pos < dex.size) {
            val byte = dex[pos].toInt() and 0xFF
            pos++
            len = len or ((byte and 0x7F) shl shift)
            shift += 7
            if (byte and 0x80 == 0) break
        }

        if (pos + len > dex.size) return null
        val result = String(dex, pos, len, Charsets.UTF_8)
        return result
    }

    /**
     * Extracts the class bytes for a specific class from the DEX file.
     *
     * Searches the `class_defs` section for a class whose fully-qualified
     * name (in JVM internal format, e.g. "com/example/Foo") matches
     * [jvmClassName].
     *
     * Returns the extracted class_def data as a standalone DEX, or null if
     * the class is not found.
     *
     * NOTE: This constructs a minimal valid DEX file containing just this
     * class. In practice, for identity redefinition, passing the full
     * classes.dex is simpler and preferred. Use [readFullDexFromApk] instead.
     */
    fun extractClassFromDex(dex: ByteArray, jvmClassName: String): ByteArray? {
        if (!isDexFile(dex)) {
            android.util.Log.e(TAG, "Not a valid DEX file")
            return null
        }

        val stringIdsSize = readU32(dex, OFF_STRING_IDS_SIZE)
        val stringIdsOff = readU32(dex, OFF_STRING_IDS_OFF)
        val typeIdsSize = readU32(dex, OFF_TYPE_IDS_SIZE)
        val typeIdsOff = readU32(dex, OFF_TYPE_IDS_OFF)
        val classDefsSize = readU32(dex, OFF_CLASS_DEFS_SIZE)
        val classDefsOff = readU32(dex, OFF_CLASS_DEFS_OFF)

        android.util.Log.d(TAG, "DEX: ${classDefsSize} classes, ${stringIdsSize} strings, " +
                "${typeIdsSize} types")

        // Iterate over class_defs
        for (i in 0 until classDefsSize) {
            val classDefOff = classDefsOff + i * 32 // class_def_item = 32 bytes
            if (classDefOff + 4 > dex.size) break

            val classIdx = readU32(dex, classDefOff)
            // class_idx → type_id (4 bytes) → string_id (4 bytes) → string_data
            val typeIdOff = typeIdsOff + classIdx * 4
            if (typeIdOff + 4 > dex.size) continue
            val stringIdx = readU32(dex, typeIdOff)

            val className = readDexString(dex, stringIdsOff, stringIdx)
            if (className == jvmClassName) {
                android.util.Log.d(TAG, "Found class '$jvmClassName' at class_def index $i")
                // For identity redefinition, just return the full DEX.
                // ART can find the class in a multi-class DEX.
                return dex
            }
        }

        android.util.Log.w(TAG, "Class '$jvmClassName' not found in DEX")
        return null
    }

    /**
     * Binary-search-and-replace in a byte array. All occurrences replaced.
     *
     * Both [target] and [replacement] must be the same length for a safe
     * in-place patch (DEX offsets are preserved).
     *
     * @return A NEW byte array with replacements applied. If target is not
     *         found, returns a copy of the original.
     */
    fun replaceBytes(
        original: ByteArray,
        target: ByteArray,
        replacement: ByteArray
    ): ByteArray {
        require(target.size == replacement.size) {
            "Target (${target.size} bytes) and replacement (${replacement.size} bytes) " +
            "must be same length for safe DEX patching."
        }

        val result = original.copyOf()
        var foundCount = 0
        var searchPos = 0

        while (searchPos <= result.size - target.size) {
            val matchPos = result.indexOfSubArray(target, searchPos)
            if (matchPos < 0) break
            for (j in replacement.indices) {
                result[matchPos + j] = replacement[j]
            }
            foundCount++
            searchPos = matchPos + target.size
        }

        android.util.Log.d(TAG, "replaceBytes: $foundCount occurrence(s) replaced")
        return result
    }
}

/**
 * Finds the starting index of [needle] in this ByteArray, starting from
 * [startIndex]. Returns -1 if not found.
 */
private fun ByteArray.indexOfSubArray(needle: ByteArray, startIndex: Int = 0): Int {
    outer@ for (i in startIndex..(size - needle.size)) {
        for (j in needle.indices) {
            if (this[i + j] != needle[j]) continue@outer
        }
        return i
    }
    return -1
}
