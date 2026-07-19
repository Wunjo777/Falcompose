package com.example.runtime_client.model

/**
 * Sealed class representing the result of a hot reload operation.
 *
 * All public API methods in [HotReload][com.example.runtime_client.HotReload]
 * return [HotReloadResult] to allow callers to handle both success and failure
 * cases explicitly — no exceptions for control flow.
 */
sealed class HotReloadResult {

    /**
     * Operation completed successfully.
     *
     * @property message Human-readable description of what was accomplished.
     * @property patchId ID of the applied patch, if the operation involved one.
     */
    data class Success(
        val message: String,
        val patchId: String? = null
    ) : HotReloadResult()

    /**
     * Operation failed.
     *
     * @property reason Machine-readable error code (e.g. "NATIVE_LIBRARY_NOT_FOUND",
     *                  "PATCH_VERIFICATION_FAILED", "CLASS_REDEFINITION_FAILED").
     * @property message Human-readable error description suitable for developer logs.
     * @property cause The underlying exception, if any.
     */
    data class Failure(
        val reason: String,
        val message: String,
        val cause: Throwable? = null
    ) : HotReloadResult()
}
