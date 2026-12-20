package com.gkhackter.aiagent

import com.gkhackter.aiagent.agent.ScreenChangeVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenChangeVerifierTest {

    @Test
    fun detectsScreenChangeAndResetsStallCounter() {
        val v = ScreenChangeVerifier()
        val r1 = v.verify("com.android.chrome", "Hello", "com.android.chrome", "Hello")
        assertFalse(r1.screenChanged)
        assertEquals(1, r1.consecutiveStalls)
        assertNotNull(r1.retryHint)

        val r2 = v.verify("com.android.chrome", "Hello", "com.android.chrome", "Hello")
        assertFalse(r2.screenChanged)
        assertEquals(2, r2.consecutiveStalls)

        val r3 = v.verify("com.android.chrome", "Hello", "com.android.chrome", "New Project Created")
        assertTrue(r3.screenChanged)
        assertEquals(0, r3.consecutiveStalls)
        assertNull(r3.retryHint)
    }

    @Test
    fun detectsPackageSwitchAsScreenChange() {
        val v = ScreenChangeVerifier()
        val r = v.verify("com.android.launcher", "Home", "com.instagram.android", "Home")
        assertTrue(r.screenChanged)
        assertEquals(0, r.consecutiveStalls)
    }
}
