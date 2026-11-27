package io.github.mangi.nexo.agent.packages

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** Bounded, headered comma-separated records. Only empty physical lines outside quotes are skipped. */
internal object WorkshopCsv {
    const val MAX_BYTES = 32 * 1024
    const val MAX_COLUMNS = 64
    const val MAX_FIELD_LENGTH = 4096
    private const val MAX_RECORDS = 256
    private enum class State { START, UNQUOTED, QUOTED, AFTER_QUOTE }

    fun parse(csv: String): List<List<String>> {
        require(csv.length <= MAX_BYTES && csv.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "WORKSHOP_CSV_INPUT_LIMIT" }
        val records = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var state = State.START
        var rowOpen = false
        fun appendField(ch: Char) {
            require(field.length < MAX_FIELD_LENGTH) { "WORKSHOP_CSV_FIELD_LIMIT" }
            field.append(ch)
        }
        fun endField() {
            require(row.size < MAX_COLUMNS) { "WORKSHOP_CSV_COLUMN_LIMIT" }
            row += field.toString()
            field.setLength(0)
            state = State.START
        }
        fun endRow() {
            require(records.size < MAX_RECORDS) { "WORKSHOP_CSV_ROW_LIMIT" }
            endField()
            require(records.firstOrNull()?.size?.let { it == row.size } != false) { "WORKSHOP_CSV_RAGGED_ROW" }
            records += row.toList()
            row.clear()
            rowOpen = false
        }

        var index = if (csv.startsWith('\uFEFF')) 1 else 0
        while (index < csv.length) {
            val ch = csv[index++]
            require((!ch.isISOControl() || ch in "\t\n\r") && ch != '\uFFFE' && ch != '\uFFFF' &&
                (!ch.isHighSurrogate() || csv.getOrNull(index)?.isLowSurrogate() == true) &&
                (!ch.isLowSurrogate() || csv.getOrNull(index - 2)?.isHighSurrogate() == true)) { "WORKSHOP_CSV_CONTROL_CHARACTER" }
            when {
                ch == '\r' || ch == '\n' -> {
                    if (ch == '\r' && csv.getOrNull(index) == '\n') index++
                    if (state == State.QUOTED) appendField('\n') else if (rowOpen) endRow()
                }
                state == State.QUOTED -> {
                    if (ch != '"') appendField(ch)
                    else if (csv.getOrNull(index) == '"') { index++; appendField('"') }
                    else state = State.AFTER_QUOTE
                }
                else -> {
                    rowOpen = true
                    when (ch) {
                        ',' -> endField()
                        '"' -> {
                            require(state == State.START) { "WORKSHOP_CSV_INVALID_QUOTE" }
                            state = State.QUOTED
                        }
                        else -> {
                            require(state != State.AFTER_QUOTE) { "WORKSHOP_CSV_INVALID_QUOTE" }
                            state = State.UNQUOTED
                            appendField(ch)
                        }
                    }
                }
            }
        }
        require(state != State.QUOTED) { "WORKSHOP_CSV_UNCLOSED_QUOTE" }
        if (rowOpen) endRow()
        require(records.isNotEmpty()) { "WORKSHOP_CSV_EMPTY" }
        return records
    }

    fun markdown(csv: String): String {
        val rows = parse(csv)
        val table = StringBuilder()
        var bytes = 0
        fun append(text: String) {
            bytes += text.toByteArray(Charsets.UTF_8).size
            require(bytes <= MAX_BYTES) { "WORKSHOP_CSV_OUTPUT_LIMIT" }
            table.append(text)
        }
        rows.forEachIndexed { index, row ->
            append("|")
            row.forEach { append(" ${escapeMarkdownCell(it)} |") }
            append("\n")
            if (index == 0) append("|" + " --- |".repeat(row.size) + "\n")
        }
        return table.toString()
    }

    fun dedup(csv: String, keyColumns: List<String>?): Pair<String, JSONObject> {
        val rows = parse(csv)
        val header = rows.first()
        val indices = keyColumns?.map { name ->
            val matches = header.indices.filter { header[it] == name }
            require(matches.isNotEmpty()) { "WORKSHOP_CSV_KEY_COLUMN_MISSING" }
            require(matches.size == 1) { "WORKSHOP_CSV_KEY_COLUMN_AMBIGUOUS" }
            matches.single()
        }
        val original = rows.drop(1)
        val kept = original.distinctBy { row -> indices?.map(row::get) ?: row }
        val text = (listOf(header) + kept).joinToString("") { encodeRecord(it) }
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "WORKSHOP_CSV_OUTPUT_LIMIT" }
        return text to JSONObject()
            .put("original_records", original.size).put("deduplicated_records", kept.size)
            .put("header_counted", false).put("equality", "exact_parsed_fields_with_normalized_newlines")
            .put("key_columns", keyColumns?.let { JSONArray(it) } ?: JSONObject.NULL)
            .put("input_sha256", sha256Utf8(csv)).put("input_digest_scope", "supplied_utf8_text_before_csv_parsing_not_file_bytes")
            .put("output_sha256", sha256Utf8(text)).put("output_digest_scope", "normalized_csv_utf8_text")
    }

    fun encodeRecord(row: List<String>): String = row.joinToString(",", postfix = "\n") { cell ->
        if ((row.size == 1 && cell.isEmpty()) || cell.startsWith('\uFEFF') || cell.any { it in ",\"\r\n" }) {
            "\"${cell.replace("\"", "\"\"")}\""
        } else cell
    }

    private fun sha256Utf8(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun escapeMarkdownCell(cell: String) = buildString {
        val firstNonSpace = cell.indexOfFirst { it != ' ' }
        val lastNonSpace = cell.indexOfLast { it != ' ' }
        cell.forEachIndexed { index, ch ->
            when {
                ch == '\n' -> append("<br>")
                ch == '\t' || ch == ' ' && (firstNonSpace < 0 || index < firstNonSpace || index > lastNonSpace) ||
                    ch in "&|<>\\`*_~[]!:@$" || ch == '.' && cell.regionMatches(index - 3, "www.", 0, 4, ignoreCase = true) -> {
                    append("&#"); append(ch.code); append(';')
                }
                else -> append(ch)
            }
        }
    }
}
