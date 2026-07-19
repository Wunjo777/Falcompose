package com.example.runtime_client.model

/**
 * A complete hot reload patch containing one or more changed classes.
 *
 * Produced by the Patch Builder component (future) and consumed by
 * [HotReloadManager.applyPatch][com.example.runtime_client.core.HotReloadManager.applyPatch].
 *
 * @property id Unique identifier for this patch. Used for logging, tracking,
 *             and duplicate detection.
 * @property classChanges List of modified classes in this patch.
 *                        Order matters: dependencies must appear before dependents
 *                        to ensure correct redefinition.
 * @property sourceModule Gradle module name that produced this patch.
 *                        Useful for multi-module projects where only a subset
 *                        of modules should be hot-reloadable.
 * @property createdAt Epoch millis when this patch was created by the Patch Builder.
 */
data class Patch(
    val id: String,
    val classChanges: List<ClassChange>,
    val sourceModule: String,
    val createdAt: Long
)
