package com.gkhackter.aiagent.modules.scripts

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JsonActionDslEngineTest {

    private val resolver = WeightedSelectorResolver()

    @Test
    fun selectorPriority_ranksResourceIdOverContentDescOverExactTextOverRoleBounds() {
        val byResourceId = DslUiNode(nodeId = "n_id", resourceId = "com.app:id/send_btn")
        val byContentDesc = DslUiNode(nodeId = "n_desc", contentDesc = "Send message")
        val byExactText = DslUiNode(nodeId = "n_text", text = "Send")
        val byRoleBounds = DslUiNode(
            nodeId = "n_rb",
            role = "button",
            bounds = DslBounds(100, 200, 300, 260)
        )

        val selector = DslSelector(
            resourceId = "com.app:id/send_btn",
            contentDesc = "Send message",
            exactText = "Send",
            role = "button",
            bounds = DslBounds(100, 200, 300, 260)
        )

        assertEquals("n_id", resolver.resolve(selector, listOf(byRoleBounds, byExactText, byContentDesc, byResourceId))?.node?.nodeId)
        assertEquals("n_desc", resolver.resolve(selector, listOf(byRoleBounds, byExactText, byContentDesc))?.node?.nodeId)
        assertEquals("n_text", resolver.resolve(selector, listOf(byRoleBounds, byExactText))?.node?.nodeId)
        assertEquals("n_rb", resolver.resolve(selector, listOf(byRoleBounds))?.node?.nodeId)
    }

    @Test
    fun selectorFallback_rolePlusBoundsMatchesHighIouAndRejectsDisjointBounds() {
        val selector = DslSelector(
            role = "button",
            bounds = DslBounds(10, 10, 110, 60)
        )
        val matchingNode = DslUiNode(
            nodeId = "close_match",
            role = "Button",
            bounds = DslBounds(14, 12, 112, 62)
        )
        val disjointNode = DslUiNode(
            nodeId = "far_away",
            role = "image",
            bounds = DslBounds(500, 500, 600, 600)
        )

        val match = resolver.resolve(selector, listOf(disjointNode, matchingNode))
        assertNotNull(match)
        assertEquals("close_match", match!!.node.nodeId)
        assertTrue(match.matchedAttributes.containsAll(listOf("role", "bounds")))

        val noMatch = resolver.resolve(selector, listOf(disjointNode))
        assertNull(noMatch)
    }

    @Test
    fun jsonParser_roundTripsScriptWithClampedPacingAndVariables() {
        val original = DslScript(
            scriptId = "send_hello",
            name = "Send Greeting",
            version = 2,
            targetPackage = "com.example.chat",
            defaultPacingMs = 50L, // clamps to 100ms
            steps = listOf(
                DslStep(
                    id = "s1",
                    action = DslActionType.SET_TEXT,
                    selector = DslSelector(resourceId = "com.example.chat:id/input"),
                    value = "{{greeting}}",
                    waitAfterMs = 999L // clamps to 200ms
                ),
                DslStep(
                    id = "s2",
                    action = DslActionType.CLICK,
                    selector = DslSelector(contentDesc = "Send", role = "button", bounds = DslBounds(1, 2, 30, 40)),
                    waitAfterMs = 150L
                )
            )
        )

        val json = DslJsonParser.toJson(original)
        val parsed = DslJsonParser.parse(json)

        assertEquals("send_hello", parsed.scriptId)
        assertEquals(2, parsed.version)
        assertEquals(100L, parsed.defaultPacingMs)
        assertEquals(2, parsed.steps.size)
        assertEquals(200L, parsed.steps[0].waitAfterMs)
        assertEquals("{{greeting}}", parsed.steps[0].value)
        assertEquals(30, parsed.steps[1].selector?.bounds?.right)
    }

    @Test
    fun engineExecute_replaysZeroApiWithTemplateSubstitutionAndClampedPacing() = runBlocking {
        val driver = FakeDslDriver(
            nodes = listOf(
                DslUiNode(nodeId = "input_1", resourceId = "com.chat:id/box", isEditable = true),
                DslUiNode(nodeId = "send_1", contentDesc = "Send", isClickable = true),
                DslUiNode(nodeId = "msg_1", text = "Jay Shree Ram")
            )
        )
        val engine = JsonActionDslEngine(driver)
        val script = DslScript(
            scriptId = "greet",
            name = "Greet",
            steps = listOf(
                DslStep("type", DslActionType.SET_TEXT, DslSelector(resourceId = "com.chat:id/box"), value = "{{msg}}", waitAfterMs = 10L),
                DslStep("tap_send", DslActionType.CLICK, DslSelector(contentDesc = "Send"), waitAfterMs = 500L),
                DslStep("verify", DslActionType.ASSERT_TEXT, value = "{{msg}}")
            )
        )

        val report = engine.execute(script, variables = mapOf("msg" to "Jay Shree Ram"))
        assertEquals(DslRunStatus.SUCCEEDED, report.status)
        assertEquals(0, report.apiCallsUsed)
        assertEquals(3, report.stepsExecuted)
        assertEquals(listOf("Jay Shree Ram"), driver.typedTexts)
        assertEquals(listOf("send_1"), driver.clickedIds)
        assertTrue(driver.sleeps.all { it in DslConstants.MIN_PACING_MS..DslConstants.MAX_PACING_MS })
    }

    @Test
    fun engineExecute_returnsHealingRequiredOnRequiredSelectorMissAndSkipsOptional() = runBlocking {
        val driver = FakeDslDriver(
            nodes = listOf(DslUiNode(nodeId = "only_one", text = "Continue"))
        )
        val engine = JsonActionDslEngine(driver)

        val script = DslScript(
            scriptId = "heal_test",
            name = "Heal Test",
            steps = listOf(
                DslStep("opt_popup", DslActionType.CLICK, DslSelector(exactText = "Maybe Later"), optional = true),
                DslStep("broken_btn", DslActionType.CLICK, DslSelector(resourceId = "com.app:id/missing_btn"), maxRetries = 2),
                DslStep("unreachable", DslActionType.CLICK, DslSelector(exactText = "Continue"))
            )
        )

        val report = engine.execute(script)
        assertEquals(DslRunStatus.HEALING_REQUIRED, report.status)
        assertEquals("broken_btn", report.failedStepId)
        assertEquals("com.app:id/missing_btn", report.failedSelector?.resourceId)
        assertEquals(2, report.stepsExecuted)
        assertTrue(driver.clickedIds.isEmpty())
    }

    private class FakeDslDriver(
        private val nodes: List<DslUiNode>
    ) : DslExecutionDriver {
        val clickedIds = mutableListOf<String>()
        val typedTexts = mutableListOf<String>()
        val sleeps = mutableListOf<Long>()

        override suspend fun snapshotNodes(): List<DslUiNode> = nodes
        override suspend fun click(node: DslUiNode): Boolean {
            clickedIds.add(node.nodeId)
            return true
        }
        override suspend fun longClick(node: DslUiNode): Boolean = true
        override suspend fun setText(node: DslUiNode, text: String): Boolean {
            typedTexts.add(text)
            return true
        }
        override suspend fun swipe(spec: String): Boolean = true
        override suspend fun pressBack(): Boolean = true
        override suspend fun sleepMs(durationMs: Long) {
            sleeps.add(durationMs)
        }
    }
}
