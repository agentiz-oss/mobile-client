package com.example.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import com.example.app.markdown.MarkdownAlign
import com.example.app.markdown.MarkdownBlock
import com.example.app.markdown.MarkdownColors
import com.example.app.markdown.markdownInline
import com.example.app.markdown.parseMarkdown
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.LocalContentColor
import cx.m42.superizer.kit.Separator
import cx.m42.superizer.kit.palette
import cx.m42.superizer.kit.textStyles

/**
 * Agent-written text, rendered as Markdown.
 *
 * A drop-in replacement for a `Text` showing something a model produced: text with no markup in it
 * comes out as one plain paragraph. Blocks that need their own shape — code, quotes, lists — build
 * it from [style] rather than from a size of their own, so a caller passing a small style gets a
 * small block and one passing the body style a normal one. With no [color] the text takes the
 * content colour of whatever it sits in, like the kit's own `Text`.
 *
 * Not for previews with a line cap: a clipped block layout shows the first block and hides that
 * there were others. Those call `markdownToPlainText` and keep a plain `Text`.
 */
@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = Kit.typography.p,
    color: Color = Color.Unspecified,
) {
    // A live run re-polls every two seconds and hands back the same string; parsing is per text,
    // not per recomposition.
    val blocks = remember(text) { parseMarkdown(text) }
    if (blocks.isEmpty()) return

    val ink = color.takeOrElse { LocalContentColor.current.takeOrElse { Kit.colors.foreground } }
    // The two spans whose colours are the theme's: the parser is plain text processing and has no
    // composition to read them from.
    val codeFill = Kit.colors.muted
    val link = Kit.palette.brand
    val colors = remember(codeFill, link) { MarkdownColors(codeBackground = codeFill, link = link) }

    Column(modifier = modifier) {
        blocks.forEachIndexed { index, block ->
            // Items of one list breathe as a list; anything else gets a paragraph's gap.
            val gap = when {
                index == 0 -> 0.dp
                block is MarkdownBlock.ListItem && blocks[index - 1] is MarkdownBlock.ListItem -> 4.dp
                else -> 10.dp
            }
            key(index) {
                Box(Modifier.padding(top = gap)) {
                    when (block) {
                        is MarkdownBlock.Paragraph -> Inline(markdownInline(block.text, colors), style, ink)

                        is MarkdownBlock.Heading -> Inline(
                            markdownInline(block.text, colors),
                            // Scaled off the caller's size so a heading inside a small block does
                            // not suddenly become a page title.
                            style.scaled(headingScale(block.level)).copy(fontWeight = FontWeight.SemiBold),
                            ink,
                        )

                        is MarkdownBlock.ListItem -> ListItemRow(block, style, ink, colors)
                        is MarkdownBlock.Code -> CodeBlock(block, style, ink)
                        is MarkdownBlock.Quote -> QuoteBlock(block, style, colors)
                        is MarkdownBlock.Table -> TableBlock(block, style, ink, colors)
                        MarkdownBlock.Divider -> Separator()
                    }
                }
            }
        }
    }
}

/** Styled characters in the caller's style: the kit's `Text` takes a plain string only. */
@Composable
private fun Inline(
    text: AnnotatedString,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(color = color, textAlign = textAlign ?: style.textAlign),
    )
}

/**
 * The same style at another size. Both metrics are scaled together so the block keeps its rhythm,
 * and an unspecified one is left alone: multiplying `TextUnit.Unspecified` throws.
 */
private fun TextStyle.scaled(factor: Float): TextStyle = if (factor == 1f) {
    this
} else {
    copy(
        fontSize = if (fontSize.isSpecified) fontSize * factor else fontSize,
        lineHeight = if (lineHeight.isSpecified) lineHeight * factor else lineHeight,
    )
}

/** `#` is a page's own title; by `###` a heading is just bold text with air around it. */
private fun headingScale(level: Int): Float = when (level) {
    1 -> 1.4f
    2 -> 1.2f
    3 -> 1.1f
    else -> 1f
}

