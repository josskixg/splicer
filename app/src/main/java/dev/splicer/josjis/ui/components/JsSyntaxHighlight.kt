package dev.splicer.josjis.ui.components

import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import dev.splicer.josjis.ui.theme.SplicerPalette

enum class JsTokKind { KEYWORD, STRING, NUMBER, COMMENT }

data class JsTokSpan(val start: Int, val end: Int, val kind: JsTokKind)

private val jsKeywords = setOf(
    "const", "let", "var", "function", "return", "if", "else", "for", "while",
    "try", "catch", "finally", "throw", "new", "typeof", "true", "false", "null",
    "undefined", "this", "break", "continue", "switch", "case", "default", "import", "export"
)

fun tokenizeJsForHighlight(src: String): List<JsTokSpan> {
    val out = ArrayList<JsTokSpan>()
    val n = src.length
    var i = 0
    while (i < n) {
        val c = src[i]
        val next = if (i + 1 < n) src[i + 1] else '\u0000'
        when {
            c == '/' && next == '/' -> {
                val end = src.indexOf('\n', i).let { if (it < 0) n else it }
                out.add(JsTokSpan(i, end, JsTokKind.COMMENT))
                i = end
            }
            c == '/' && next == '*' -> {
                val close = src.indexOf("*/", i + 2)
                val end = if (close < 0) n else close + 2
                out.add(JsTokSpan(i, end, JsTokKind.COMMENT))
                i = end
            }
            c == '"' || c == '\'' || c == '`' -> {
                var j = i + 1
                while (j < n) {
                    if (src[j] == '\\' && j + 1 < n) {
                        j += 2
                    } else if (src[j] == c) {
                        j++
                        break
                    } else {
                        j++
                    }
                }
                out.add(JsTokSpan(i, j, JsTokKind.STRING))
                i = j
            }
            c.isDigit() -> {
                var j = i + 1
                while (j < n && (src[j].isLetterOrDigit() || src[j] == '.' || src[j] == '_')) j++
                out.add(JsTokSpan(i, j, JsTokKind.NUMBER))
                i = j
            }
            c.isLetter() || c == '_' || c == '$' -> {
                var j = i + 1
                while (j < n && (src[j].isLetterOrDigit() || src[j] == '_' || src[j] == '$')) j++
                val word = src.substring(i, j)
                if (word in jsKeywords) out.add(JsTokSpan(i, j, JsTokKind.KEYWORD))
                i = j
            }
            else -> i++
        }
    }
    return out
}

class JsSyntaxVisualTransformation(private val palette: SplicerPalette) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val styled = AnnotatedString.Builder(raw).apply {
            tokenizeJsForHighlight(raw).forEach { span ->
                val style = when (span.kind) {
                    JsTokKind.KEYWORD -> SpanStyle(color = palette.cyan, fontWeight = FontWeight.SemiBold)
                    JsTokKind.STRING -> SpanStyle(color = palette.green)
                    JsTokKind.NUMBER -> SpanStyle(color = palette.amber)
                    JsTokKind.COMMENT -> SpanStyle(color = palette.textMuted)
                }
                addStyle(style, span.start, span.end)
            }
        }.toAnnotatedString()
        return TransformedText(styled, OffsetMapping.Identity)
    }
}
