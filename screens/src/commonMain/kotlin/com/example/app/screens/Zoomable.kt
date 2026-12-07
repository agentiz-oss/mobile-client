package com.example.app.screens

import androidx.compose.animation.core.animate
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** How far a picture can be blown up: enough to read a line of a phone screenshot. */
internal const val MAX_ZOOM = 5f

/** Where a double tap takes an unzoomed picture. */
internal const val DOUBLE_TAP_ZOOM = 2.5f

/**
 * The zoom of one page of the viewer: a scale around the page's centre and an offset of the scaled
 * content, both bounded so the content never leaves a gap at an edge it could cover.
 *
 * Kept by the viewer per file rather than inside the page, because the viewer has to know whether
 * the current page is zoomed: a zoomed picture pans under one finger, so swiping to the next file
 * is switched off until it is back at 1×.
 *
 * [dismissDrag] is the vertical pull of an unzoomed picture — the "swipe down to close" of every
 * gallery; the viewer fades its black with it.
 */
@Stable
internal class ZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    var dismissDrag by mutableFloatStateOf(0f)

    /** The box the page is laid out in. */
    var container: Size = Size.Zero

    /** The content's size at 1× inside [container] — a fitted picture, or the box itself. */
    var content: Size = Size.Zero

    val zoomed: Boolean get() = scale > 1.01f

    /**
     * Scales by [zoom] keeping the point under [centroid] where it is, then moves by [pan]. A pure
     * pan is `zoom = 1`, where the centroid drops out.
     */
    fun transform(zoom: Float, centroid: Offset, pan: Offset) {
        val target = (scale * zoom).coerceIn(1f, MAX_ZOOM)
        val real = target / scale
        val fromCentre = centroid - Offset(container.width / 2, container.height / 2)
        val moved = fromCentre - (fromCentre - offset) * real + pan
        scale = target
        offset = bound(moved, target)
    }

    /** Animates to [target] around [focus] (1× always returns to the centre). */
    suspend fun animateTo(target: Float, focus: Offset) {
        val fromScale = scale
        val fromOffset = offset
        val toScale = target.coerceIn(1f, MAX_ZOOM)
        val toOffset = if (toScale <= 1f) {
            Offset.Zero
        } else {
            val fromCentre = focus - Offset(container.width / 2, container.height / 2)
            bound(fromCentre - (fromCentre - fromOffset) * (toScale / fromScale), toScale)
        }
        animate(0f, 1f) { fraction, _ ->
            scale = fromScale + (toScale - fromScale) * fraction
            offset = fromOffset + (toOffset - fromOffset) * fraction
        }
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
        dismissDrag = 0f
    }

    private fun bound(value: Offset, atScale: Float): Offset {
        val maxX = max(0f, (content.width * atScale - container.width) / 2)
        val maxY = max(0f, (content.height * atScale - container.height) / 2)
        return Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))
    }
}

/** The size [image] takes when fitted into [box], aspect kept — what `ContentScale.Fit` draws. */
internal fun fittedSize(image: Size, box: Size): Size {
    if (image.width <= 0f || image.height <= 0f || box.width <= 0f || box.height <= 0f) return box
    val ratio = min(box.width / image.width, box.height / image.height)
    return Size(image.width * ratio, image.height * ratio)
}

/**
 * A picture the way a phone's gallery shows one: two fingers zoom and move it, a double tap zooms
 * to where it was tapped and back, one finger pans it while it is zoomed. At 1× one finger is
 * left alone horizontally — that is the pager's swipe to the next file — and pulled vertically
 * past the slop it drags the picture away, closing the viewer past [dismissDistance] when
 * [onDismiss] is given.
 */
@Composable
internal fun ZoomableImage(
    bitmap: ImageBitmap,
    contentDescription: String,
    state: ZoomState,
    onTap: () -> Unit,
    onDismiss: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val dismissDistance = with(LocalDensity.current) { 120.dp.toPx() }
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val imageSize = Size(bitmap.width.toFloat(), bitmap.height.toFloat())

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { size ->
                state.container = size.toSize()
                state.content = fittedSize(imageSize, state.container)
            }
            .pointerInput(state) {
                detectTapGestures(
                    onTap = { currentOnTap() },
                    onDoubleTap = { point ->
                        scope.launch { state.animateTo(if (state.zoomed) 1f else DOUBLE_TAP_ZOOM, point) }
                    },
                )
            }
            .pointerInput(state) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var travelled = Offset.Zero
                    var decided = false
                    var pulling = false
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed >= 2 && !pulling) {
                            // A pinch is never the start of a pull, even when one finger stays.
                            decided = true
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (zoom != 1f || pan != Offset.Zero) state.transform(zoom, event.calculateCentroid(), pan)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (pressed == 1) {
                            val pan = event.calculatePan()
                            if (state.zoomed) {
                                state.transform(1f, Offset.Zero, pan)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (currentOnDismiss != null) {
                                if (!decided) {
                                    travelled += pan
                                    if (travelled.getDistance() > viewConfiguration.touchSlop) {
                                        decided = true
                                        pulling = abs(travelled.y) > abs(travelled.x)
                                    }
                                }
                                if (pulling) {
                                    state.dismissDrag += pan.y
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    if (pulling) {
                        if (abs(state.dismissDrag) > dismissDistance) {
                            currentOnDismiss?.invoke()
                        } else {
                            scope.launch { animate(state.dismissDrag, 0f) { value, _ -> state.dismissDrag = value } }
                        }
                    }
                }
            },
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = state.scale
                    scaleY = state.scale
                    translationX = state.offset.x
                    translationY = state.offset.y + state.dismissDrag
                },
        )
    }
}
