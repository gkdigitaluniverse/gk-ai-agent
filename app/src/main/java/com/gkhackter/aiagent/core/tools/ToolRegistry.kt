package com.gkhackter.aiagent.core.tools

import java.util.concurrent.ConcurrentHashMap

/**
 * Central deterministic registry & dispatcher for all feature ToolModules.
 * Enforces:
 * 1. Unique tool names (rejects accidental collisions across modules).
 * 2. Required parameter validation before execution.
 * 3. Session taint-policy enforcement (`allowWhenTainted == false` blocked on tainted sessions).
 * 4. Optional pre-execution `ToolExecutionGate` (Module J safety cage).
 * 5. Safe exception containment so a single tool crash never kills AgentLoop.
 */
class ToolRegistry(
    private val executionGate: ToolExecutionGate? = null
) {
    private data class BoundTool(
        val spec: ToolSpec,
        val module: ToolModule
    )

    private val bindings = ConcurrentHashMap<String, BoundTool>()

    @Synchronized
    fun register(module: ToolModule) {
        for (spec in module.specs) {
            require(spec.name.isNotBlank()) {
                "ToolSpec name cannot be blank in module '${module.moduleId}'"
            }
            require(!bindings.containsKey(spec.name)) {
                "Duplicate tool name '${spec.name}' already registered by module '${bindings[spec.name]?.module?.moduleId}'"
            }
        }
        for (spec in module.specs) {
            bindings[spec.name] = BoundTool(spec = spec, module = module)
        }
    }

    fun listSpecs(moduleId: String? = null): List<ToolSpec> {
        val all = bindings.values.map { it.spec }
        return if (moduleId == null) {
            all.sortedBy { it.name }
        } else {
            all.filter { it.moduleId == moduleId }.sortedBy { it.name }
        }
    }

    fun findSpec(name: String): ToolSpec? = bindings[name]?.spec

    suspend fun execute(
        name: String,
        args: Map<String, Any?>,
        context: ToolContext
    ): ToolResult {
        val bound = bindings[name]
            ?: return ToolResult.error(
                errorCode = ERR_TOOL_NOT_FOUND,
                message = "Unknown tool: '$name'"
            )

        // 1. Validate required parameters
        for (param in bound.spec.params) {
            if (param.required) {
                val value = args[param.name]
                if (value == null || (value is String && value.isBlank())) {
                    return ToolResult.error(
                        errorCode = ERR_MISSING_REQUIRED_PARAM,
                        message = "Missing required parameter '${param.name}' for tool '$name'"
                    )
                }
            }
        }

        // 2. Anti-poisoning taint gate (Module I)
        if (context.untrustedInputTainted && !bound.spec.allowWhenTainted) {
            return ToolResult.error(
                errorCode = ERR_TAINT_POLICY_BLOCKED,
                message = "Tool '$name' is blocked while session contains untrusted external input"
            )
        }

        // 3. Pre-execution safety gate (Module J)
        if (executionGate != null) {
            val gateDecision = executionGate.evaluate(bound.spec, args, context)
            if (!gateDecision.allowed) {
                return ToolResult.error(
                    errorCode = gateDecision.errorCode.ifBlank { ERR_GATE_BLOCKED },
                    message = gateDecision.reason.ifBlank { "Execution blocked by safety gate for '$name'" }
                )
            }
        }

        // 4. Execute safely with exception containment
        return try {
            bound.module.run(name, args, context)
        } catch (t: Throwable) {
            ToolResult.error(
                errorCode = ERR_TOOL_EXECUTION_FAILED,
                message = "Tool '$name' failed: ${t.message ?: t::class.java.simpleName}"
            )
        }
    }

    companion object {
        const val ERR_TOOL_NOT_FOUND = "TOOL_NOT_FOUND"
        const val ERR_MISSING_REQUIRED_PARAM = "MISSING_REQUIRED_PARAM"
        const val ERR_TAINT_POLICY_BLOCKED = "TAINT_POLICY_BLOCKED"
        const val ERR_GATE_BLOCKED = "GATE_BLOCKED"
        const val ERR_TOOL_EXECUTION_FAILED = "TOOL_EXECUTION_FAILED"
    }
}
