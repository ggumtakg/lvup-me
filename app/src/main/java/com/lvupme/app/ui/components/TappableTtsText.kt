package com.lvupme.app.ui.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lvupme.app.ui.theme.game

data class TtsWordSpan(
    val index: Int,
    val start: Int,
    val endExclusive: Int,
    val word: String
)

object TtsWordTokenizer {
    /**
     * Separates script families so:
     * 1) English/SQL/code identifiers ("negotiate", "JOIN", "Don't", "long-term", "3.14", "C++", "C#")
     *    never swallow attached Korean particles ("negotiate의" -> "negotiate" + "의"),
     * 2) Spaceless Japanese/Chinese sentences split cleanly into Katakana, Kanji, and Hiragana runs,
     * 3) Surrounding punctuation and blank placeholders ("_____") are excluded.
     */
    private val WORD_REGEX = Regex(
        """[A-Za-z0-9\u00C0-\u024F]+(?:['’\-_.][A-Za-z0-9\u00C0-\u024F]+)*(?:\+\+|#)?""" +
            """|[\uAC00-\uD7A3\u3131-\u318E]+(?:['’\-_][\uAC00-\uD7A3\u3131-\u318E]+)*""" +
            """|[\u30A0-\u30FF\u30FC]+""" +
            """|[\u4E00-\u9FFF]+""" +
            """|[\u3040-\u309F]+""" +
            """|[\p{L}\p{N}]+"""
    )

    fun extractWords(text: String, minStartOffset: Int = 0): List<TtsWordSpan> {
        if (text.isBlank()) return emptyList()
        val safeStart = minStartOffset.coerceIn(0, text.length)
        val results = mutableListOf<TtsWordSpan>()
        var idx = 0
        for (match in WORD_REGEX.findAll(text, startIndex = safeStart)) {
            val token = match.value.trim()
            if (token.isNotEmpty()) {
                results += TtsWordSpan(
                    index = idx++,
                    start = match.range.first,
                    endExclusive = match.range.last + 1,
                    word = token
                )
            }
        }
        return results
    }
}

/**
 * Displays [text] where each individual word can be tapped to hear its TTS pronunciation when [ttsEnabled] is true.
 * While a tapped word is actively playing ([activeSpeakKey] == "$keyPrefix:$wordIndex"),
 * that exact word occurrence is highlighted in Sky Blue + ExtraBold + Underline.
 */
@Composable
fun TappableTtsText(
    text: String,
    keyPrefix: String,
    ttsEnabled: Boolean,
    activeSpeakKey: String?,
    onSpeakWord: (word: String, speakKey: String) -> Unit,
    modifier: Modifier = Modifier,
    nonTappablePrefixLength: Int = 0,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip
) {
    if (!ttsEnabled || text.isBlank()) {
        Text(
            text = text,
            modifier = modifier,
            style = style,
            color = color,
            fontWeight = fontWeight,
            textAlign = textAlign,
            maxLines = maxLines,
            overflow = overflow
        )
        return
    }

    val g = MaterialTheme.game
    val slopPx = with(LocalDensity.current) { 10.dp.toPx() }
    val wordSpans = remember(text, nonTappablePrefixLength) {
        TtsWordTokenizer.extractWords(text, minStartOffset = nonTappablePrefixLength)
    }

    val activeIndex: Int? = remember(activeSpeakKey, keyPrefix) {
        val prefix = "$keyPrefix:"
        if (activeSpeakKey != null && activeSpeakKey.startsWith(prefix)) {
            activeSpeakKey.removePrefix(prefix).toIntOrNull()
        } else {
            null
        }
    }

    val highlightColor = g.sky
    val highlightBg = g.skySoft.copy(alpha = 0.70f)

    val annotated: AnnotatedString = remember(text, wordSpans, activeIndex, highlightColor, highlightBg) {
        buildAnnotatedString {
            append(text)
            if (activeIndex != null) {
                val target = wordSpans.firstOrNull { it.index == activeIndex }
                if (target != null && target.start >= 0 && target.endExclusive <= text.length) {
                    addStyle(
                        style = SpanStyle(
                            color = highlightColor,
                            fontWeight = FontWeight.ExtraBold,
                            textDecoration = TextDecoration.Underline,
                            background = highlightBg
                        ),
                        start = target.start,
                        end = target.endExclusive
                    )
                }
            }
        }
    }

    var layoutResult by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    val currentOnSpeakWord by rememberUpdatedState(onSpeakWord)

    val tapModifier = if (wordSpans.isNotEmpty()) {
        Modifier.pointerInput(text, keyPrefix, wordSpans, slopPx) {
            detectTapGestures { pos ->
                val layout = layoutResult ?: return@detectTapGestures
                if (layout.lineCount == 0) return@detectTapGestures
                val offset = layout.getOffsetForPosition(pos)
                val line = layout.getLineForOffset(offset.coerceIn(0, text.length))
                val withinHorizontalBounds =
                    pos.x >= (layout.getLineLeft(line) - slopPx) && pos.x <= (layout.getLineRight(line) + slopPx)
                val withinVerticalBounds =
                    pos.y >= (layout.getLineTop(line) - slopPx) && pos.y <= (layout.getLineBottom(line) + slopPx)
                if (!withinHorizontalBounds || !withinVerticalBounds) return@detectTapGestures

                val hit = wordSpans.firstOrNull { offset >= it.start && offset < it.endExclusive }
                    ?: wordSpans.firstOrNull {
                        offset == it.endExclusive && pos.x <= layout.getLineRight(line) + (slopPx * 0.5f)
                    }
                if (hit != null) {
                    currentOnSpeakWord(hit.word, "$keyPrefix:${hit.index}")
                }
            }
        }
    } else {
        Modifier
    }

    Text(
        text = annotated,
        modifier = modifier.then(tapModifier),
        style = style,
        color = color,
        fontWeight = fontWeight,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = overflow,
        onTextLayout = { layoutResult = it }
    )
}
