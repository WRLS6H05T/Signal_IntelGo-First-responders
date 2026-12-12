package dev.skyward.rf.fr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamSignalTest {

    @Test
    fun everyCodeHasPlainWords() {
        for (code in listOf(
            TeamSignal.EN_ROUTE,
            TeamSignal.ON_SCENE,
            TeamSignal.CLEAR,
            TeamSignal.SAFE,
            TeamSignal.HELP,
            TeamSignal.WATER,
            TeamSignal.MEDICAL,
            TeamSignal.HOLD,
            TeamSignal.ALL_CLEAR,
            TeamSignal.ROLL_CALL,
        )) {
            assertTrue(code, TeamSignal.isValid(code))
            assertTrue(code, TeamSignal.label(code).isNotBlank())
        }
    }

    @Test
    fun anUnknownCodeHasNoWords() {
        assertFalse(TeamSignal.isValid("panic"))
        assertFalse(TeamSignal.isValid(""))
        assertEquals("", TeamSignal.label("panic"))
    }

    @Test
    fun onlyTheThreeCallsAreCallsForHelp() {
        assertTrue(TeamSignal.isCallForHelp(TeamSignal.HELP))
        assertTrue(TeamSignal.isCallForHelp(TeamSignal.WATER))
        assertTrue(TeamSignal.isCallForHelp(TeamSignal.MEDICAL))
        assertFalse(TeamSignal.isCallForHelp(TeamSignal.ON_SCENE))
        assertFalse(TeamSignal.isCallForHelp(TeamSignal.SAFE))
    }
}
