package com.oforomar.radiorecorder.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenNavigationTest {

    @Test
    fun allScreensRoundTripThroughSavedKey() {
        val screens = listOf(
            Screen.Home,
            Screen.PickSchedule,
            Screen.Edit(null),
            Screen.Edit(42L),
            Screen.Recordings(7L),
            Screen.Settings,
        )
        screens.forEach { screen ->
            assertEquals(screen, Screen.fromSavedKey(screen.toSavedKey()))
        }
    }

    @Test
    fun corruptedSavedKeysFallBackSafely() {
        assertEquals(Screen.Home, Screen.fromSavedKey(""))
        assertEquals(Screen.Home, Screen.fromSavedKey("unknown"))
        assertEquals(Screen.Home, Screen.fromSavedKey("recordings:not_a_number"))
        assertEquals(Screen.Edit(null), Screen.fromSavedKey("edit:not_a_number"))
    }

    @Test
    fun backStackPreservesNestedFlowAndSerializesCleanly() {
        var stack: List<Screen> = listOf(Screen.Home)
        stack = pushScreen(stack, Screen.PickSchedule)
        stack = pushScreen(stack, Screen.Edit(null))
        assertEquals(listOf(Screen.Home, Screen.PickSchedule, Screen.Edit(null)), stack)

        val serialized = serializeBackStack(stack)
        assertEquals(stack, deserializeBackStack(serialized))

        // Popping from manual edit returns to PickSchedule, not straight to Home.
        stack = popScreen(stack)
        assertEquals(listOf(Screen.Home, Screen.PickSchedule), stack)

        // Popping again returns to Home and stays at Home.
        stack = popScreen(stack)
        assertEquals(listOf(Screen.Home), stack)
        assertEquals(listOf(Screen.Home), popScreen(stack))
    }

    @Test
    fun deserializeBackStackAlwaysAnchorsAtHome() {
        assertEquals(listOf(Screen.Home), deserializeBackStack(""))
        assertEquals(listOf(Screen.Home, Screen.Settings), deserializeBackStack("settings"))
    }
}
