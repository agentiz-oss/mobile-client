package com.example.app.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.app.platform.LocalMediaFile
import com.example.app.platform.PdfPages
import com.example.app.platform.openPdf
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Spinner
import kotlinx.coroutines.launch

/** Where [PdfPagesView] is with its document. */
private sealed interface PdfOpen {
    data object Opening : PdfOpen
    data object Unreadable : PdfOpen
    class Ready(val pages: PdfPages) : PdfOpen
}

/**
 * A PDF as a reader shows one: pages one under another on a dark backdrop, scrolled with a finger,
 * zoomed with two (or a double tap) as a whole column, so a zoomed page still scrolls on to the
 * next one. Pages are drawn by the platform ([openPdf]) at 1.5× the screen's width — sharp at the
 * zoom a person reads a table at — and only while they are on screen.
 *
 * Zooming happens on the gesture's *initial* pass, ahead of the list: two fingers on a scrolling
 * list would otherwise scroll it. At 1× a single finger is left to the list (vertical) and to the
 * pager around it (horizontal); zoomed, a finger moves the page sideways and scrolls by its own
 * distance rather than the list's, so the text follows the finger.
 *
 * [unreadable] is drawn when the platform has no renderer or the document refuses it.
 *
 * Tag: `attachment:viewer-pdf`, pages `pdf:page-<index>`.
 */
@Composable
internal fun PdfPagesView(
    file: LocalMediaFile,
    zoom: ZoomState,
    onTap: () -> Unit,
    unreadable: @Composable () -> Unit,
) {
    val open by produceState<PdfOpen>(PdfOpen.Opening, file.location) {
        value = openPdf(file)?.let { PdfOpen.Ready(it) } ?: PdfOpen.Unreadable
    }
    val ready = open as? PdfOpen.Ready
    DisposableEffect(ready) { onDispose { ready?.pages?.close() } }

    when (val state = open) {
        PdfOpen.Opening -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(size = 24.dp) }
        PdfOpen.Unreadable -> unreadable()
        is PdfOpen.Ready -> PdfColumn(state.pages, zoom, onTap)
    }
}

@Composable
private fun PdfColumn(pages: PdfPages, zoom: ZoomState, onTap: () -> Unit) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val currentOnTap by rememberUpdatedState(onTap)

    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().testTag("attachment:viewer-pdf")) {
        val widthPx = constraints.maxWidth
        val heightPx = constraints.maxHeight
        // The column is as wide as the box; its height is the list's business, so only X is bounded.
        LaunchedEffect(widthPx, heightPx) {
            zoom.container = Size(widthPx.toFloat(), heightPx.toFloat())
            zoom.content = Size(widthPx.toFloat(), 0f)
        }
        val renderWidth = (widthPx * 3 / 2).coerceIn(1, 2048)

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(zoom, list) {
                    detectTapGestures(
                        onTap = { currentOnTap() },
                        onDoubleTap = { point ->
                            scope.launch { animateColumnZoom(zoom, list, if (zoom.zoomed) 1f else 2f, point) }
                        },
                    )
                }
                .pointerInput(zoom, list) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = event.changes.count { it.pressed }
                            if (pressed >= 2) {
                                val factor = event.calculateZoom()
                                val pan = event.calculatePan()
                                zoomColumnNow(zoom, list, zoom.scale * factor, event.calculateCentroid())
                                panColumn(zoom, list, pan)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (pressed == 1 && zoom.zoomed) {
                                panColumn(zoom, list, event.calculatePan())
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
        ) {
            LazyColumn(
                state = list,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom.scale
                        scaleY = zoom.scale
                        translationX = zoom.offset.x
                    },
                contentPadding = PaddingValues(horizontal = Kit.spacing.sm, vertical = 64.dp),
                verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            ) {
                items(pages.pageCount) { index -> PdfPage(pages, index, renderWidth) }
            }
        }
    }
}

/**
 * Sets the column's scale to [target] keeping the point under [focus] in place: sideways through
 * the zoom's offset, vertically by scrolling the list by the distance that point would have moved
 * (the column scales around its centre, so a point [focus] below it moves by its distance from the
 * centre times the change of 1/scale, in the list's own units).
 */
private fun zoomColumnNow(zoom: ZoomState, list: LazyListState, target: Float, focus: Offset) {
    val before = zoom.scale
    val after = target.coerceIn(1f, MAX_ZOOM)
    if (after == before) return
    zoom.transform(after / before, Offset(focus.x, zoom.container.height / 2), Offset.Zero)
    list.dispatchRawDelta(columnScroll(zoom, focus, before, after))
}

private suspend fun animateColumnZoom(zoom: ZoomState, list: LazyListState, target: Float, focus: Offset) {
    val before = zoom.scale
    val after = target.coerceIn(1f, MAX_ZOOM)
    if (after == before) return
    val scroll = columnScroll(zoom, focus, before, after)
    zoom.animateTo(after, Offset(focus.x, zoom.container.height / 2))
    list.scrollBy(scroll)
}

private fun columnScroll(zoom: ZoomState, focus: Offset, before: Float, after: Float): Float =
    (focus.y - zoom.container.height / 2) * (1f / before - 1f / after)

/** A finger's movement over the zoomed column: sideways moves it, vertically scrolls the list. */
private fun panColumn(zoom: ZoomState, list: LazyListState, pan: Offset) {
    if (pan == Offset.Zero) return
    if (pan.x != 0f) zoom.transform(1f, Offset.Zero, Offset(pan.x, 0f))
    if (pan.y != 0f) list.dispatchRawDelta(-pan.y / zoom.scale)
}

@Composable
private fun PdfPage(pages: PdfPages, index: Int, renderWidth: Int) {
    var bitmap by remember(pages, index) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(pages, index, renderWidth) { bitmap = pages.render(index, renderWidth) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(pages.aspectRatio(index).coerceIn(0.2f, 5f))
            .background(Color.White)
            .testTag("pdf:page-$index"),
        contentAlignment = Alignment.Center,
    ) {
        val page = bitmap
        if (page != null) {
            Image(bitmap = page, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        } else {
            Spinner(size = 20.dp, color = Color.Gray)
        }
    }
}