@Composable
private fun ListItemRow(item: MarkdownBlock.ListItem, style: TextStyle, color: Color, colors: MarkdownColors) {
    Row(modifier = Modifier.fillMaxWidth().padding(start = (item.indent * 16).dp)) {
        BasicText(
            text = item.marker ?: "•",
            style = style.copy(color = Kit.colors.mutedForeground),
            // Fixed width so the text of every item in a list starts on the same column, however
            // wide its own marker is ("9." and "10." must not stagger the list).
            modifier = Modifier.width(if (item.marker != null) 26.dp else 16.dp),
        )
        Inline(markdownInline(item.text, colors), style, color, Modifier.weight(1f))
    }
}

@Composable
private fun CodeBlock(block: MarkdownBlock.Code, style: TextStyle, color: Color) {
    val shape = Kit.shapes.md
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("markdown:code")
            .clip(shape)
            .background(Kit.colors.muted)
            .border(1.dp, Kit.colors.border, shape)
            .padding(horizontal = Kit.spacing.md, vertical = Kit.spacing.sm),
    ) {
        block.language?.let {
            BasicText(
                text = it,
                style = Kit.textStyles.caption.copy(color = Kit.colors.mutedForeground),
                modifier = Modifier.padding(bottom = Kit.spacing.xs),
            )
        }
        BasicText(
            text = block.code,
            // Code does not reflow: wrapping a command at the screen's edge changes what it says,
            // so the block scrolls sideways instead.
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            style = style.scaled(0.9f).copy(fontFamily = Kit.typography.mono.fontFamily, color = color),
        )
    }
}

@Composable
private fun TableBlock(block: MarkdownBlock.Table, style: TextStyle, color: Color, colors: MarkdownColors) {
    // Columns share the width in proportion to their longest cell, clamped at both ends: a table of
    // «Слой | Файлы | Что» is mostly the last column, and equal thirds would wrap it to a ribbon
    // while two words sit alone on the left. Cells still wrap — a phone cannot scroll a table
    // sideways and keep its header readable.
    val weights = remember(block) {
        List(block.columns) { column ->
            val widest = (listOf(block.header) + block.rows).maxOf { it[column].length }
            widest.coerceIn(MIN_COLUMN_CHARS, MAX_COLUMN_CHARS).toFloat()
        }
    }
    val shape = Kit.shapes.md
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("markdown:table")
            .clip(shape)
            .border(1.dp, Kit.colors.border, shape),
    ) {
        TableRow(block.header, block.alignments, weights, style, color, colors, header = true)
        block.rows.forEachIndexed { index, row ->
            Separator()
            key(index) { TableRow(row, block.alignments, weights, style, color, colors, header = false) }
        }
    }
}

/** Under this a column stops shrinking, over it it stops growing; both are in characters. */
private const val MIN_COLUMN_CHARS = 6
private const val MAX_COLUMN_CHARS = 40

@Composable
private fun TableRow(
    cells: List<String>,
    alignments: List<MarkdownAlign>,
    weights: List<Float>,
    style: TextStyle,
    color: Color,
    colors: MarkdownColors,
    header: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (header) Modifier.background(Kit.colors.muted) else Modifier)
            .padding(horizontal = Kit.spacing.sm, vertical = 6.dp),
    ) {
        cells.forEachIndexed { column, cell ->
            Inline(
                text = markdownInline(cell, colors),
                style = if (header) style.copy(fontWeight = FontWeight.SemiBold) else style,
                color = color,
                textAlign = when (alignments.getOrElse(column) { MarkdownAlign.Start }) {
                    MarkdownAlign.Start -> TextAlign.Start
                    MarkdownAlign.Center -> TextAlign.Center
                    MarkdownAlign.End -> TextAlign.End
                },
                modifier = Modifier
                    .weight(weights.getOrElse(column) { 1f })
                    .padding(start = if (column > 0) Kit.spacing.sm else 0.dp),
            )
        }
    }
}

@Composable
private fun QuoteBlock(block: MarkdownBlock.Quote, style: TextStyle, colors: MarkdownColors) {
    // IntrinsicSize.Min lets the bar take exactly the height of the text it marks.
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(modifier = Modifier.width(3.dp).fillMaxHeight().clip(Kit.shapes.full).background(Kit.colors.border))
        Inline(
            text = markdownInline(block.text, colors),
            style = style,
            color = Kit.colors.mutedForeground,
            modifier = Modifier.padding(start = 10.dp),
        )
    }
}
