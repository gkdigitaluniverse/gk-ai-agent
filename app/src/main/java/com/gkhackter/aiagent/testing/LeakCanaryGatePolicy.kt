package com.gkhackter.aiagent.testing

import java.lang.ref.WeakReference

/**
 * Component categories monitored by the Tier 2 KVM CI LeakCanary Instrumentation Gate.
 */
enum class MonitoredLeakComponent {
    ACTIVITY,
    OVERLAY_WINDOW,
    WEBVIEW_WORKSPACE
}

/**
 * Single object retention check captured after a recreation & GC cycle.
 */
data class LeakObservation(
    val component: MonitoredLeakComponent,
    val label: String,
    val retainedAfterCycle: Boolean,
    val recreationCycle: Int
)

/**
 * Aggregated result emitted by [LeakCanaryGateEvaluator].
 */
data class LeakGateReport(
    val totalObserved: Int,
    val retainedCount: Int,
    val leaks: List<LeakObservation>,
    val passed: Boolean,
    val summary: String
)

/**
 * Configuration mirroring LeakCanary's `FailTestOnLeakRunListener` Tier 2 CI wiring.
 */
data class LeakCanaryRunnerConfig(
    val runListenerClass: String = FAIL_TEST_ON_LEAK_LISTENER,
    val enableInTier2KvmCi: Boolean = true,
    val maxAllowedRetainedObjects: Int = 0,
    val recreationCyclesPerComponent: Int = 3
) {
    fun toInstrumentationArgs(): Map<String, String> = mapOf(
        "listener" to runListenerClass,
        "gkLeakGateEnabled" to enableInTier2KvmCi.toString(),
        "gkMaxAllowedLeaks" to maxAllowedRetainedObjects.toString(),
        "gkRecreationCycles" to recreationCyclesPerComponent.toString()
    )

    companion object {
        const val FAIL_TEST_ON_LEAK_LISTENER: String = "leakcanary.FailTestOnLeakRunListener"
    }
}

/**
 * Phase 6 — Step 58: LeakCanary Instrumentation Gate Evaluator.
 *
 * Tracks weak references across Activity, Overlay, and WebView recreation cycles
 * and enforces a zero-retained-object gate matching `leakcanary.FailTestOnLeakRunListener`.
 */
class LeakCanaryGateEvaluator(
    val config: LeakCanaryRunnerConfig = LeakCanaryRunnerConfig()
) {
    private data class TrackedRef(
        val component: MonitoredLeakComponent,
        val label: String,
        val cycle: Int,
        val weakRef: WeakReference<Any>
    )

    private val tracked = mutableListOf<TrackedRef>()

    fun watch(component: MonitoredLeakComponent, label: String, instance: Any, cycle: Int) {
        tracked.add(
            TrackedRef(
                component = component,
                label = label,
                cycle = cycle,
                weakRef = WeakReference(instance)
            )
        )
    }

    fun evaluate(isExplicitlyRetained: (WeakReference<Any>) -> Boolean = { it.get() != null }): LeakGateReport {
        val leaks = tracked.mapNotNull { entry ->
            if (isExplicitlyRetained(entry.weakRef)) {
                LeakObservation(
                    component = entry.component,
                    label = entry.label,
                    retainedAfterCycle = true,
                    recreationCycle = entry.cycle
                )
            } else {
                null
            }
        }

        val passed = leaks.size <= config.maxAllowedRetainedObjects
        val summary = if (passed) {
            "PASS: 0 leaks detected across ${tracked.size} watched Activity/Overlay/WebView references."
        } else {
            val detail = leaks.joinToString(", ") { "${it.component.name}:${it.label}@cycle${it.recreationCycle}" }
            "FAIL: ${leaks.size} leaked object(s) detected [$detail]."
        }

        return LeakGateReport(
            totalObserved = tracked.size,
            retainedCount = leaks.size,
            leaks = leaks,
            passed = passed,
            summary = summary
        )
    }

    fun clear() {
        tracked.clear()
    }
}
