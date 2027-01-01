package com.example.diagnostics

/**
 * Tiny JSON encoder for diagnostic JSON Lines. Avoids pulling in a JSON library
 * and never throws on NaN/Infinity (those become null).
 */
object DiagnosticJson {
    fun obj(fields: Map<String, Any?>): String = encode(fields)

    fun encode(value: Any?): String {
        val sb = StringBuilder(128)
        write(sb, value)
        return sb.toString()
    }

    private fun write(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (value) "true" else "false")
            is Int, is Long, is Short, is Byte -> sb.append(value.toString())
            is Float -> writeNumber(sb, value.toDouble())
            is Double -> writeNumber(sb, value)
            is String -> writeString(sb, value)
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (k == null) continue
                    if (!first) sb.append(',')
                    first = false
                    writeString(sb, k.toString())
                    sb.append(':')
                    write(sb, v)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (item in value) {
                    if (!first) sb.append(',')
                    first = false
                    write(sb, item)
                }
                sb.append(']')
            }
            is Array<*> -> write(sb, value.asList())
            is DoubleArray -> write(sb, value.toList())
            is FloatArray -> write(sb, value.map { it.toDouble() })
            is IntArray -> write(sb, value.toList())
            is LongArray -> write(sb, value.toList())
            else -> writeString(sb, value.toString())
        }
    }

    private fun writeNumber(sb: StringBuilder, value: Double) {
        if (!value.isFinite()) {
            sb.append("null")
            return
        }
        // Compact but stable: trim trailing zeros without scientific notation for typical sensor ranges.
        val rounded = String.format(java.util.Locale.US, "%.6f", value)
        var end = rounded.length
        while (end > 0 && rounded[end - 1] == '0') end--
        if (end > 0 && rounded[end - 1] == '.') end--
        sb.append(rounded, 0, end.coerceAtLeast(1))
    }

    private fun writeString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u%04x".format(ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }
}
