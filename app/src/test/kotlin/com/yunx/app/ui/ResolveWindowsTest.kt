package com.yunx.app.ui

import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ResolveWindowsTest {
    @Test
    fun closeOnlyRemovesTargetAndNeverReusesItsId() {
        val windows = ResolveWindows(SavedStateHandle())
        windows.pending[1] = "first" to "1234"
        windows.add()
        windows.pending[2] = "second" to "5678"
        windows.add()
        windows.select(2)
        windows.close(2)
        assertEquals(3, windows.active)
        assertEquals("first" to "1234", windows.pending[1])
        assertFalse(windows.pending.containsKey(2))
        windows.close(3)
        windows.close(1)
        assertEquals(listOf(1), windows.ids)
        windows.add()
        assertEquals(4, windows.active)
    }

    @Test
    fun restoreSelectionAndIgnoreStaleClicks() {
        val saved = SavedStateHandle()
        ResolveWindows(saved).apply {
            add()
            add()
            select(2)
        }
        val restored = ResolveWindows(saved)
        restored.close(1)
        restored.select(1)
        assertEquals(listOf(2, 3), restored.ids)
        assertEquals(2, restored.active)
    }
}
