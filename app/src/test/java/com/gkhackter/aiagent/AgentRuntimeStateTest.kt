package com.gkhackter.aiagent

import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.agent.FeedItemType
import com.gkhackter.aiagent.agent.LiveConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AgentRuntimeStateTest {

    @Before
    fun reset() {
        AgentRuntimeState.clearFeed()
        AgentRuntimeState.setState(LiveConnectionState.DISCONNECTED, "तैयार है")
        AgentRuntimeState.setMicMuted(false)
    }

    @Test
    fun streamingAiChunksMergeIntoSingleBubbleWhileMilestonesStaySeparate() {
        AgentRuntimeState.addFeedItem(FeedItemType.USER_TEXT, "Instagram खोलो")
        AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "📱 Instagram खोल रहा हूँ...")
        AgentRuntimeState.addFeedItem(FeedItemType.AI_REPLY, "ठीक है,")
        AgentRuntimeState.addFeedItem(FeedItemType.AI_REPLY, "Instagram खोल दिया है।")

        val items = AgentRuntimeState.feed.value
        assertEquals(3, items.size)
        assertEquals(FeedItemType.USER_TEXT, items[0].type)
        assertEquals(FeedItemType.ACTION_MILESTONE, items[1].type)
        assertEquals("ठीक है, Instagram खोल दिया है।", items[2].text)
    }

    @Test
    fun sessionActiveFlagMatchesConnectionLifecycle() {
        AgentRuntimeState.setState(LiveConnectionState.CONNECTING, "जुड़ रहा है...")
        assertTrue(AgentRuntimeState.isSessionActive.value)

        AgentRuntimeState.setState(LiveConnectionState.CONNECTED_LISTENING, "सुन रहा हूँ")
        assertTrue(AgentRuntimeState.isSessionActive.value)

        AgentRuntimeState.setState(LiveConnectionState.DISCONNECTED, "बंद")
        assertFalse(AgentRuntimeState.isSessionActive.value)
    }
}
