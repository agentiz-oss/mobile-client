// Adapted from FuwaGit (https://github.com/JamGmilk/FuwaGit), MIT License.
//
// MIT License
//
// Copyright (c) 2026 JamGmilk
//
// Permission is hereby granted, free of charge, to any person obtaining a copy
// of this software and associated documentation files (the "Software"), to deal
// in the Software without restriction, including without limitation the rights
// to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
// copies of the Software, and to permit persons to whom the Software is
// furnished to do so, subject to the following conditions:
//
// The above copyright notice and this permission notice shall be included in all
// copies or substantial portions of the Software.
//
// THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
// IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
// FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
// AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
// LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
// OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
// SOFTWARE.
//
// Deviations from upstream, all forced by this codebase rather than preference: material3 and
// string resources are replaced with the kit's tokens and the app's string tables, the root
// LazyColumn became a plain Column (a page is one vertical scroller, and a nested LazyColumn there
// cannot measure), the per-line horizontal scroll became one shared ScrollState per file so lines
// move together while the line-number gutter stays pinned, and the palette is derived from the
// kit's tones instead of two fixed sets, so it follows the theme and the accent.
package com.example.app.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.app.diff.DiffHunk
import com.example.app.diff.DiffLine
import com.example.app.diff.DiffLineType
import com.example.app.diff.FileDiff
import com.example.app.diff.InlineDiff
import com.example.app.i18n.strings
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.softColor
import cx.m42.superizer.kit.textColor
import cx.m42.superizer.kit.textStyles

/**
 * The colours of a diff, taken from the kit's tones: an addition wears "success", a deletion
 * "danger", each as the tone's soft fill behind the line and its readable text colour on it — so
 * the diff follows the light and the dark theme without a second set to keep in step.
 *
 * The word-level highlight is the same soft fill again: laid over the line's own stripe the two
 * stack, which is what makes the changed span denser than the rest of its line.
 */
@Immutable
data class DiffPalette(
    val addedBackground: Color,
    val addedText: Color,
    val deletedBackground: Color,
    val deletedText: Color,
    val addedHighlight: Color,
    val deletedHighlight: Color,
) {
    companion object {
        /** The palette of the theme in force. */
        @Composable
        @ReadOnlyComposable
        fun current(): DiffPalette = DiffPalette(
            addedBackground = Tone.Success.softColor(),
            addedText = Tone.Success.textColor(),
            deletedBackground = Tone.Danger.softColor(),
            deletedText = Tone.Danger.textColor(),
            addedHighlight = Tone.Success.softColor(),
            deletedHighlight = Tone.Danger.softColor(),
        )
    }
}

private val GutterNumberWidth = 40.dp
private val GutterMarkerWidth = 16.dp

/** What every cell of the viewer needs and none of them should look up again. */
private class DiffLook(
    val palette: DiffPalette,
    val code: TextStyle,
    val number: TextStyle,
    val lineHeight: Dp,
    val context: Color,
    val quiet: Color,
    val absent: Color,
)

/**
 * One file of a parsed patch: its hunks with a pinned line-number gutter and one horizontal
 * scroll shared by every line, so long lines pan together instead of each on its own.
 *
 * Renders the hunks only — the file's name, counters and collapse control belong to whatever
 * card this is embedded in, which already knows how the app draws headers.
 *
 * [split] lays the old and the new text side by side, each half with its own gutter and its own
 * sideways scroll. It needs a wide window, so the caller decides (by window class); unified is the
 * form that fits anywhere.
 */
