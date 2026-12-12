package dev.skyward.rf.fr

import java.util.Locale

/**
 * The team picture written as CSV, for the after-action review.
 *
 * The router keeps the last report per unit, so one save is what the desk knew at that moment,
 * not a full track. The file is plain text on purpose: a spreadsheet, a map tool and a records
 * clerk can all open it, and the times are epoch milliseconds so no time zone is guessed.
 */
object TrackExport {

    const val HEADER = "unit,status,lat,lon,accuracy_m,at_ms"

    fun csv(rows: List<CommandMessage>): String = buildString {
        append(HEADER).append('\n')
        for (row in rows.sortedBy { it.at }) {
            append(
                listOf(
                    field(row.unit.ifBlank { "unknown device" }),
                    TeamSignal.label(row.status).lowercase(Locale.US),
                    row.lat?.let { format(it) } ?: "",
                    row.lon?.let { format(it) } ?: "",
                    row.accuracyM?.let { format(it) } ?: "",
                    row.at.toString(),
                ).joinToString(","),
            ).append('\n')
        }
    }

    private fun format(value: Double): String = String.format(Locale.US, "%.6f", value)

    /** A comma, a quote or a line break would split the row, so the value is quoted. */
    private fun field(text: String): String =
        if (text.any { it == ',' || it == '"' || it == '\n' }) {
            "\"" + text.replace("\"", "\"\"") + "\""
        } else {
            text
        }
}
