package dev.skyward.rf.fr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackExportTest {

    private fun row(unit: String, at: Long, status: String = "") = CommandMessage(
        kind = CommandKind.POSITION,
        team = "MEDIC 1",
        unit = unit,
        lat = 51.5,
        lon = -0.12,
        at = at,
        accuracyM = 8.5,
        status = status,
    )

    @Test
    fun theFileStartsWithAColumnTitle() {
        assertTrue(TrackExport.csv(emptyList()).startsWith(TrackExport.HEADER))
    }

    @Test
    fun oneRowPerUnitNewestLast() {
        val text = TrackExport.csv(listOf(row("B", 2_000), row("A", 1_000)))
        val lines = text.trim().split("\n")
        assertEquals(3, lines.size)
        assertTrue(lines[1].startsWith("A,"))
        assertTrue(lines[2].startsWith("B,"))
    }

    @Test
    fun positionAccuracyAndStatusAreWritten() {
        val line = TrackExport.csv(listOf(row("A", 1_000, TeamSignal.HELP))).trim().split("\n")[1]
        assertEquals("A,help,51.500000,-0.120000,8.500000,1000", line)
    }

    @Test
    fun aUnitWithNoFixAndNoAccuracyLeavesTheCellsEmpty() {
        val line = TrackExport.csv(
            listOf(CommandMessage(kind = CommandKind.POSITION, team = "T", unit = "A", at = 1)),
        ).trim().split("\n")[1]
        assertEquals("A,,,,,1", line)
    }

    @Test
    fun aCommaInANameIsQuotedSoTheRowStaysOneRow() {
        val line = TrackExport.csv(listOf(row("MEDIC, 1", 1_000))).trim().split("\n")[1]
        assertTrue(line.startsWith("\"MEDIC, 1\","))
    }
}
