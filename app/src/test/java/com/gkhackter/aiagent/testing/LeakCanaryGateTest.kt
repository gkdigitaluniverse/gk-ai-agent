package com.gkhackter.aiagent.testing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeakCanaryGateTest {

    @Test
    fun `instrumentation args configure FailTestOnLeakRunListener for Tier 2 KVM CI`() {
        val config = LeakCanaryRunnerConfig()
        val args = config.toInstrumentationArgs()

        assertEquals("leakcanary.FailTestOnLeakRunListener", args["listener"])
        assertEquals("true", args["gkLeakGateEnabled"])
        assertEquals("0", args["gkMaxAllowedLeaks"])
    }

    @Test
    fun `clean Activity, Overlay, and WebView recreation cycles pass with zero leaks`() {
        val evaluator = LeakCanaryGateEvaluator()
        for (cycle in 1..3) {
            evaluator.watch(MonitoredLeakComponent.ACTIVITY, "MainActivity", Any(), cycle)
            evaluator.watch(MonitoredLeakComponent.OVERLAY_WINDOW, "FloatingBubble", Any(), cycle)
            evaluator.watch(MonitoredLeakComponent.WEBVIEW_WORKSPACE, "BrowserWebView", Any(), cycle)
        }

        val report = evaluator.evaluate(isExplicitlyRetained = { false })
        assertTrue(report.passed)
        assertEquals(9, report.totalObserved)
        assertEquals(0, report.retainedCount)
        assertTrue(report.summary.startsWith("PASS:"))
    }

    @Test
    fun `retained WebView or Overlay instance fails the LeakCanary CI gate`() {
        val evaluator = LeakCanaryGateEvaluator()
        val leakedWebView = Any()
        val cleanActivity = Any()

        evaluator.watch(MonitoredLeakComponent.ACTIVITY, "MainActivity", cleanActivity, cycle = 1)
        evaluator.watch(MonitoredLeakComponent.WEBVIEW_WORKSPACE, "BrowserWebView", leakedWebView, cycle = 2)

        val report = evaluator.evaluate(isExplicitlyRetained = { ref -> ref.get() === leakedWebView })
        assertFalse(report.passed)
        assertEquals(2, report.totalObserved)
        assertEquals(1, report.retainedCount)
        assertEquals(MonitoredLeakComponent.WEBVIEW_WORKSPACE, report.leaks.single().component)
        assertTrue(report.summary.contains("WEBVIEW_WORKSPACE:BrowserWebView@cycle2"))
    }
}