@Composable
fun DiffViewer(
    fileDiff: FileDiff,
    modifier: Modifier = Modifier,
    palette: DiffPalette = DiffPalette.current(),
    split: Boolean = false,
) {
    if (fileDiff.isBinary) {
        Indicator(strings.diffBinary, modifier)
        return
    }
    if (fileDiff.hunks.isEmpty()) {
        Indicator(strings.diffNoLines, modifier)
        return
    }

    val code = Kit.typography.mono
    val look = DiffLook(
        palette = palette,
        code = code,
        // Line numbers sit in the same row as the code, just smaller.
        number = Kit.textStyles.monoSmall.copy(lineHeight = code.lineHeight),
        // Every diff row is forced to exactly one text line of height: the gutter and the code are
        // separate columns, and only equal row heights keep a number aligned with its line.
        lineHeight = with(LocalDensity.current) { code.lineHeight.toDp() },
        context = Kit.colors.foreground,
        quiet = Kit.colors.mutedForeground,
        absent = Kit.colors.muted,
    )
    val leftScroll = rememberScrollState()
    val rightScroll = rememberScrollState()

    Column(modifier = modifier.fillMaxWidth().testTag(if (split) "diff:split" else "diff:unified")) {
        fileDiff.hunks.forEach { hunk ->
            HunkHeader(hunk.header, look)
            if (split) SplitHunk(hunk, leftScroll, rightScroll, look) else UnifiedHunk(hunk, leftScroll, look)
        }
    }
}

@Composable
private fun HunkHeader(header: String, look: DiffLook) {
    BasicText(
        text = header,
        style = look.number.copy(color = look.quiet),
        maxLines = 1,
        modifier = Modifier
            .fillMaxWidth()
            .background(Kit.colors.muted)
            .padding(horizontal = Kit.spacing.md, vertical = 5.dp),
    )
}

