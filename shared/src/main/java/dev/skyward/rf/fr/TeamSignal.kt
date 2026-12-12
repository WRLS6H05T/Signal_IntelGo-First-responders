package dev.skyward.rf.fr

/**
 * The short status a unit reports with its position, and the words that are shown for it.
 *
 * A status travels as a code so the desk and the phone cannot drift apart on spelling, and is
 * read as plain words on screen so nobody needs training to use it. "Help" is the one code the
 * desk draws in red: it keeps repeating with every position until the responder sets another
 * status, so a lost link cannot make a call for help look like a quiet unit.
 */
object TeamSignal {

    const val EN_ROUTE = "enroute"
    const val ON_SCENE = "onscene"
    const val CLEAR = "clear"
    const val SAFE = "safe"
    const val HELP = "help"
    const val WATER = "water"
    const val MEDICAL = "medical"
    const val HOLD = "hold"
    const val ALL_CLEAR = "allclear"

    /** Sent by the desk, not by a unit: it asks every phone to confirm its crew. */
    const val ROLL_CALL = "par"

    private val codes = setOf(
        EN_ROUTE,
        ON_SCENE,
        CLEAR,
        SAFE,
        HELP,
        WATER,
        MEDICAL,
        HOLD,
        ALL_CLEAR,
        ROLL_CALL,
    )

    /** True for a code a receiver knows. A blank status is always allowed and is not a code. */
    fun isValid(code: String): Boolean = code in codes

    /** True when the code asks for something rather than describing where the unit is. */
    fun isCallForHelp(code: String): Boolean =
        code == HELP || code == WATER || code == MEDICAL

    /** The plain words for a code, or an empty string for a status that was not set. */
    fun label(code: String): String = when (code) {
        EN_ROUTE -> "EN ROUTE"
        ON_SCENE -> "ON SCENE"
        CLEAR -> "CLEAR"
        SAFE -> "CREW SAFE"
        HELP -> "HELP"
        WATER -> "NEED WATER"
        MEDICAL -> "NEED MEDICAL"
        HOLD -> "HOLD POSITION"
        ALL_CLEAR -> "ALL CLEAR"
        ROLL_CALL -> "ROLL CALL"
        else -> ""
    }
}
