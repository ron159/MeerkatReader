package com.jocmp.capy

data class MacroProcessor(
    val template: String,
    val substitutions: Map<String, String>,
    val openTag: String = OPEN_TAG,
    val closeTag: String = CLOSE_TAG,
) {
    val renderedText: String by lazy { process() }

    companion object {
        const val OPEN_TAG = "{{"
        const val CLOSE_TAG = "}}"
    }
}

private fun MacroProcessor.process(): String {
    if (template.isEmpty() || openTag.isEmpty() || closeTag.isEmpty()) {
        return template
    }

    val estimatedExtra = substitutions["body"]?.length ?: 0
    val result = StringBuilder(template.length + estimatedExtra + 512)
    val openLen = openTag.length
    val closeLen = closeTag.length
    val len = template.length
    var cursor = 0

    while (cursor < len) {
        val openPos = template.indexOf(openTag, cursor)
        if (openPos < 0) {
            result.append(template, cursor, len)
            break
        }

        val closePos = template.indexOf(closeTag, openPos + openLen)
        if (closePos < 0) {
            result.append(template, cursor, len)
            break
        }

        val nestedOpen = if (openTag != closeTag) {
            template.indexOf(openTag, openPos + openLen)
        } else {
            -1
        }

        if (nestedOpen in 0 until closePos) {
            result.append(template, cursor, nestedOpen)
            cursor = nestedOpen
            continue
        }

        result.append(template, cursor, openPos)
        val key = template.substring(openPos + openLen, closePos)
        val replacement = substitutions[key]
        if (replacement != null) {
            result.append(replacement)
        } else {
            result.append(template, openPos, closePos + closeLen)
        }
        cursor = closePos + closeLen
    }

    return result.toString()
}
