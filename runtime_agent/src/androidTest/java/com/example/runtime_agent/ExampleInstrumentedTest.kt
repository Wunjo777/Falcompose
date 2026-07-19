package com.example.runtime_agent

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Quick smoke test to verify the test infrastructure is properly configured.
 *
 * For comprehensive tests, see:
 * - [AgentInitTest] — JVMTI agent lifecycle
 * - [RedefineClassTest] — Class redefinition pipeline
 * - [ComposeInvalidationTest] — Compose recomposition after hot reload
 */
class ExampleInstrumentedTest {
    @Test
    fun testPackageName_containsRuntimeAgent() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(
            "Package name should contain 'runtime_agent'",
            appContext.packageName.contains("runtime_agent")
        )
    }
}