@Composable
private fun UnifiedHunk(hunk: DiffHunk, scroll: ScrollState, look: DiffLook) {
    LinesPane(
        lines = hunk.lines,
        numbers = listOf({ it.oldLineNumber }, { it.newLineNumber }),
        scroll = scroll,
        look = look,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SplitHunk(hunk: DiffHunk, leftScroll: ScrollState, rightScroll: ScrollState, look: DiffLook) {
    val rows = remember(hunk) { splitRows(hunk.lines) }
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        LinesPane(
            lines = rows.map { it.first },
            numbers = listOf { it.oldLineNumber },
            scroll = leftScroll,
            look = look,
            modifier = Modifier.weight(1f),
        )
        Box(Modifier.width(1.dp).fillMaxHeight().background(Kit.colors.border))
        LinesPane(
            lines = rows.map { it.second },
            numbers = listOf { it.newLineNumber },
            scroll = rightScroll,
            look = look,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * The rows of a side-by-side hunk: a context line sits on both sides, and a run of deletions is
 * paired line by line with the additions that follow it — the shape "these lines became those" has
 * in a unified patch. Whichever run is longer leaves the other side empty for its tail.
 */
internal fun splitRows(lines: List<DiffLine>): List<Pair<DiffLine?, DiffLine?>> {
    val rows = mutableListOf<Pair<DiffLine?, DiffLine?>>()
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        when (line.lineType) {
            DiffLineType.Deleted -> {
                val deleted = lines.subList(index, lines.size).takeWhile { it.lineType == DiffLineType.Deleted }
                val added = lines.subList(index + deleted.size, lines.size).takeWhile { it.lineType == DiffLineType.Added }
                repeat(maxOf(deleted.size, added.size)) { rows += deleted.getOrNull(it) to added.getOrNull(it) }
                index += deleted.size + added.size
            }
            DiffLineType.Added -> {
                rows += null to line
                index++
            }
            else -> {
                rows += line to line
                index++
            }
        }
    }
    return rows
}

/**
 * A pinned gutter and the code beside it. A null line is the empty half of a side-by-side row.
 *
 * The stripes behind the code are their own layer that does not scroll: a line shorter than the
 * viewport still needs its background to reach the right edge, and a line longer than it is tinted
 * the same along its whole length, so a stripe that stays put is right in both cases — without
 * measuring the viewport to pin the scrolled column's minimum width to it.
 */
@Composable
private fun LinesPane(
    lines: List<DiffLine?>,
    numbers: List<(DiffLine) -> Int?>,
    scroll: ScrollState,
    look: DiffLook,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier) {
        Column {
            lines.forEach { line -> GutterCell(line, numbers, look) }
        }
        Box(modifier = Modifier.weight(1f)) {
            Column(modifier = Modifier.fillMaxWidth()) {
                lines.forEach { line ->
                    Box(Modifier.fillMaxWidth().height(look.lineHeight).background(lineBackground(line, look)))
                }
            }
            Column(modifier = Modifier.horizontalScroll(scroll)) {
                lines.forEach { line -> ContentCell(line, look) }
            }
        }
    }
}

private fun lineBackground(line: DiffLine?, look: DiffLook): Color = when (line?.lineType) {
    null -> look.absent
    DiffLineType.Added -> look.palette.addedBackground
    DiffLineType.Deleted -> look.palette.deletedBackground
    DiffLineType.Context, DiffLineType.Header -> Color.Transparent
}

private fun lineTextColor(lineType: DiffLineType, look: DiffLook): Color = when (lineType) {
    DiffLineType.Added -> look.palette.addedText
    DiffLineType.Deleted -> look.palette.deletedText
    DiffLineType.Context -> look.context
    DiffLineType.Header -> look.quiet
}

private fun lineMarker(lineType: DiffLineType): String = when (lineType) {
    DiffLineType.Added -> "+"
    DiffLineType.Deleted -> "-"
    else -> " "
}

@Composable
private fun GutterCell(line: DiffLine?, numbers: List<(DiffLine) -> Int?>, look: DiffLook) {
    // A changed line's numbers wear its colour; a context line's stay quiet, or the gutter would
    // compete with the code it only addresses.
    val numberColor = when (line?.lineType) {
        DiffLineType.Added, DiffLineType.Deleted -> lineTextColor(line.lineType, look)
        else -> look.quiet
    }
    Row(
        modifier = Modifier
            .height(look.lineHeight)
            .background(lineBackground(line, look)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        numbers.forEach { number ->
            Box(modifier = Modifier.width(GutterNumberWidth), contentAlignment = Alignment.CenterEnd) {
                BasicText(
                    text = line?.let(number)?.toString() ?: "",
                    style = look.number.copy(color = numberColor),
                    maxLines = 1,
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
        }
        BasicText(
            text = line?.let { lineMarker(it.lineType) } ?: " ",
            style = look.code.copy(color = numberColor),
            maxLines = 1,
            modifier = Modifier.width(GutterMarkerWidth).padding(start = Kit.spacing.xs),
        )
    }
}

@Composable
private fun ContentCell(line: DiffLine?, look: DiffLook) {
    Box(modifier = Modifier.height(look.lineHeight), contentAlignment = Alignment.CenterStart) {
        if (line == null) return@Box
        val textColor = lineTextColor(line.lineType, look)
        val inline = line.inlineDiff
        val text = if (inline != null && inline.hasInlineDiff) {
            inlineDiffText(inline, line.lineType, textColor, look.palette)
        } else {
            AnnotatedString(line.content, SpanStyle(color = textColor))
        }
        BasicText(
            text = text,
            style = look.code,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

/** Word-level emphasis inside a changed line: the changed span is filled, the rest just tinted. */
private fun inlineDiffText(
    inlineDiff: InlineDiff,
    lineType: DiffLineType,
    baseTextColor: Color,
    palette: DiffPalette,
): AnnotatedString = buildAnnotatedString {
    for (segment in inlineDiff.segments) {
        val style = if (segment.isAdded) {
            when (lineType) {
                DiffLineType.Added -> SpanStyle(
                    background = palette.addedHighlight,
                    color = palette.addedText,
                    fontWeight = FontWeight.Bold,
                )
                DiffLineType.Deleted -> SpanStyle(
                    background = palette.deletedHighlight,
                    color = baseTextColor,
                    textDecoration = TextDecoration.LineThrough,
                )
                else -> SpanStyle(
                    background = palette.addedHighlight,
                    color = baseTextColor,
                )
            }
        } else {
            SpanStyle(color = baseTextColor)
        }
        withStyle(style) { append(segment.content) }
    }
}

@Composable
private fun Indicator(message: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .testTag("diff:indicator")
            .background(Kit.colors.muted)
            .padding(Kit.spacing.lg),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = message, variant = TextVariant.Muted)
    }
}
