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
}
